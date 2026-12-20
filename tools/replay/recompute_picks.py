"""Independent recompute of hero picks and drafts per team and player (plan section 7).

    python -I tools/replay/recompute_picks.py --season 2026 [--league 19719] [--api http://127.0.0.1:8080]
                                              [--json report.json] [--show 30]

From the manifest and the raw cache only, it computes per event:

- hero picks per team: games and wins per hero, from each player's hero and side; compared with
  GET /api/public/analytics/heroes?tournamentId=&teamId=
- hero picks per player: games and wins per hero and account (over every team the player played for in the event);
  compared with GET /api/public/analytics/heroes?tournamentId=&profileId=
- picks and bans per team: how often the team picked and banned each hero in the draft (picks_bans, team 0 is
  Radiant); no endpoint exposes the draft yet, so it is compared with match_game_draft grouped by the team on that
  side, in the local database (read-only, one repeatable-read transaction).

A game without picks_bans (an unparsed one) has no draft rows, so it adds nothing to the draft counts. Every hero, team
and player found on one side and not on the other is a mismatch. The ids of replayed rows are the deterministic
name-based UUIDs from ReplayNaming.java (see recompute.py).

Exit code: 0 when every value matches, 1 on any mismatch, 2 when the check cannot run. Database connection as in
recompute_db.py (SUPABASE_DB_URL, SUPABASE_DB_USER, SUPABASE_DB_PASSWORD; a non-local host is refused unless
--allow-remote-database is given).
"""

from __future__ import annotations

import argparse
import json
import os
import sys
from collections import Counter, defaultdict
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import pgwire  # noqa: E402
from cache import RawCache  # noqa: E402
from recompute import Api, ApiError, Comparison, replay_id  # noqa: E402

HERE = Path(__file__).resolve().parent
API_LIMIT = 100


def expected_event(event: dict, cache: RawCache, index: dict) -> dict:
    """Hero picks per team and per account ([games, wins] per hero), and draft counts per (team, hero, is_pick)."""
    team_heroes: dict[int, dict[int, list[int]]] = defaultdict(lambda: defaultdict(lambda: [0, 0]))
    player_heroes: dict[int, dict[int, list[int]]] = defaultdict(lambda: defaultdict(lambda: [0, 0]))
    drafts: Counter = Counter()
    missing = []

    for series in event["series"]:
        for game in series["games"]:
            match_id = game["match_id"]
            if not cache.has(match_id, index):
                missing.append(match_id)
                continue
            add_game(cache.read(match_id, index), team_heroes, player_heroes, drafts)

    return {"team_heroes": team_heroes, "player_heroes": player_heroes, "drafts": drafts, "missing": missing}


def add_draft(payload, radiant, dire, drafts):
    for entry in payload.get("picks_bans") or []:
        side = entry.get("team")
        if side not in (0, 1):
            continue
        team = radiant if side == 0 else dire
        if team is not None and entry.get("hero_id"):
            drafts[(team, entry["hero_id"], bool(entry.get("is_pick")))] += 1


def add_game(payload: dict, team_heroes, player_heroes, drafts: Counter) -> None:
    radiant, dire = payload.get("radiant_team_id"), payload.get("dire_team_id")
    radiant_win = bool(payload.get("radiant_win"))
    for player in payload.get("players", []):
        hero = player.get("hero_id")
        if not hero:
            continue
        is_radiant = player.get("player_slot", 0) < 128
        won = int(is_radiant == radiant_win)
        team = radiant if is_radiant else dire
        if team is not None:
            team_heroes[team][hero][0] += 1
            team_heroes[team][hero][1] += won
        if player.get("account_id") is not None:
            player_heroes[player["account_id"]][hero][0] += 1
            player_heroes[player["account_id"]][hero][1] += won
    add_draft(payload, radiant, dire, drafts)


def compare_heroes(result: Comparison, scope: str, expected: dict, rows: list[dict]) -> None:
    """Games and wins per hero (keyed by Dota hero id) against the API rows."""
    actual = {row.get("dotaHeroId"): row for row in rows}
    for hero, (games, wins) in sorted(expected.items()):
        row = actual.pop(hero, None)
        if row is None:
            result.missing(f"{scope} hero {hero}", "hero metrics")
            continue
        result.check(f"{scope} hero {hero}", "gamesPlayed", games, row.get("gamesPlayed"))
        result.check(f"{scope} hero {hero}", "wins", wins, row.get("wins"))
    for hero in actual:
        result.missing(scope, f"hero {hero} is not in the payloads")


def compare_drafts(result: Comparison, scope: str, expected: Counter, actual: Counter, team_names: dict) -> None:
    for key in sorted(set(expected) | set(actual), key=lambda k: (k[0] or 0, k[1], k[2])):
        team, hero, is_pick = key
        label = f"{scope} team {team_names.get(team, team)} hero {hero}"
        if key not in actual:
            result.missing(label, "pick" if is_pick else "ban")
        elif key not in expected:
            result.missing(label, ("pick" if is_pick else "ban") + " is not in the payloads")
        else:
            result.check(label, "picks" if is_pick else "bans", expected[key], actual[key])


def hero_rows(api: Api, params: dict, expected_heroes: int) -> list[dict]:
    """The hero rows for one filter. The endpoint returns at most 100; a filter that needs more stops the check."""
    rows = api.get("/api/public/analytics/heroes", {**params, "limit": API_LIMIT})
    if len(rows) < API_LIMIT or expected_heroes <= API_LIMIT:
        return rows
    raise SystemExit(f"More than {API_LIMIT} heroes for {params}; the check would need paging")


def load_drafts(conn, tournament_id: str, team_of_uuid: dict) -> Counter:
    counts: Counter = Counter()
    for row in conn.query(f"""
            select case d.team_side when 'RADIANT' then mg.radiant_team_id else mg.dire_team_id end as team_id,
                   d.dota_hero_id, d.is_pick, count(*) as n
            from public.match_game_draft d
            join public.match_games mg on mg.id = d.match_game_id
            join public.matches m on m.id = mg.match_id
            where m.tournament_id = '{tournament_id}'
            group by 1, 2, 3"""):
        team = team_of_uuid.get(str(row["team_id"]), str(row["team_id"]))
        counts[(team, int(row["dota_hero_id"]), row["is_pick"] in (True, "t"))] += int(row["n"])
    return counts


def check_event(api: Api, conn, event: dict, expected: dict, names: dict, result: Comparison) -> None:
    tournament_id = replay_id(f"tournament:{event['league_id']}")
    label = event["name"]

    for team, heroes in expected["team_heroes"].items():
        scope = f"{label} team {names['teams'].get(team, team)}"
        rows = hero_rows(api, {"tournamentId": tournament_id, "teamId": replay_id(f"team:{team}")}, len(heroes))
        compare_heroes(result, scope, heroes, rows)

    for account, heroes in expected["player_heroes"].items():
        scope = f"{label} player {names['players'].get(str(account), account)}"
        rows = hero_rows(api, {"tournamentId": tournament_id, "profileId": replay_id(f"profile:{account}")},
                         len(heroes))
        compare_heroes(result, scope, heroes, rows)

    team_of_uuid = {replay_id(f"team:{team}"): team for team in expected["team_heroes"]}
    compare_drafts(result, f"{label} draft", expected["drafts"], load_drafts(conn, tournament_id, team_of_uuid),
                   names["teams"])


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--league", type=int, action="append", help="only these league ids")
    parser.add_argument("--api", default="http://127.0.0.1:8080", help="backend base URL")
    parser.add_argument("--cache", default=str(RawCache().root))
    parser.add_argument("--db-url", default=os.environ.get("SUPABASE_DB_URL") or pgwire.DEFAULT_URL)
    parser.add_argument("--allow-remote-database", action="store_true",
                        help="connect to a database that is not on this machine (no TLS; avoid)")
    parser.add_argument("--json", type=Path, help="also write the report to this file")
    parser.add_argument("--show", type=int, default=30, help="mismatches to print (default 30)")
    args = parser.parse_args()

    with (HERE / "manifests" / f"{args.season}.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    cache = RawCache(Path(args.cache))
    index = cache.index()
    api = Api(args.api, None)
    result = Comparison()
    events = []

    try:
        conn = pgwire.connect(args.db_url, os.environ.get("SUPABASE_DB_USER") or "postgres",
                              os.environ.get("SUPABASE_DB_PASSWORD") or "postgres",
                              allow_remote=args.allow_remote_database)
    except pgwire.RemoteDatabaseRefused as error:
        print(error, file=sys.stderr)
        return 2
    except (OSError, pgwire.PgError) as error:
        print(f"Could not connect to {args.db_url}: {error}", file=sys.stderr)
        return 2

    with conn:
        conn.query("begin transaction isolation level repeatable read read only")
        try:
            for event in manifest["events"]:
                if args.league and event["league_id"] not in args.league:
                    continue
                expected = expected_event(event, cache, index)
                names = {
                    "teams": {team["opendota_team_id"]: team["name"] for team in event["teams"]},
                    "players": manifest.get("players", {}),
                }
                before = (result.compared, len(result.mismatches))
                check_event(api, conn, event, expected, names, result)
                events.append({
                    "league_id": event["league_id"],
                    "name": event["name"],
                    "games_not_cached": expected["missing"],
                    "values_compared": result.compared - before[0],
                    "mismatches": len(result.mismatches) - before[1],
                })
                print(f"{event['name']}: {result.compared - before[0]} values compared, "
                      f"{len(result.mismatches) - before[1]} mismatch(es); "
                      f"{len(expected['missing'])} game(s) not cached")
        finally:
            conn.query("rollback")

    if not events:
        print("No event selected.")
        return 2

    matched = result.compared - len(result.mismatches)
    share = (Decimal(matched) / Decimal(max(result.compared, 1)) * 100).quantize(Decimal("0.01"), ROUND_HALF_UP)
    if args.json:
        args.json.write_text(json.dumps({
            "season_id": manifest["season_id"],
            "values_compared": result.compared,
            "values_matched": matched,
            "match_share_percent": str(share),
            "events": events,
            "mismatches": result.mismatches,
        }, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    for mismatch in result.mismatches[:args.show]:
        print(f"  {mismatch['scope']}: {mismatch['field']} expected {mismatch['expected']}, got {mismatch['actual']}")
    print(f"{matched}/{result.compared} values match ({share}%); {api.requests} API request(s)")
    return 0 if not result.mismatches else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except ApiError as error:
        sys.exit(str(error))

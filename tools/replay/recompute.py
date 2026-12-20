"""Independent recompute of a replayed season, compared with the API (plan sections 4.1 and 7).

    python -I recompute.py --season 2026 [--league 19719] [--api http://127.0.0.1:8080]

Reads only the manifest and the raw cache, never the database or the Java code, so a normalizer bug cannot hide in
both. Expected values are computed from the cached OpenDota payloads and compared with:

- GET /api/public/tournaments/{id}/matches       series: teams, best-of, score, winner
- GET /api/public/analytics/teams?tournamentId=   per team: games, wins, losses, K/D/A totals and per-game averages,
                                                  KDA, average GPM, XPM and hero damage
- GET /api/public/analytics/players?teamId=...    per player and team: games, wins, losses, K/D/A, averages, KDA,
                                                  average GPM, XPM and hero damage
- GET /api/public/analytics/tournaments/{id}      games, teams, players, heroes, average duration, totals
- GET /api/organizer/tournaments/{id}/analytics   only with DOTAOPS_RECOMPUTE_TOKEN (a bearer token of a profile
                                                  that manages the tournament): coverage, summary, team comparison

The API's rounding is reproduced exactly: averages are rounded to two decimals half away from zero, as Postgres
round(numeric, 2) does. Replayed rows are found by their documented deterministic ids (name-based UUIDs of
"dotaops-replay:<key>", see ReplayNaming.java's contract in tools/replay/README.md).

Writes reports/recompute-<season>.json with every compared value and exits 1 when anything differs.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import time
import urllib.error
import urllib.parse
import urllib.request
import uuid
from collections import defaultdict
from datetime import datetime, timezone
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

from cache import RawCache  # noqa: E402

HERE = Path(__file__).resolve().parent
TWO_PLACES = Decimal("0.01")


def replay_id(key: str) -> str:
    """Java's UUID.nameUUIDFromBytes("dotaops-replay:" + key): MD5, version 3, IETF variant."""
    digest = bytearray(hashlib.md5(("dotaops-replay:" + key).encode("utf-8"), usedforsecurity=False).digest())
    digest[6] = (digest[6] & 0x0F) | 0x30
    digest[8] = (digest[8] & 0x3F) | 0x80
    return str(uuid.UUID(bytes=bytes(digest)))


def avg(total, count) -> Decimal:
    """round(total / greatest(count, 1), 2), half away from zero (all values here are non-negative)."""
    return (Decimal(total) / Decimal(max(count, 1))).quantize(TWO_PLACES, rounding=ROUND_HALF_UP)


def mean(values: list) -> Decimal | None:
    present = [value for value in values if value is not None]
    return avg(sum(present), len(present)) if present else None


class Stats:
    """Per-player-row sums, shared by the team, player and tournament aggregates."""

    def __init__(self):
        self.games: set[int] = set()
        self.wins: set[int] = set()
        self.rows = 0
        self.kills = self.deaths = self.assists = 0
        self.gpm: list = []
        self.xpm: list = []
        self.hero_damage: list = []

    def add(self, match_id: int, won: bool, player: dict) -> None:
        self.games.add(match_id)
        if won:
            self.wins.add(match_id)
        self.rows += 1
        self.kills += player.get("kills") or 0
        self.deaths += player.get("deaths") or 0
        self.assists += player.get("assists") or 0
        self.gpm.append(player.get("gold_per_min"))
        self.xpm.append(player.get("xp_per_min"))
        self.hero_damage.append(player.get("hero_damage"))

    def kda(self) -> Decimal:
        return avg(self.kills + self.assists, self.deaths)


def add_players(match_id, payload, teams, players, tournament, heroes):
    radiant, dire = payload.get("radiant_team_id"), payload.get("dire_team_id")
    radiant_win = bool(payload.get("radiant_win"))
    for player in payload.get("players", []):
        is_radiant = player.get("player_slot", 0) < 128
        team = radiant if is_radiant else dire
        won = is_radiant == radiant_win
        teams[team].add(match_id, won, player)
        tournament.add(match_id, won, player)
        if player.get("account_id") is not None:
            players[(player["account_id"], team)].add(match_id, won, player)
        if player.get("hero_id"):
            heroes.add(player["hero_id"])


def append_series(series_rows, series, wins):
    majority = (series["best_of"] + 1) // 2
    leader = max(series["team_ids"], key=wins.__getitem__) if series["team_ids"] else None
    winner = leader if leader is not None and wins[leader] >= majority else None
    series_rows.append({
        "key": series["key"],
        "team_ids": series["team_ids"],
        "best_of": series["best_of"],
        "score": {team: wins[team] for team in series["team_ids"]},
        "winner": winner,
    })


def expected_event(event: dict, cache: RawCache, index: dict) -> dict:
    teams: dict[int, Stats] = defaultdict(Stats)
    players: dict[tuple[int, int], Stats] = defaultdict(Stats)
    tournament = Stats()
    durations, heroes = [], set()
    series_rows, missing = [], []

    for series in event["series"]:
        wins = defaultdict(int)
        for game in series["games"]:
            match_id = game["match_id"]
            if not cache.has(match_id, index):
                missing.append(match_id)
                continue
            payload = cache.read(match_id, index)
            radiant, dire = payload.get("radiant_team_id"), payload.get("dire_team_id")
            radiant_win = bool(payload.get("radiant_win"))
            wins[radiant if radiant_win else dire] += 1
            if payload.get("duration"):
                durations.append(payload["duration"])
            add_players(match_id, payload, teams, players, tournament, heroes)

        append_series(series_rows, series, wins)

    return {
        "teams": teams,
        "players": players,
        "tournament": tournament,
        "durations": durations,
        "heroes": heroes,
        "team_ids": set(teams),
        "accounts": {account for account, _ in players},
        "series": series_rows,
        "missing": missing,
    }


class ApiError(RuntimeError):
    """An API request failed after all retries."""


class Api:
    def __init__(self, base: str, token: str | None):
        self.base = base.rstrip("/")
        self.token = token
        self.requests = 0

    # The public API counts requests per minute and IP address (DOTAOPS_PUBLIC_API_REQUESTS_PER_MINUTE); a 429
    # waits for the next minute and tries again.
    RATE_LIMIT_RETRIES = 3

    def get(self, path: str, params: dict | None = None, auth: bool = False):
        url = self.base + path + ("?" + urllib.parse.urlencode(params) if params else "")
        headers = {"Accept": "application/json", "User-Agent": "dotaops-replay-tools"}
        if auth:
            headers["Authorization"] = "Bearer " + self.token
        for attempt in range(self.RATE_LIMIT_RETRIES + 1):
            self.requests += 1
            try:
                with urllib.request.urlopen(urllib.request.Request(url, headers=headers), timeout=60) as response:
                    return json.loads(response.read(), parse_float=Decimal)["data"]
            except urllib.error.HTTPError as error:
                body = error.read()[:300]
                if error.code == 429 and attempt < self.RATE_LIMIT_RETRIES:
                    wait = 61 - datetime.now(timezone.utc).second
                    print(f"  rate limited on {path}; waiting {wait} s", file=sys.stderr)
                    time.sleep(wait)
                    continue
                raise ApiError(f"GET {path} failed with HTTP {error.code}: {body!r}") from None
            except urllib.error.URLError as error:
                raise ApiError(f"Could not reach the API at {self.base}: {error.reason}") from None


class Comparison:
    def __init__(self):
        self.compared = 0
        self.mismatches: list[dict] = []

    def check(self, scope: str, field: str, expected, actual) -> None:
        self.compared += 1
        if not equal(expected, actual):
            self.mismatches.append({"scope": scope, "field": field, "expected": plain(expected), "actual": plain(actual)})

    def missing(self, scope: str, what: str) -> None:
        self.compared += 1
        self.mismatches.append({"scope": scope, "field": what, "expected": "present", "actual": "missing"})


def equal(expected, actual) -> bool:
    if expected is None or actual is None:
        return expected is None and actual is None
    if isinstance(expected, (int, Decimal)) and isinstance(actual, (int, Decimal)):
        return Decimal(expected) == Decimal(actual)
    return expected == actual


def plain(value):
    return str(value) if isinstance(value, Decimal) else value


def compare_stats(result: Comparison, scope: str, stats: Stats, row: dict, team_level: bool) -> None:
    games = len(stats.games)
    wins = len(stats.wins)
    result.check(scope, "gamesPlayed", games, row.get("gamesPlayed"))
    result.check(scope, "wins", wins, row.get("wins"))
    result.check(scope, "losses", games - wins, row.get("losses"))
    result.check(scope, "winRate", (Decimal(wins) / Decimal(max(games, 1)) * 100).quantize(TWO_PLACES, ROUND_HALF_UP),
                 row.get("winRate"))
    prefix = "total" if team_level else ""
    for name, total in (("Kills", stats.kills), ("Deaths", stats.deaths), ("Assists", stats.assists)):
        result.check(scope, (prefix + name) if team_level else name.lower(), total,
                     row.get((prefix + name) if team_level else name.lower()))
        # Team averages are per game; player averages are per player row (one row per game).
        result.check(scope, "avg" + name, avg(total, games if team_level else stats.rows), row.get("avg" + name))
    result.check(scope, "avgKda" if team_level else "kda", stats.kda(), row.get("avgKda" if team_level else "kda"))
    result.check(scope, "avgGpm", mean(stats.gpm), row.get("avgGpm"))
    result.check(scope, "avgXpm", mean(stats.xpm), row.get("avgXpm"))
    result.check(scope, "avgHeroDamage", mean(stats.hero_damage), row.get("avgHeroDamage"))


def compare_series(api, event, expected, label, result, team_of_uuid, tournament_id):
    # Series
    matches = {match["matchId"]: match for match in api.get(f"/api/public/tournaments/{tournament_id}/matches")}
    expected_ids = set()
    series_record = defaultdict(lambda: [0, 0])
    for series in expected["series"]:
        match_id = replay_id(f"match:{event['league_id']}:{series['key']}")
        expected_ids.add(match_id)
        scope = f"{label} series {series['key']}"
        match = matches.get(match_id)
        if match is None:
            result.missing(scope, "match")
            continue
        team_a = team_of_uuid.get((match.get("teamA") or {}).get("id"))
        team_b = team_of_uuid.get((match.get("teamB") or {}).get("id"))
        result.check(scope, "teams", sorted(series["team_ids"]), sorted(t for t in (team_a, team_b) if t is not None))
        result.check(scope, "bestOf", series["best_of"], match.get("bestOf"))
        result.check(scope, "scoreA", series["score"].get(team_a), match.get("scoreA"))
        result.check(scope, "scoreB", series["score"].get(team_b), match.get("scoreB"))
        result.check(scope, "winner", series["winner"], team_of_uuid.get(match.get("winnerTeamId")))
        if series["winner"] is not None:
            for team in series["team_ids"]:
                series_record[team][0 if team == series["winner"] else 1] += 1
    for extra in set(matches) - expected_ids:
        result.missing(f"{label} series", f"match {extra} is not in the manifest")
    return series_record


def compare_teams(api, expected, label, names, result, team_uuid, tournament_id):
    # Teams
    team_rows = {row["teamId"]: row for row in api.get(
        "/api/public/analytics/teams", {"tournamentId": tournament_id, "limit": 100})}
    for team, stats in expected["teams"].items():
        scope = f"{label} team {names['teams'].get(team, team)}"
        row = team_rows.get(team_uuid[team])
        if row is None:
            result.missing(scope, "team metrics")
            continue
        compare_stats(result, scope, stats, row, team_level=True)

        # Players of this team (queried per team: the endpoint returns at most 100 rows)
        player_rows = {row["profileId"]: row for row in api.get(
            "/api/public/analytics/players", {"tournamentId": tournament_id, "teamId": team_uuid[team], "limit": 100})}
        for (account, player_team), player_stats in expected["players"].items():
            if player_team != team:
                continue
            player_scope = f"{scope} player {names['players'].get(str(account), account)}"
            player_row = player_rows.pop(replay_id(f"profile:{account}"), None)
            if player_row is None:
                result.missing(player_scope, "player metrics")
                continue
            compare_stats(result, player_scope, player_stats, player_row, team_level=False)
        for extra in player_rows:
            result.missing(scope, f"player {extra} is not in the payloads")


def compare_event(api: Api, event: dict, expected: dict, names: dict, result: Comparison) -> dict:
    tournament_id = replay_id(f"tournament:{event['league_id']}")
    team_uuid = {team: replay_id(f"team:{team}") for team in expected["team_ids"]}
    team_of_uuid = {value: key for key, value in team_uuid.items()}
    label = event["name"]

    series_record = compare_series(api, event, expected, label, result, team_of_uuid, tournament_id)

    compare_teams(api, expected, label, names, result, team_uuid, tournament_id)

    # Tournament summary
    summary = api.get(f"/api/public/analytics/tournaments/{tournament_id}")
    compare_summary(result, f"{label} summary", expected, summary)

    if api.token:
        organizer = api.get(f"/api/organizer/tournaments/{tournament_id}/analytics", {"limit": 100}, auth=True)
        scope = f"{label} organizer"
        games = len(expected["tournament"].games)
        result.check(scope, "gamesProcessed", games, organizer.get("gamesProcessed"))
        result.check(scope, "matchesWithoutImport", 0, organizer.get("matchesWithoutImport"))
        compare_summary(result, scope + " summary", expected, organizer.get("tournamentSummary") or {})
        comparison = {row["teamId"]: row for row in organizer.get("teamComparison") or []}
        for team, stats in expected["teams"].items():
            row = comparison.get(team_uuid[team])
            team_scope = f"{scope} team {names['teams'].get(team, team)}"
            if row is None:
                result.missing(team_scope, "team comparison row")
            else:
                compare_stats(result, team_scope, stats, row, team_level=True)

    return dict(series_record)


def compare_summary(result: Comparison, scope: str, expected: dict, summary: dict) -> None:
    stats = expected["tournament"]
    games = len(stats.games)
    result.check(scope, "gamesPlayed", games, summary.get("gamesPlayed"))
    result.check(scope, "teamsCount", len(expected["team_ids"]), summary.get("teamsCount"))
    result.check(scope, "playersCount", len(expected["accounts"]), summary.get("playersCount"))
    result.check(scope, "heroesPickedCount", len(expected["heroes"]), summary.get("heroesPickedCount"))
    durations = expected["durations"]
    result.check(scope, "avgDurationSeconds",
                 int(avg(sum(durations), len(durations)).quantize(Decimal(1), ROUND_HALF_UP)) if durations else None,
                 summary.get("avgDurationSeconds"))
    result.check(scope, "totalKills", stats.kills, summary.get("totalKills"))
    result.check(scope, "totalDeaths", stats.deaths, summary.get("totalDeaths"))
    result.check(scope, "totalAssists", stats.assists, summary.get("totalAssists"))
    result.check(scope, "avgKillsPerGame", avg(stats.kills, games), summary.get("avgKillsPerGame"))
    result.check(scope, "avgKda", stats.kda(), summary.get("avgKda"))


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--league", type=int, action="append", help="only these league ids")
    parser.add_argument("--api", default="http://127.0.0.1:8080", help="backend base URL")
    parser.add_argument("--cache", default=str(RawCache().root))
    args = parser.parse_args()

    with (HERE / "manifests" / f"{args.season}.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    cache = RawCache(Path(args.cache))
    index = cache.index()
    api = Api(args.api, os.environ.get("DOTAOPS_RECOMPUTE_TOKEN") or None)
    result = Comparison()
    events_report = []

    for event in manifest["events"]:
        if args.league and event["league_id"] not in args.league:
            continue
        expected = expected_event(event, cache, index)
        names = {
            "teams": {team["opendota_team_id"]: team["name"] for team in event["teams"]},
            "players": manifest.get("players", {}),
        }
        before = (result.compared, len(result.mismatches))
        series_record = compare_event(api, event, expected, names, result)
        events_report.append({
            "league_id": event["league_id"],
            "name": event["name"],
            "games": len(expected["tournament"].games),
            "games_not_cached": expected["missing"],
            "values_compared": result.compared - before[0],
            "mismatches": len(result.mismatches) - before[1],
            "series_won_lost": {names["teams"].get(team, str(team)): record for team, record in series_record.items()},
        })
        print(f"{event['name']}: {result.compared - before[0]} values compared, "
              f"{len(result.mismatches) - before[1]} mismatch(es); {len(expected['missing'])} game(s) not cached")

    if not events_report:
        print("No event selected.")
        return 1

    matched = result.compared - len(result.mismatches)
    share = (Decimal(matched) / Decimal(max(result.compared, 1)) * 100).quantize(TWO_PLACES, ROUND_HALF_UP)
    report = {
        "season_id": manifest["season_id"],
        "dataset": manifest["dataset"],
        "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "api": args.api,
        "organizer_endpoint_checked": api.token is not None,
        "values_compared": result.compared,
        "values_matched": matched,
        "match_share_percent": str(share),
        "events": events_report,
        "mismatches": result.mismatches,
    }
    report_path = HERE / "reports" / f"recompute-{args.season}.json"
    report_path.parent.mkdir(parents=True, exist_ok=True)
    with report_path.open("w", encoding="utf-8", newline="\n") as handle:
        json.dump(report, handle, indent=2, ensure_ascii=False)
        handle.write("\n")

    for mismatch in result.mismatches[:30]:
        print(f"  {mismatch['scope']}: {mismatch['field']} expected {mismatch['expected']}, got {mismatch['actual']}")
    if len(result.mismatches) > 30:
        print(f"  ... {len(result.mismatches) - 30} more in the report")
    print(f"{matched}/{result.compared} values match ({share}%); {api.requests} API request(s); "
          f"report: {report_path.relative_to(HERE)}")
    return 0 if not result.mismatches else 1


if __name__ == "__main__":
    try:
        sys.exit(main())
    except ApiError as error:
        sys.exit(str(error))

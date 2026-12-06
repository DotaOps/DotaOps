"""Builds the replay manifest for a season (plan section 4, "Manifest builder").

    python -I manifest.py build   --season 2026 [--league 19719]
    python -I manifest.py rosters --season 2026

``build`` lists every event's games, series and teams from OpenDota's league endpoints and writes
``manifests/<season>.json``. ``rosters`` runs after ``fetch.py``: it derives rosters from who actually played,
using only the cached payloads, and adds them to the manifest. Both steps are repeatable; ``build`` keeps rosters
already derived for events it does not rebuild.

Derived values, documented in the plan:
- a series' games are ordered by start time; its format comes from OpenDota's series_type (0/1/2 = Bo1/Bo3/Bo5),
  or is inferred from the score when series_type is missing;
- a player with under 20% of a team's games in an event is a substitute for that event;
- a membership stint runs from a player's first to last game for the team across consecutive events of that team;
  the stint stays open (active) when it reaches the team's most recent event as a starter and the player did not
  play for another team afterwards.
"""

from __future__ import annotations

import argparse
import json
import sys
from collections import defaultdict
from datetime import date, datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

from cache import RawCache  # noqa: E402
from opendota import OpenDota, OpenDotaError  # noqa: E402

HERE = Path(__file__).resolve().parent
SUBSTITUTE_SHARE = 0.20
SERIES_TYPE_BEST_OF = {0: 1, 1: 3, 2: 5}
ORPHAN_WINDOW_SECONDS = 6 * 3600


def load_json(path: Path):
    with path.open(encoding="utf-8") as handle:
        return json.load(handle)


def write_json(path: Path, data) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    partial = path.with_suffix(".json.partial")
    with partial.open("w", encoding="utf-8", newline="\n") as handle:
        json.dump(data, handle, indent=2, ensure_ascii=False)
        handle.write("\n")
    partial.replace(path)


def iso(timestamp: int) -> str:
    return datetime.fromtimestamp(timestamp, timezone.utc).isoformat()


def utc_day(timestamp: int) -> date:
    return datetime.fromtimestamp(timestamp, timezone.utc).date()


def stage_for(day: date, stages: list[dict]) -> str:
    for stage in stages:
        if date.fromisoformat(stage["from"]) <= day <= date.fromisoformat(stage["to"]):
            return stage["name"]
    return "Main event"


def best_of(series_type, wins: list[int], games: int) -> tuple[int, str]:
    if series_type in SERIES_TYPE_BEST_OF:
        return SERIES_TYPE_BEST_OF[series_type], "series_type"
    top = max(wins) if wins else 0
    inferred = max(1, 2 * top - 1, games if games % 2 == 1 else games + 1)
    return inferred, "inferred"


def merge_orphan_games(grouped: dict[str, list[dict]], problems: list[str]) -> None:
    """Joins a game OpenDota lists without a series id to the series of the same two teams that is closest in time
    (within ORPHAN_WINDOW_SECONDS of one of its games), e.g. a Bo3's first game missing its series_id."""
    pair = lambda games: frozenset(g.get(side) for g in games for side in ("radiant_team_id", "dire_team_id"))
    for key in [k for k in grouped if k.startswith("m")]:
        orphan = grouped[key][0]
        candidates = [
            (min(abs(g["start_time"] - orphan["start_time"]) for g in games), other)
            for other, games in grouped.items()
            if other.startswith("s") and pair(games) == pair([orphan])
        ]
        candidates = [c for c in candidates if c[0] <= ORPHAN_WINDOW_SECONDS]
        if candidates:
            target = min(candidates)[1]
            grouped[target].append(grouped.pop(key)[0])
            problems.append(f"game {orphan['match_id']} had no series id; joined to series {target}")


def build_event(api: OpenDota, event: dict) -> dict:
    league_id = int(event["league_id"])  # a number, so the season file cannot change the API path
    print(f"{event['name']} ({league_id})")
    matches = api.get_json(f"/leagues/{league_id}/matches")
    teams = {team["team_id"]: team for team in api.get_json(f"/leagues/{league_id}/teams")}
    problems: list[str] = []

    for team_id in {m.get(side) for m in matches for side in ("radiant_team_id", "dire_team_id")} - set(teams) - {None}:
        try:
            teams[team_id] = api.get_json(f"/teams/{team_id}")
        except OpenDotaError as error:
            problems.append(f"team {team_id} could not be loaded: {error}")
            teams[team_id] = {"team_id": team_id, "name": f"Team {team_id}", "tag": None, "logo_url": None}

    grouped: dict[str, list[dict]] = defaultdict(list)
    for match in matches:
        key = f"s{match['series_id']}" if match.get("series_id") else f"m{match['match_id']}"
        grouped[key].append(match)
    merge_orphan_games(grouped, problems)

    series_list = []
    for key, games in grouped.items():
        games.sort(key=lambda m: (m["start_time"], m["match_id"]))
        team_ids = sorted({m.get(side) for m in games for side in ("radiant_team_id", "dire_team_id")} - {None})
        wins = {team_id: 0 for team_id in team_ids}
        for game in games:
            winner = game["radiant_team_id"] if game.get("radiant_win") else game["dire_team_id"]
            if winner in wins:
                wins[winner] += 1
        if len(team_ids) != 2:
            problems.append(f"series {key} has {len(team_ids)} teams; it is skipped by the replay")
        series_type = next((g["series_type"] for g in games if g.get("series_type") is not None), None)
        bo, bo_source = best_of(series_type, list(wins.values()), len(games))
        ranked = sorted(wins.items(), key=lambda item: -item[1])
        tied = len(ranked) == 2 and ranked[0][1] == ranked[1][1] and len(games) > 0
        if tied and len(games) % 2 == 0:
            # OpenDota has no Bo2 series type: a Bo2 group-stage draw is listed as an undecided Bo3.
            problems.append(f"series {key} ended {ranked[0][1]}-{ranked[1][1]} after {len(games)} games; "
                            f"stored as a draw (likely a Bo2, which OpenDota lists as Bo{bo})")
        elif max(wins.values(), default=0) < (bo + 1) // 2:
            problems.append(f"series {key} is incomplete: score {sorted(wins.values(), reverse=True)} "
                            f"does not decide a Bo{bo}; OpenDota lists only {len(games)} game(s)")
        # Only a team that reached the majority of the best-of won the series; 1-0 in a Bo3 decides nothing.
        decided = len(ranked) == 2 and ranked[0][1] >= (bo + 1) // 2 and ranked[0][1] > ranked[1][1]
        winner_team = ranked[0][0] if decided else None
        series_list.append({
            "key": key,
            "series_id": games[0].get("series_id"),
            "series_type": series_type,
            "best_of": bo,
            "best_of_source": bo_source,
            "team_ids": team_ids,
            "score": {str(team_id): count for team_id, count in wins.items()},
            "winner_team_id": winner_team,
            "draw": len(ranked) == 2 and ranked[0][1] == ranked[1][1],
            "incomplete": not decided and not (len(ranked) == 2 and ranked[0][1] == ranked[1][1]),
            "starts_at": iso(games[0]["start_time"]),
            "games": [
                {
                    "match_id": game["match_id"],
                    "game_number": number,
                    "start_time": iso(game["start_time"]),
                    "duration": game.get("duration"),
                    "radiant_team_id": game.get("radiant_team_id"),
                    "dire_team_id": game.get("dire_team_id"),
                    "radiant_win": game.get("radiant_win"),
                }
                for number, game in enumerate(games, start=1)
            ],
        })

    series_list.sort(key=lambda s: (s["starts_at"], s["key"]))
    stage_days: dict[str, list[date]] = defaultdict(list)
    for series in series_list:
        day = date.fromisoformat(series["starts_at"][:10])
        series["stage"] = stage_for(day, event.get("stages", []))
        stage_days[series["stage"]].append(day)
    for series in series_list:
        days = sorted(set(stage_days[series["stage"]]))
        series["round_number"] = days.index(date.fromisoformat(series["starts_at"][:10])) + 1
        series["round_name"] = f"{series['stage']}, day {series['round_number']}"

    starts = [m["start_time"] for m in matches]
    print(f"  {len(matches)} games, {len(series_list)} series, {len(teams)} teams, {len(problems)} problem(s)")
    return {
        "league_id": league_id,
        "name": event["name"],
        "load_order": event.get("load_order", 2),
        "starts_at": iso(min(starts)) if starts else None,
        "ends_at": iso(max(starts)) if starts else None,
        "teams": [
            {
                "opendota_team_id": team_id,
                "name": team.get("name") or f"Team {team_id}",
                "tag": team.get("tag"),
                "logo_url": team.get("logo_url"),
            }
            for team_id, team in sorted(teams.items())
            if any(team_id in s["team_ids"] for s in series_list)
        ],
        "series": series_list,
        "problems": problems,
    }


def command_build(args) -> int:
    season = load_json(HERE / "seasons" / f"{args.season}.json")
    manifest_path = HERE / "manifests" / f"{args.season}.json"
    existing = load_json(manifest_path) if manifest_path.exists() else {}
    previous = {event["league_id"]: event for event in existing.get("events", [])}
    api = OpenDota(min_interval=args.min_interval)

    events = []
    for event in season["events"]:
        if args.league and event["league_id"] not in args.league:
            if event["league_id"] in previous:
                events.append(previous[event["league_id"]])
            continue
        built = build_event(api, event)
        if event["league_id"] in previous and "rosters" in previous[event["league_id"]]:
            built["rosters"] = previous[event["league_id"]]["rosters"]
        events.append(built)

    manifest = {
        "season_id": season["season_id"],
        "dataset": season["dataset"],
        "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
        "events": sorted(events, key=lambda e: (e["load_order"], e["starts_at"] or "")),
    }
    for key in ("players", "memberships"):
        if key in existing:
            manifest[key] = existing[key]
    write_json(manifest_path, manifest)
    print(f"Wrote {manifest_path.relative_to(HERE)} ({api.requests_made} requests)")
    return 0


def command_rosters(args) -> int:
    manifest_path = HERE / "manifests" / f"{args.season}.json"
    manifest = load_json(manifest_path)
    cache = RawCache(Path(args.cache))
    index = cache.index()
    handles: dict[int, tuple[str, str]] = {}  # account_id -> (latest start_time, handle)
    appearances: dict[tuple[int, int], list[tuple[str, int]]] = defaultdict(list)  # (team, account) -> [(start, league)]
    missing_total = 0

    for event in manifest["events"]:
        team_games: dict[int, int] = defaultdict(int)
        player_games: dict[tuple[int, int], list[str]] = defaultdict(list)
        missing, problems = [], []
        for series in event["series"]:
            for game in series["games"]:
                match_id = game["match_id"]
                if not cache.has(match_id, index):
                    missing.append(match_id)
                    continue
                payload = cache.read(match_id, index)
                if (payload.get("radiant_team_id"), payload.get("dire_team_id")) != (
                        game["radiant_team_id"], game["dire_team_id"]):
                    problems.append(f"game {match_id}: payload sides differ from the league listing; rejected")
                    continue
                for side, team_id in (("radiant", game["radiant_team_id"]), ("dire", game["dire_team_id"])):
                    team_games[team_id] += 1
                    for player in payload.get("players", []):
                        is_radiant = player.get("player_slot", 0) < 128
                        account = player.get("account_id")
                        if account is None or is_radiant != (side == "radiant"):
                            continue
                        player_games[(team_id, account)].append(game["start_time"])
                        appearances[(team_id, account)].append((game["start_time"], event["league_id"]))
                        handle = player.get("name") or player.get("personaname") or f"player-{account}"
                        if account not in handles or handles[account][0] <= game["start_time"]:
                            handles[account] = (game["start_time"], handle)

        rosters = defaultdict(list)
        for (team_id, account), starts in sorted(player_games.items()):
            share = len(starts) / team_games[team_id]
            rosters[str(team_id)].append({
                "account_id": account,
                "games": len(starts),
                "team_games": team_games[team_id],
                "role": "substitute" if share < SUBSTITUTE_SHARE else "starter",
                "first_game_at": min(starts),
                "last_game_at": max(starts),
            })
        event["rosters"] = dict(rosters)
        event["roster_missing_games"] = missing
        event["roster_problems"] = problems
        missing_total += len(missing)
        print(f"{event['name']}: {sum(len(r) for r in rosters.values())} player rows, "
              f"{len(missing)} game(s) not cached, {len(problems)} problem(s)")

    manifest["players"] = {str(account): handle for account, (_, handle) in sorted(handles.items())}
    manifest["memberships"] = memberships(manifest, appearances)
    write_json(manifest_path, manifest)
    print(f"Wrote rosters for {len(handles)} players; {missing_total} game(s) still missing from the cache")
    return 0


def memberships(manifest: dict, appearances: dict) -> list[dict]:
    """Membership stints per team and player across the season, with the active-lineup rule."""
    events_by_start = sorted(
        (e for e in manifest["events"] if e.get("starts_at")), key=lambda e: e["starts_at"])
    team_events: dict[int, list[int]] = defaultdict(list)
    starters: dict[tuple[int, int], set[int]] = defaultdict(set)  # (league, team) -> starter accounts
    for event in events_by_start:
        for team_id, rows in event.get("rosters", {}).items():
            team_events[int(team_id)].append(event["league_id"])
            starters[(event["league_id"], int(team_id))] = {
                row["account_id"] for row in rows if row["role"] == "starter"}

    last_seen: dict[int, str] = {}
    for (team_id, account), seen in appearances.items():
        latest = max(start for start, _ in seen)
        last_seen[account] = max(last_seen.get(account, ""), latest)

    stints = []
    for (team_id, account), seen in sorted(appearances.items()):
        order = team_events[team_id]
        by_event: dict[int, list[str]] = defaultdict(list)
        for start, league in seen:
            by_event[league].append(start)
        current: list[int] = []
        groups: list[list[int]] = []
        for league in order:
            if league in by_event:
                current.append(league)
            elif current:
                groups.append(current)
                current = []
        if current:
            groups.append(current)
        for group in groups:
            starts = [start for league in group for start in by_event[league]]
            latest_event = order[-1]
            active = (group[-1] == latest_event
                      and account in starters[(latest_event, team_id)]
                      and last_seen[account] == max(starts))
            stints.append({
                "opendota_team_id": team_id,
                "account_id": account,
                "joined_at": min(starts),
                "left_at": None if active else max(starts),
                "events": group,
            })
    return stints


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    sub = parser.add_subparsers(dest="command", required=True)
    build = sub.add_parser("build", help="list games, series and teams from OpenDota")
    build.add_argument("--season", required=True)
    build.add_argument("--league", type=int, action="append", help="only rebuild these league ids")
    build.add_argument("--min-interval", type=float, default=1.0, help="seconds between requests")
    rosters = sub.add_parser("rosters", help="derive rosters from the raw cache (after fetch.py)")
    rosters.add_argument("--season", required=True)
    rosters.add_argument("--cache", default=str(RawCache().root))
    args = parser.parse_args()
    return command_build(args) if args.command == "build" else command_rosters(args)


if __name__ == "__main__":
    sys.exit(main())

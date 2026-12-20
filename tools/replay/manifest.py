"""Builds the replay manifest for a season (plan section 4, "Manifest builder").

    python -I manifest.py build   --season 2026 [--league 19719]
    python -I manifest.py rosters --season 2026
    python -I manifest.py rounds  --season 2026

``build`` lists every event's games, series and teams from OpenDota's league endpoints and writes
``manifests/<season>.json``. ``rosters`` runs after ``fetch.py``: it derives rosters from who actually played,
using only the cached payloads, and adds them to the manifest. ``rounds`` derives stages, rounds and playoff brackets
again after the season's stages change, without calling OpenDota. All steps are repeatable; ``build`` keeps rosters
already derived for events it does not rebuild.

Derived values, documented in the plan:
- a series' stage comes from the season's stage dates; a stage with a ``bracket`` format gets its upper and lower
  bracket, rounds and feeding series derived from the results (``bracket.py``), a stage with a ``groups`` format
  its groups and rounds (``stages.py``), other stages number rounds by day;
- a series OpenDota split under two series ids (two undecided parts that together make one series) is joined back;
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

import bracket  # noqa: E402
import stages  # noqa: E402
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
    def pair(games):
        return frozenset(g.get(side) for g in games for side in ("radiant_team_id", "dire_team_id"))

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


def game_winner(game: dict):
    return game.get("radiant_team_id") if game.get("radiant_win") else game.get("dire_team_id")


def merge_split_series(series_list: list[dict], problems: list[str]) -> list[dict]:
    """Joins a series that OpenDota split under two series ids back into one, e.g. a Bo5 grand final listed as 1-2 and
    0-1. Both parts must be undecided, between the same two teams with the same best-of, the second starting within
    ORPHAN_WINDOW_SECONDS of the first's last game, and their games together must make one series: no game after a
    team reached the majority, and that majority reached. The merged series keeps the first part's key; its
    ``merged_series`` lists the keys it absorbed. Returns the series list without the absorbed parts.
    """
    ordered = sorted(series_list, key=lambda s: (s["starts_at"], s["key"]))
    absorbed: set[str] = set()
    for index, first in enumerate(ordered):
        if first["key"] in absorbed or len(first["team_ids"]) != 2:
            continue
        teams = sorted(first["team_ids"])
        second = next((s for s in ordered[index + 1:] if s["key"] not in absorbed and sorted(s["team_ids"]) == teams),
                      None)
        if second is None or not continues_series(first, second):
            continue
        games = sorted(first["games"] + second["games"], key=lambda g: (g["start_time"], g["match_id"]))
        wins = single_series_wins(first["team_ids"], games, first["best_of"])
        if wins is None:
            continue  # not one series: undecided together, or games played after it was decided
        absorb_series(first, second, games, wins, problems)
        absorbed.add(second["key"])
    return [series for series in series_list if series["key"] not in absorbed]


def continues_series(first: dict, second: dict) -> bool:
    """Whether ``second`` may be the rest of ``first``: both undecided, the same best-of, and ``second`` starting within
    ORPHAN_WINDOW_SECONDS of the end of ``first``'s last game."""
    if not (first.get("incomplete") and second.get("incomplete")) or first["best_of"] != second["best_of"]:
        return False
    last = first["games"][-1]
    ends = datetime.fromisoformat(last["start_time"]).timestamp() + (last.get("duration") or 0)
    return datetime.fromisoformat(second["starts_at"]).timestamp() - ends <= ORPHAN_WINDOW_SECONDS


def single_series_wins(team_ids: list, games: list[dict], best_of: int) -> dict | None:
    """Each team's wins when ``games`` make one series (decided by the last game, none after it), else None."""
    majority = (best_of + 1) // 2
    wins = dict.fromkeys(team_ids, 0)
    decided_after = None
    for number, game in enumerate(games, start=1):
        winner = game_winner(game)
        if winner in wins:
            wins[winner] += 1
        if decided_after is None and max(wins.values()) >= majority:
            decided_after = number
    return wins if decided_after == len(games) else None


def absorb_series(first: dict, second: dict, games: list[dict], wins: dict, problems: list[str]) -> None:
    """Makes ``first`` the whole series made of both parts' ``games``; ``second`` is to be dropped."""
    winner = max(wins, key=wins.get)
    first["games"] = [dict(game, game_number=number) for number, game in enumerate(games, start=1)]
    first["score"] = {str(team): count for team, count in wins.items()}
    first["winner_team_id"] = winner
    first["draw"] = False
    first["incomplete"] = False
    first["merged_series"] = first.get("merged_series", []) + [second["key"]]
    problems[:] = [p for p in problems
                   if not any(p.startswith(f"series {key} is incomplete") for key in (first["key"], second["key"]))]
    problems.append(f"series {second['key']} continues series {first['key']} (OpenDota split it under two "
                    f"series ids); merged, {wins[winner]}-{min(wins.values())} for {winner}")


def series_wins(games, team_ids):
    wins = dict.fromkeys(team_ids, 0)
    for game in games:
        winner = game["radiant_team_id"] if game.get("radiant_win") else game["dire_team_id"]
        if winner in wins:
            wins[winner] += 1
    return wins


def build_series(key, games, problems):
    games.sort(key=lambda m: (m["start_time"], m["match_id"]))
    team_ids = sorted({m.get(side) for m in games for side in ("radiant_team_id", "dire_team_id")} - {None})
    wins = series_wins(games, team_ids)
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
    return {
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
    }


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

    series_list = [build_series(key, games, problems) for key, games in grouped.items()]

    series_list = merge_split_series(series_list, problems)
    series_list.sort(key=lambda s: (s["starts_at"], s["key"]))
    bracket_problems, groups = assign_rounds(series_list, event.get("stages", []))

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
        "groups": groups,
        "problems": problems,
        "bracket_problems": bracket_problems,
    }


def assign_rounds(series_list: list[dict], event_stages: list[dict]) -> tuple[list[str], list[dict]]:
    """Sets each series' stage and round from the season's stage dates.

    A stage with a ``bracket`` format gets its bracket derived from the results (``bracket.py``), a stage with a
    ``groups`` format its groups (``stages.py``); any other stage numbers its rounds by day ("Group stage, day 2").
    Returns the problems the derivations found and the event's groups.
    """
    stage_days: dict[str, list[date]] = defaultdict(list)
    for series in series_list:
        for key in ("bracket_section", "sources", "group"):
            series.pop(key, None)
        day = date.fromisoformat(series["starts_at"][:10])
        series["stage"] = stage_for(day, event_stages)
        stage_days[series["stage"]].append(day)
    for series in series_list:
        days = sorted(set(stage_days[series["stage"]]))
        series["round_number"] = days.index(date.fromisoformat(series["starts_at"][:10])) + 1
        series["round_name"] = f"{series['stage']}, day {series['round_number']}"

    problems: list[str] = []
    groups: list[dict] = []
    for position, stage in enumerate(event_stages):
        if stage.get("bracket") and stage.get("groups"):
            raise ValueError(f"stage {stage['name']!r} names both a bracket and a group format")
        if stage.get("bracket"):
            in_stage = [s for s in series_list if s["stage"] == stage["name"] and not s.get("draw")]
            problems += [f"{stage['name']}: {problem}" for problem in bracket.derive(in_stage, stage["bracket"])]
            later_stages = {later["name"] for later in event_stages[position + 1:]}
            later_teams = {team for s in series_list if s["stage"] in later_stages for team in s["team_ids"]}
            bracket.name_single_round(in_stage, lambda team, teams=later_teams: team in teams)
        elif stage.get("groups"):
            in_stage = sorted((s for s in series_list if s["stage"] == stage["name"]),
                              key=lambda s: (s["starts_at"], s["key"]))
            stage_groups, found = stages.derive(in_stage, stage, groups, first_sort_order=len(groups) + 1)
            groups += stage_groups
            problems += [f"{stage['name']}: {problem}" for problem in found]
    return problems, groups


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


def command_rounds(args) -> int:
    """Joins split series and derives stages, rounds and brackets again from the season's stages, without calling
    OpenDota."""
    season = load_json(HERE / "seasons" / f"{args.season}.json")
    manifest_path = HERE / "manifests" / f"{args.season}.json"
    manifest = load_json(manifest_path)
    season_stages = {event["league_id"]: event.get("stages", []) for event in season["events"]}
    for event in manifest["events"]:
        event["series"] = merge_split_series(event["series"], event.setdefault("problems", []))
        event_stages = season_stages.get(event["league_id"], [])
        event["bracket_problems"], event["groups"] = assign_rounds(event["series"], event_stages)
        print(f"{event['name']}: {len(event['bracket_problems'])} bracket problem(s)")
        for problem in event["bracket_problems"]:
            print(f"  {problem}")
    write_json(manifest_path, manifest)
    print(f"Wrote {manifest_path.relative_to(HERE)}")
    return 0


def roster_games(event, cache, index, missing, problems):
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
            yield game, payload


def record_appearances(league, game, payload, team_games, player_games, appearances, handles):
    for side, team_id in (("radiant", game["radiant_team_id"]), ("dire", game["dire_team_id"])):
        team_games[team_id] += 1
        for player in payload.get("players", []):
            is_radiant = player.get("player_slot", 0) < 128
            account = player.get("account_id")
            if account is None or is_radiant != (side == "radiant"):
                continue
            player_games[(team_id, account)].append(game["start_time"])
            appearances[(team_id, account)].append((game["start_time"], league))
            handle = player.get("name") or player.get("personaname") or f"player-{account}"
            if account not in handles or handles[account][0] <= game["start_time"]:
                handles[account] = (game["start_time"], handle)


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
        for game, payload in roster_games(event, cache, index, missing, problems):
            record_appearances(event["league_id"], game, payload, team_games, player_games, appearances, handles)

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


def membership_groups(order, seen):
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
    return by_event, groups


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
    for (_, account), seen in appearances.items():
        latest = max(start for start, _ in seen)
        last_seen[account] = max(last_seen.get(account, ""), latest)

    stints = []
    for (team_id, account), seen in sorted(appearances.items()):
        order = team_events[team_id]
        by_event, groups = membership_groups(order, seen)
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
    rounds = sub.add_parser("rounds", help="derive stages, rounds and brackets again from the season's stages")
    rounds.add_argument("--season", required=True)
    args = parser.parse_args()
    commands = {"build": command_build, "rosters": command_rosters, "rounds": command_rounds}
    return commands[args.command](args)


if __name__ == "__main__":
    sys.exit(main())

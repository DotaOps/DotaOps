"""Database-level recompute of a replayed season: base tables and manifest against the analytics views.

    python -I tools/replay/recompute_db.py --season 2026 [--league 19719] [--json report.json]

For every event of the manifest it recomputes, in Python and without the views' SQL:

- per game: the match_games row (series, number, sides, winner, duration, status) and its player rows (ten, five
  per side, team and profile attribution, is_winner), against the manifest;
- per series: the matches row (teams, best-of, status, score, winner) against the manifest, and the score against
  the series' own game winners;
- per team: games, wins, series won and lost (manifest), K/D/A totals, KDA and win rate (base tables), against
  mv_team_metrics and the matches table;
- per player: games (manifest rosters), wins, losses, K/D/A totals, KDA, win rate and average duration (base
  tables), against mv_player_metrics;
- per hero: picks, wins, win rate and average KDA (base tables), against mv_hero_metrics;
- per tournament: series and game counts and average game duration (manifest), against mv_tournament_metrics.

Rules: a game's outcome comes from match_games.winner_team_id and the player's side (is_radiant), never from the
stored is_winner, which is checked separately. A game without a known winner is left out of games, wins and losses
and reported (plan section 7, "Unknown winner"). A missing value is missing, never zero: a total or KDA over a row
with a missing value is expected to be missing, so a view that shows a number for it is a mismatch; averages are
taken over the present values only. Rounding follows Postgres round(numeric): half away from zero.

The comparison is the other half of recompute.py, which checks the raw cache against the API: this one checks the
views against the rows they are built from. Neither reads the other's source of truth.

Connection: SUPABASE_DB_URL (default jdbc:postgresql://127.0.0.1:54322/postgres), SUPABASE_DB_USER and
SUPABASE_DB_PASSWORD (default postgres/postgres, the local stack's). A non-local host is refused unless
--allow-remote-database is given. Everything runs in one read-only, repeatable-read transaction.

Without --league every event of the manifest is checked, and an event that is not loaded is a mismatch. --show N
limits the printed mismatches (default 40); --json <file> writes all of them with the notes.

Exit code: 0 when every value matches, 1 on any mismatch, 2 when the check cannot run.

Tests (the database ones alter rows inside a transaction that is rolled back, and skip without the local stack or
TI 2026):

    python -I -m unittest discover -s tools/replay -p "test_*.py" -v

Limit: a value the importer stored wrongly in both the rows and the views (a parse error, for example) agrees with
itself here; recompute.py catches it against the cache.
"""

from __future__ import annotations

import argparse
import hashlib
import json
import os
import sys
import uuid
from collections import defaultdict
from dataclasses import dataclass, field
from decimal import ROUND_HALF_UP, Decimal, localcontext
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import pgwire  # noqa: E402

MV_WINS = "mv wins"
MV_WIN_RATE = "mv win_rate"
HERE = Path(__file__).resolve().parent


# -- values ----------------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Missing:
    """An expected value that cannot be known from the inputs. Only a missing (null) actual value matches it."""

    reason: str

    def __str__(self) -> str:
        return f"missing ({self.reason})"


def replay_id(key: str) -> str:
    """Java's UUID.nameUUIDFromBytes("dotaops-replay:" + key), as ReplayNaming.id does."""
    digest = bytearray(hashlib.md5(("dotaops-replay:" + key).encode("utf-8"), usedforsecurity=False).digest())
    digest[6] = (digest[6] & 0x0F) | 0x30
    digest[8] = (digest[8] & 0x3F) | 0x80
    return str(uuid.UUID(bytes=bytes(digest)))


def round_half_up(value: Decimal, places: int) -> Decimal:
    return value.quantize(Decimal(1).scaleb(-places), rounding=ROUND_HALF_UP)


def total(values: list, what: str):
    absent = sum(1 for value in values if value is None)
    if absent:
        return Missing(f"{what} missing in {absent} of {len(values)} row(s)")
    return sum(values)


def kda(kills, assists, deaths):
    for value in (kills, assists, deaths):
        if isinstance(value, Missing):
            return value
    if deaths == 0:  # as the views: no deaths gives kills + assists
        return Decimal(kills + assists)
    return round_half_up(Decimal(kills + assists) / Decimal(deaths), 2)


def rate(wins: int, games: int):
    return None if games == 0 else round_half_up(Decimal(wins) * 100 / Decimal(games), 2)


def mean_int(values: list):
    present = [value for value in values if value is not None]
    return int(round_half_up(Decimal(sum(present)) / len(present), 0)) if present else None


def same(expected, actual) -> bool:
    if isinstance(expected, Missing):
        return actual is None
    if expected is None or actual is None:
        return expected is None and actual is None
    if isinstance(expected, bool) or isinstance(actual, bool):
        return expected is actual
    if isinstance(expected, (int, Decimal)) and isinstance(actual, (int, Decimal)):
        return Decimal(expected) == Decimal(actual)
    return expected == actual


def shown(value):
    if isinstance(value, (Missing, Decimal)):
        return str(value)
    return value


class Checks:
    def __init__(self):
        self.compared = 0
        self.mismatches: list[dict] = []
        self.notes: list[str] = []

    def check(self, scope: str, name: str, expected, actual) -> None:
        self.compared += 1
        if not same(expected, actual):
            self.mismatches.append({"scope": scope, "field": name, "expected": shown(expected), "actual": shown(actual)})

    def absent(self, scope: str, what: str) -> None:
        self.compared += 1
        self.mismatches.append({"scope": scope, "field": what, "expected": "present", "actual": "absent"})

    def unexpected(self, scope: str, what: str) -> None:
        self.compared += 1
        self.mismatches.append({"scope": scope, "field": what, "expected": "absent", "actual": "present"})


# -- loading ---------------------------------------------------------------------------------------------------------

def uuid_list(ids) -> str:
    return ", ".join(f"'{uuid.UUID(str(value))}'" for value in ids) or "null"


def int_list(values) -> str:
    return ", ".join(str(int(value)) for value in values) or "null"


def load(conn: pgwire.Connection, tournament_ids: list[str], team_ids: set[int], accounts: set[int]) -> dict:
    tids = uuid_list(tournament_ids)
    matches_in = f"select id from public.matches where tournament_id in ({tids})"
    games_in = f"select id from public.match_games where match_id in ({matches_in})"
    return {
        "tournaments": conn.query(
            f"select id::text, is_public, settings->>'dataset' as dataset from public.tournaments where id in ({tids})"),
        "teams": conn.query(
            f"select id::text, opendota_team_id from public.teams where opendota_team_id in ({int_list(team_ids)})"),
        "profiles": conn.query(
            "select id::text, opendota_account_id from public.profiles "
            f"where opendota_account_id in ({int_list(accounts)})"),
        "matches": conn.query(
            "select id::text, tournament_id::text, status::text, best_of, team_a_id::text, team_b_id::text, "
            f"score_a, score_b, winner_team_id::text from public.matches where tournament_id in ({tids})"),
        "games": conn.query(
            "select id::text, match_id::text, game_number, status::text, dota_match_id, radiant_team_id::text, "
            "dire_team_id::text, winner_team_id::text, duration_seconds "
            f"from public.match_games where match_id in ({matches_in})"),
        "players": conn.query(
            "select id::text, match_id::text, match_game_id::text, team_id::text, profile_id::text, hero_id::text, "
            "dota_account_id, is_radiant, is_winner, kills, deaths, assists, duration_seconds "
            f"from public.match_players where match_id in ({matches_in}) or match_game_id in ({games_in})"),
        "mv_team": conn.query(
            "select team_id::text, tournament_id::text, games_played, wins, kills, deaths, assists, kda, win_rate "
            f"from public.mv_team_metrics where tournament_id in ({tids})"),
        "mv_player": conn.query(
            "select profile_id::text, tournament_id::text, games_played, wins, losses, kills, deaths, assists, kda, "
            f"win_rate, avg_duration_seconds from public.mv_player_metrics where tournament_id in ({tids})"),
        "mv_hero": conn.query(
            "select hero_id::text, tournament_id::text, picks, wins, win_rate, avg_kda "
            f"from public.mv_hero_metrics where tournament_id in ({tids})"),
        "mv_tournament": conn.query(
            "select tournament_id::text, series_count, finished_series_count, games_count, finished_games_count, "
            f"avg_game_duration_seconds from public.mv_tournament_metrics where tournament_id in ({tids})"),
    }


# -- recompute -------------------------------------------------------------------------------------------------------

@dataclass
class Tally:
    """Player rows of one team, player or hero, restricted to games with a known outcome."""

    games: set = field(default_factory=set)
    wins: set = field(default_factory=set)
    rows: int = 0
    won_rows: int = 0
    kills: list = field(default_factory=list)
    deaths: list = field(default_factory=list)
    assists: list = field(default_factory=list)
    durations: list = field(default_factory=list)

    def add(self, game_key: str, won: bool, row: dict, duration) -> None:
        self.games.add(game_key)
        if won:
            self.wins.add(game_key)
            self.won_rows += 1
        self.rows += 1
        self.kills.append(row["kills"])
        self.deaths.append(row["deaths"])
        self.assists.append(row["assists"])
        self.durations.append(duration)

    def totals(self):
        return total(self.kills, "kills"), total(self.deaths, "deaths"), total(self.assists, "assists")


class EventIndex:
    """One event's database rows, looked up by their replay and source identifiers."""

    def __init__(self, event: dict, manifest: dict, db: dict):
        self.league = event["league_id"]
        self.label = event["name"]
        self.tid = replay_id(f"tournament:{self.league}")
        self.team_names = {team["opendota_team_id"]: team["name"].strip() for team in event["teams"]}
        self.player_names = manifest.get("players", {})
        self.team_uuid = {row["opendota_team_id"]: row["id"] for row in db["teams"]}
        self.team_of = {value: key for key, value in self.team_uuid.items()}
        self.profile_uuid = {row["opendota_account_id"]: row["id"] for row in db["profiles"]}
        self.profile_of = {value: key for key, value in self.profile_uuid.items()}

    def index_matches(self, db: dict):
        self.matches = {row["id"]: row for row in db["matches"] if row["tournament_id"] == self.tid}
        self.games_by_match = defaultdict(list)
        for game in db["games"]:
            if game["match_id"] in self.matches:
                self.games_by_match[game["match_id"]].append(game)
        self.games_by_dota_id = {game["dota_match_id"]: game for games in self.games_by_match.values() for game in games}
        self.game_by_id = {game["id"]: game for game in self.games_by_dota_id.values()}
        self.rows_by_game = defaultdict(list)
        for row in db["players"]:
            game = self.game_by_id.get(row["match_game_id"])
            if game is not None:
                self.rows_by_game[game["id"]].append(row)
            elif row["match_id"] in self.matches:
                self.rows_by_game["legacy-match:" + row["match_id"]].append(row)

    def team_label(self, team) -> str:
        return self.team_names.get(team, str(team))


class ManifestTotals:
    def __init__(self):
        self.expected_team_games = defaultdict(set)
        self.expected_team_wins = defaultdict(set)
        self.expected_series = defaultdict(lambda: [0, 0])
        self.actual_series = defaultdict(lambda: [0, 0])
        self.durations = []
        self.game_count = 0
        self.unknown_outcomes = []
        self.seen_matches = set()
        self.seen_games = set()

    def record_game(self, entry):
        self.game_count += 1
        dota_id = str(entry["match_id"])
        radiant, dire = entry.get("radiant_team_id"), entry.get("dire_team_id")
        radiant_win = entry.get("radiant_win")
        winner = None
        if radiant_win is not None:
            winner = radiant if radiant_win else dire
        self.durations.append(entry.get("duration"))
        if winner is None:
            self.unknown_outcomes.append(dota_id)
        else:
            for team in (radiant, dire):
                self.expected_team_games[team].add(dota_id)
            self.expected_team_wins[winner].add(dota_id)
        return winner


def check_series_result(index, checks, totals, scope, series, match):
    match_id = match["id"]
    teams = series["team_ids"]
    checks.check(scope, "status", "finished", match["status"])
    checks.check(scope, "best_of", series["best_of"], match["best_of"])
    side_a, side_b = index.team_of.get(match["team_a_id"]), index.team_of.get(match["team_b_id"])
    checks.check(scope, "teams", sorted(teams), sorted(team for team in (side_a, side_b) if team is not None))
    score = {int(team): value for team, value in series.get("score", {}).items()}
    checks.check(scope, "score_a", score.get(side_a, Missing("no manifest score")), match["score_a"])
    checks.check(scope, "score_b", score.get(side_b, Missing("no manifest score")), match["score_b"])
    checks.check(scope, "winner_team", series.get("winner_team_id"), index.team_of.get(match["winner_team_id"]))
    game_winners = defaultdict(int)
    for game in index.games_by_match.get(match_id, []):
        if game["winner_team_id"] is not None:
            game_winners[game["winner_team_id"]] += 1
    checks.check(scope, "score_a = games won (base tables)", game_winners[match["team_a_id"]], match["score_a"])
    checks.check(scope, "score_b = games won (base tables)", game_winners[match["team_b_id"]], match["score_b"])
    checks.check(scope, "game count", len(series["games"]), len(index.games_by_match.get(match_id, [])))
    winner = index.team_of.get(match["winner_team_id"])
    if winner is not None:
        for team in (side_a, side_b):
            if team is not None:
                totals.actual_series[team][0 if team == winner else 1] += 1


def check_series(index, checks, totals, series):
    scope = f"{index.label} series {series['key']}"
    match_id = replay_id(f"match:{index.league}:{series['key']}")
    totals.seen_matches.add(match_id)
    teams = series["team_ids"]
    if series.get("winner_team_id") is not None:
        for team in teams:
            totals.expected_series[team][0 if team == series["winner_team_id"] else 1] += 1
    match = index.matches.get(match_id)
    if match is None:
        checks.absent(scope, "matches row")
    else:
        check_series_result(index, checks, totals, scope, series, match)
    for entry in series["games"]:
        winner = totals.record_game(entry)
        check_game(index, checks, totals, entry, match_id, scope, winner)


def check_game(index, checks, totals, entry, match_id, scope, winner):
    dota_id = str(entry["match_id"])
    gscope = f"{scope} game {dota_id}"
    radiant, dire = entry.get("radiant_team_id"), entry.get("dire_team_id")
    game = index.games_by_dota_id.get(dota_id)
    if game is None:
        checks.absent(gscope, "match_games row")
        return
    totals.seen_games.add(game["id"])
    checks.check(gscope, "series", match_id, game["match_id"])
    checks.check(gscope, "game_number", entry.get("game_number"), game["game_number"])
    checks.check(gscope, "status", "finished", game["status"])
    checks.check(gscope, "radiant_team", radiant, index.team_of.get(game["radiant_team_id"]))
    checks.check(gscope, "dire_team", dire, index.team_of.get(game["dire_team_id"]))
    checks.check(gscope, "winner_team",
                 Missing("no radiant_win in manifest") if winner is None else winner,
                 index.team_of.get(game["winner_team_id"]))
    checks.check(gscope, "duration_seconds",
                 entry.get("duration") if entry.get("duration") is not None else Missing("no duration"),
                 game["duration_seconds"])
    check_player_rows(index, checks, gscope, game, radiant, dire, winner)


def check_player_rows(index, checks, gscope, game, radiant, dire, winner):
    rows = index.rows_by_game.get(game["id"], [])
    checks.check(gscope, "player rows", 10, len(rows))
    checks.check(gscope, "radiant player rows", 5, sum(1 for row in rows if row["is_radiant"] is True))
    for row in rows:
        account = row["dota_account_id"]
        rscope = f"{gscope} player {index.player_names.get(str(account), account)}"
        side = radiant if row["is_radiant"] else dire
        if row["is_radiant"] is None:
            checks.absent(rscope, "is_radiant")
            continue
        checks.check(rscope, "team", side, index.team_of.get(row["team_id"]))
        checks.check(rscope, "is_winner", None if winner is None else side == winner, row["is_winner"])
        if account is None:
            checks.absent(rscope, "dota_account_id")
        else:
            checks.check(rscope, "profile", account, index.profile_of.get(row["profile_id"]))


def check_manifest(index, checks, event):
    totals = ManifestTotals()
    for series in event["series"]:
        check_series(index, checks, totals, series)

    for match_id in index.matches:
        if match_id not in totals.seen_matches:
            checks.unexpected(f"{index.label} series", f"matches row {match_id} that the manifest does not list")
    for game_id, game in index.game_by_id.items():
        if game_id not in totals.seen_games:
            checks.unexpected(f"{index.label} game {game['dota_match_id']}", "match_games row that the manifest does not list")
    return totals


class PlayerTallies:
    """Totals for rows with a known outcome, grouped by team, player and hero."""

    def __init__(self):
        self.team_tally = defaultdict(Tally)
        self.player_tally = defaultdict(Tally)
        self.hero_tally = defaultdict(Tally)
        self.player_side_games = defaultdict(int)
        self.hero_rows_without_id = 0
        self.excluded_rows = 0

    def add_game(self, index, game_key, rows):
        game = index.game_by_id.get(game_key)
        if game is None:  # legacy rows without a game: outcome from the series winner
            match = index.matches[game_key.split(":", 1)[1]]
            winner_uuid, radiant_uuid, dire_uuid, duration = match["winner_team_id"], None, None, None
        else:
            winner_uuid, radiant_uuid, dire_uuid = game["winner_team_id"], game["radiant_team_id"], game["dire_team_id"]
            duration = game["duration_seconds"]
        for row in rows:
            side_uuid = row["team_id"] if game is None else player_side(row, radiant_uuid, dire_uuid)
            if winner_uuid is None or side_uuid is None:
                self.excluded_rows += 1
                continue
            self.add_player(game_key, side_uuid, side_uuid == winner_uuid, row, duration)

    def add_player(self, game_key, side_uuid, won, row, duration):
        row_duration = duration if duration is not None else row["duration_seconds"]
        self.team_tally[side_uuid].add(game_key, won, row, row_duration)
        if row["profile_id"] is not None:
            self.player_tally[row["profile_id"]].add(game_key, won, row, row_duration)
            self.player_side_games[(row["profile_id"], side_uuid)] += 1
        if row["hero_id"] is not None:
            self.hero_tally[row["hero_id"]].add(game_key, won, row, row_duration)
        else:
            self.hero_rows_without_id += 1


def player_side(row, radiant_uuid, dire_uuid):
    if row["is_radiant"]:
        return radiant_uuid
    return dire_uuid if row["is_radiant"] is False else None


def tally_players(index, checks, totals):
    tallies = PlayerTallies()
    for game_key, players in index.rows_by_game.items():
        tallies.add_game(index, game_key, players)
    if tallies.excluded_rows:
        checks.notes.append(f"{index.label}: {tallies.excluded_rows} player row(s) left out: game without a known winner or side")
    if totals.unknown_outcomes:
        checks.notes.append(f"{index.label}: {len(totals.unknown_outcomes)} manifest game(s) without a winner left out of "
                            f"games, wins and losses: {', '.join(totals.unknown_outcomes)}")
    if tallies.hero_rows_without_id:
        checks.notes.append(f"{index.label}: {tallies.hero_rows_without_id} player row(s) without a hero id, left out of heroes")
    return tallies


def check_team_metrics(index, checks, db, totals, tallies):
    mv_team = {row["team_id"]: row for row in db["mv_team"] if row["tournament_id"] == index.tid}
    all_teams = set(totals.expected_team_games) | set(index.team_names)
    for team in sorted(all_teams, key=index.team_label):
        scope = f"{index.label} team {index.team_label(team)}"
        team_id = index.team_uuid.get(team)
        tally = tallies.team_tally.get(team_id, Tally())
        games, wins = len(totals.expected_team_games[team]), len(totals.expected_team_wins[team])
        checks.check(scope, "series won (matches)", totals.expected_series[team][0], totals.actual_series[team][0])
        checks.check(scope, "series lost (matches)", totals.expected_series[team][1], totals.actual_series[team][1])
        checks.check(scope, "games (base tables vs manifest)", games, len(tally.games))
        checks.check(scope, "wins (base tables vs manifest)", wins, len(tally.wins))
        row = mv_team.pop(team_id, None)
        if row is None:
            if games:
                checks.absent(scope, "mv_team_metrics row")
            continue
        kills, deaths, assists = tally.totals()
        checks.check(scope, "mv games_played", games, row["games_played"])
        checks.check(scope, MV_WINS, wins, row["wins"])
        checks.check(scope, MV_WIN_RATE, rate(wins, games), row["win_rate"])
        checks.check(scope, "mv kills", kills, row["kills"])
        checks.check(scope, "mv deaths", deaths, row["deaths"])
        checks.check(scope, "mv assists", assists, row["assists"])
        checks.check(scope, "mv kda", kda(kills, assists, deaths), row["kda"])
    for team_id in mv_team:
        checks.unexpected(f"{index.label} team {index.team_of.get(team_id, team_id)}", "mv_team_metrics row")
    return all_teams


def player_appearances(event, tallies):
    roster = defaultdict(dict)
    for team_key, members in (event.get("rosters") or {}).items():
        for member in members:
            roster[member["account_id"]][int(team_key)] = member["games"]
    appearances = defaultdict(dict)
    for (profile, side), count in tallies.player_side_games.items():
        appearances[profile][side] = count
    return roster, appearances


def check_player_metrics(index, checks, db, event, tallies):
    roster, appearances = player_appearances(event, tallies)
    mv_player = {row["profile_id"]: row for row in db["mv_player"] if row["tournament_id"] == index.tid}
    accounts_in_event = set(roster) | {
        index.profile_of[profile] for profile in tallies.player_tally if profile in index.profile_of}
    for account in sorted(accounts_in_event):
        scope = f"{index.label} player {index.player_names.get(str(account), account)}"
        profile = index.profile_uuid.get(account)
        if profile is None:
            checks.absent(scope, "profiles row with this opendota_account_id")
            continue
        sides = set(roster[account]) | {index.team_of.get(side, side) for side in appearances[profile].keys()}
        for team in sorted(sides, key=str):
            checks.check(f"{scope} for {index.team_label(team)}", "games (base tables vs manifest roster)",
                         roster[account].get(team, 0), appearances[profile].get(index.team_uuid.get(team), 0))
        tally = tallies.player_tally.get(profile, Tally())
        row = mv_player.pop(profile, None)
        if row is None:
            if tally.rows:
                checks.absent(scope, "mv_player_metrics row")
            continue
        manifest_games = sum(roster[account].values())
        kills, deaths, assists = tally.totals()
        checks.check(scope, "mv games_played (manifest roster)", manifest_games, row["games_played"])
        checks.check(scope, "mv games_played", tally.rows, row["games_played"])
        checks.check(scope, MV_WINS, tally.won_rows, row["wins"])
        checks.check(scope, "mv losses", tally.rows - tally.won_rows, row["losses"])
        checks.check(scope, MV_WIN_RATE, rate(tally.won_rows, tally.rows), row["win_rate"])
        checks.check(scope, "mv kills", kills, row["kills"])
        checks.check(scope, "mv deaths", deaths, row["deaths"])
        checks.check(scope, "mv assists", assists, row["assists"])
        checks.check(scope, "mv kda", kda(kills, assists, deaths), row["kda"])
        checks.check(scope, "mv avg_duration_seconds", mean_int(tally.durations), row["avg_duration_seconds"])
    for profile in mv_player:
        checks.unexpected(f"{index.label} player {index.profile_of.get(profile, profile)}", "mv_player_metrics row")
    return accounts_in_event


def check_hero_metrics(index, checks, db, tallies):
    mv_hero = {row["hero_id"]: row for row in db["mv_hero"] if row["tournament_id"] == index.tid}
    for hero, tally in sorted(tallies.hero_tally.items()):
        scope = f"{index.label} hero {hero}"
        row = mv_hero.pop(hero, None)
        if row is None:
            checks.absent(scope, "mv_hero_metrics row")
            continue
        checks.check(scope, "mv picks", tally.rows, row["picks"])
        checks.check(scope, MV_WINS, tally.won_rows, row["wins"])
        checks.check(scope, MV_WIN_RATE, rate(tally.won_rows, tally.rows), row["win_rate"])
        checks.check(scope, "mv avg_kda", hero_avg_kda(tally), row["avg_kda"])
    for hero in mv_hero:
        checks.unexpected(f"{index.label} hero {hero}", "mv_hero_metrics row")


def check_event(event: dict, manifest: dict, db: dict, checks: Checks) -> dict:
    index = EventIndex(event, manifest, db)
    tournament = next((row for row in db["tournaments"] if row["id"] == index.tid), None)
    if tournament is None:
        checks.absent(index.label, f"tournament {index.tid}")
        return {"league_id": index.league, "name": index.label, "loaded": False}
    checks.check(index.label, "settings.dataset", manifest["dataset"], tournament["dataset"])
    for team in index.team_names:
        if team not in index.team_uuid:
            checks.absent(f"{index.label} team {index.team_label(team)}", "teams row with this opendota_team_id")
    index.index_matches(db)
    totals = check_manifest(index, checks, event)
    tallies = tally_players(index, checks, totals)
    all_teams = check_team_metrics(index, checks, db, totals, tallies)
    accounts_in_event = check_player_metrics(index, checks, db, event, tallies)
    check_hero_metrics(index, checks, db, tallies)

    # Tournament
    scope = f"{index.label} summary"
    row = next((r for r in db["mv_tournament"] if r["tournament_id"] == index.tid), None)
    if row is None:
        checks.absent(scope, "mv_tournament_metrics row")
    else:
        checks.check(scope, "mv series_count", len(event["series"]), row["series_count"])
        checks.check(scope, "mv finished_series_count", len(event["series"]), row["finished_series_count"])
        checks.check(scope, "mv games_count", totals.game_count, row["games_count"])
        checks.check(scope, "mv finished_games_count", totals.game_count, row["finished_games_count"])
        checks.check(scope, "mv avg_game_duration_seconds", mean_int(totals.durations), row["avg_game_duration_seconds"])

    return {
        "league_id": index.league,
        "name": index.label,
        "loaded": True,
        "series": len(event["series"]),
        "games": totals.game_count,
        "teams": len(all_teams),
        "players": len(accounts_in_event),
        "heroes": len(tallies.hero_tally),
        "series_won_lost": {index.team_label(team): record for team, record in sorted(
            totals.expected_series.items(), key=lambda item: index.team_label(item[0]))},
    }


def hero_avg_kda(tally: Tally):
    """avg(per-row KDA), rounded to two places; missing when a row lacks kills, deaths or assists."""
    for values, what in ((tally.kills, "kills"), (tally.deaths, "deaths"), (tally.assists, "assists")):
        result = total(values, what)
        if isinstance(result, Missing):
            return result
    with localcontext() as context:
        context.prec = 50
        per_row = [Decimal(k + a) / Decimal(d) if d else Decimal(k + a)
                   for k, d, a in zip(tally.kills, tally.deaths, tally.assists)]
        return round_half_up(sum(per_row) / len(per_row), 2)


def run(conn: pgwire.Connection, manifest: dict, leagues: list[int] | None = None) -> tuple[Checks, list[dict]]:
    events = [event for event in manifest["events"] if not leagues or event["league_id"] in leagues]
    team_ids, accounts = set(), {int(account) for account in manifest.get("players", {})}
    for event in events:
        team_ids |= {team["opendota_team_id"] for team in event["teams"]}
        for roster in (event.get("rosters") or {}).values():
            accounts |= {member["account_id"] for member in roster}
    db = load(conn, [replay_id(f"tournament:{event['league_id']}") for event in events], team_ids, accounts)
    # Accounts seen in the rows but absent from the manifest still need their profile ids.
    extra = {row["dota_account_id"] for row in db["players"] if row["dota_account_id"] is not None} - accounts
    if extra:
        db["profiles"] += load_profiles(conn, extra)
    checks = Checks()
    reports = [check_event(event, manifest, db, checks) for event in events]
    return checks, reports


def load_profiles(conn: pgwire.Connection, accounts: set[int]) -> list[dict]:
    return conn.query("select id::text, opendota_account_id from public.profiles "
                      f"where opendota_account_id in ({int_list(accounts)})")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--league", type=int, action="append", help="only these league ids")
    parser.add_argument("--db-url", default=os.environ.get("SUPABASE_DB_URL") or pgwire.DEFAULT_URL)
    parser.add_argument("--allow-remote-database", action="store_true",
                        help="connect to a database that is not on this machine (no TLS; avoid)")
    parser.add_argument("--json", type=Path, help="also write the full report to this file")
    parser.add_argument("--show", type=int, default=40, help="mismatches to print (default 40)")
    args = parser.parse_args()

    with (HERE / "manifests" / f"{args.season}.json").open(encoding="utf-8") as handle:
        manifest = json.load(handle)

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
            checks, reports = run(conn, manifest, args.league)
        finally:
            conn.query("rollback")

    if not reports:
        print("No event selected.", file=sys.stderr)
        return 2

    for report in reports:
        if report["loaded"]:
            print(f"{report['name']}: {report['series']} series, {report['games']} games, {report['teams']} teams, "
                  f"{report['players']} players, {report['heroes']} heroes")
        else:
            print(f"{report['name']}: not loaded")
    for note in checks.notes:
        print(f"note: {note}")
    for mismatch in checks.mismatches[:args.show]:
        print(f"MISMATCH {mismatch['scope']}: {mismatch['field']}: expected {mismatch['expected']}, "
              f"got {mismatch['actual']}")
    if len(checks.mismatches) > args.show:
        print(f"... {len(checks.mismatches) - args.show} more (use --json for all)")
    matched = checks.compared - len(checks.mismatches)
    print(f"{matched}/{checks.compared} values match; {len(checks.mismatches)} mismatch(es)")

    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        with args.json.open("w", encoding="utf-8", newline="\n") as handle:
            json.dump({"season_id": manifest["season_id"], "dataset": manifest["dataset"],
                       "values_compared": checks.compared, "values_matched": matched, "events": reports,
                       "notes": checks.notes, "mismatches": checks.mismatches}, handle, indent=2, ensure_ascii=False)
            handle.write("\n")
    return 1 if checks.mismatches else 0


if __name__ == "__main__":
    sys.exit(main())

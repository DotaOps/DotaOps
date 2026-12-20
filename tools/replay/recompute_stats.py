"""Independent recompute of the public stats tables (public analytics plan, phase 2), compared with the API.

    python -I tools/replay/recompute_stats.py --season 2026 [--api http://127.0.0.1:8080] [--json report.json]
                                              [--show 30] [--unscoped] [--allow-remote-api]

From the manifest, the raw cache (payloads read through RawCache.read, which verifies checksums), heroes.json and the
cached patch constants only, never the database or the Java code, it computes every value of

- GET /api/public/stats/heroes, /players and /teams (docs/reference/public-analytics-api.md): every field of every row,
  scope.games and scope.gamesWithDraft, page metadata of every page (size=200), the default sort (games desc) and a
  second page size (page=1, size=20) against the same order;
- GET /api/public/stats/filters: the season's tournaments, patches, teams and heroes with their fields, and each
  list's order (a hero's id must be the heroId the heroes table gives it); a team entry has exactly id, name, tag,
  slug and logoUrl.

The links of phase 4 (contract section 15) are part of the rows: the players row's teamSlug is the slug of its teamId,
the teams row and each /filters team carry the team's slug.

Scopes. Inside each tournament of the season (exact on any database): the tournament alone; with patchId 60 and 61
(each patch of the season; a patch the tournament did not play gives an empty result); positions 1 and 5 (heroes and
players); the tournament's two teams with the most complete games (all three tables); minGames=1 (heroes) and
minGames=10 (all three). Without tournamentId (season-wide): the season alone, each patch, positions 1 to 5, the
season's two teams with the most complete games, minGames=1 (heroes) and minGames=20. A local database can hold
public test tournaments besides the season, so the season-wide scopes run only when the API's unfiltered
scope.games equals the season's game count, or with --unscoped (a database that holds only the season, such as the
hosted demo); otherwise one line says they were skipped. /filters must then list exactly the season; without them,
the season's entries must be present and other entries are allowed.

Dataset (contract section 1). The replayed tournaments are public and finished, so a game counts when its payload
has a boolean radiant_win (the winner) and at least one player row. A game's teams come from the payload's
radiant_team_id and dire_team_id; when only one of them is one of the series' teams, the other side is the series'
other team (GameSideResolver's id rule). The roster and organizer fallbacks are not replicated: a game they would
decide is left out and listed. A series without two teams of the manifest is skipped, as the replay skips it. Player
rows follow the normalizer: kills, deaths, assists, last hits and denies are 0 when missing or negative; GPM, XPM,
net worth, damage, healing and level are kept as they are and skipped by averages when missing. A row is linked to a
profile when its account is in a roster of the manifest (the replay creates exactly those profiles). Positions come
from recompute_advanced.team_positions; only high and medium confidence count. The draft comes from picks_bans with
recompute_advanced's validation (an unparsed game has none); a draft row counts for bans and contest only when its
hero is in heroes.json (match_game_draft.hero_id not null). Series results come from the manifest: the winner only
when the winner reached the majority of the best-of (ReplayManifest.decidedWinnerTeamId).

Rules where the contract leaves room, as the backend implements them (coordinator's notes, 6 December 2026):

1. Order: games descending, then lower(name), then name, then id as a lowercase uuid string, ascending. Postgres
   lowers only ASCII letters under collate "C", and so does this script; a tie between non-ASCII names that still
   disagrees is listed as a note, not a mismatch. /filters teams use the same name order.
2. Names: a hero's localized name; a player's display name trimmed, or the nickname when that is empty.
3. Heroes with position: only heroes with counted rows at that position; bans, banRate and contestRate are null.
   A hero that was only banned has games 0, null win rates, averages and KDA, and pickRate 0.00.
4. Bans count draft bans in games in scope; contestRate is the number of games in scope in which the hero has any
   draft row (pick or ban) over scope.gamesWithDraft. Picks are never taken from player rows.
5. teamId: rows of that team only; the scope is the games in which the team has a counted row; the team's side in a
   game is the side of its rows, and only that side's draft rows count for bans and contest.
6. Player's team: the most rows; ties go to the team with the latest game (coalesce(match_games.started_at,
   matches.started_at)), then to the lower team id. mostPlayedPosition ties go to the lower number.
7. Teams: scope.games and scope.gamesWithDraft are those of the other tables (every game in scope, not only complete
   ones). games, wins, losses, the per-game sums and the durations use complete games (ten player rows) only.
   seriesLosses counts series won by another team.

Readings of this script where neither the contract nor those notes decide (listed in the report as well):

- "Counted rows" in a field definition are the rows after the row filters (teamId, position), so a player's team and
  most-played position come from the same rows as games.
- The teams table counts series only from the team's complete games in scope (section 6, "only complete games count").
- avgDurationSeconds, avgDurationWinsSeconds and avgDurationLossesSeconds are averages, so rounded to two decimals.
- KDA over no rows is null; totalPages is ceil(totalElements / size) (0 or 1 for an empty result), hasNext and
  hasPrevious follow page and totalPages. /filters tournaments are checked newest first by startsAt, patches by id
  descending, teams in the name order of rule 1.
- A replayed team whose name collides with another's gets " (<team id>)" depending on load order, so either name
  candidate of ReplayNaming is accepted. heroId is a random uuid in the catalog: it is checked to be present and the
  same for a hero in every response, nothing more.
- A team's slug is the first of ReplayNaming.slugCandidates(name, "team-<OpenDota team id>") (team_slugs); when its
  name is one of two candidates or two teams' first slugs collide, every candidate is accepted. A team that holds a
  slug from before the replay pushes the replayed team to its next candidate and shows up as a mismatch.
- Season-wide scopes expect the public dataset to be exactly the replayed season (see Scopes). Profiles and teams that
  existed before the replay keep their own ids and show up as missing rows (as in recompute.py).

Every rate and average is computed with Decimal and rounded to two decimals half away from zero; counts must match
exactly; null where the contract says null. A 429 waits for the next minute (recompute.Api). An API that is not on
this machine is refused unless --allow-remote-api is given.

Exit code: 0 when every value matches, 1 on any mismatch, 2 when the check cannot run (cache, manifest or API).
"""

from __future__ import annotations

import argparse
import ipaddress
import json
import math
import re
import sys
import unicodedata
import urllib.parse
from collections import Counter, defaultdict
from dataclasses import dataclass
from datetime import datetime, timezone
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import recompute_advanced as ra  # noqa: E402
from cache import RawCache  # noqa: E402
from recompute import Api, ApiError, Comparison, equal, replay_id  # noqa: E402

HERE = Path(__file__).resolve().parent
TWO_PLACES = Decimal("0.01")
PAGE_SIZE = 200
MAX_PAGES = 50
COUNTED_CONFIDENCE = ("high", "medium")
LOCAL_API_HOSTS = {"localhost"}
HERO_ASSET_BASE_URL = "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/heroes"
HERO_NAME_PREFIX = "npc_dota_hero_"

CLAMPED_STATS = ("kills", "deaths", "assists", "last_hits", "denies")
NULLABLE_STATS = ("gold_per_min", "xp_per_min", "net_worth", "hero_damage", "tower_damage", "hero_healing", "level")
ROW_AVERAGES = (("avgKills", "kills"), ("avgDeaths", "deaths"), ("avgAssists", "assists"),
                ("avgGpm", "gold_per_min"), ("avgXpm", "xp_per_min"), ("avgLastHits", "last_hits"),
                ("avgDenies", "denies"), ("avgLevel", "level"), ("avgHeroDamage", "hero_damage"),
                ("avgTowerDamage", "tower_damage"), ("avgHealing", "hero_healing"), ("avgNetWorth", "net_worth"))
TEAM_SUMS = ROW_AVERAGES[:7]

HERO_FIELDS = ("heroId", "dotaHeroId", "name", "slug", "iconUrl", "imageUrl", "games", "wins", "losses", "winRate",
               "radiantGames", "radiantWinRate", "direGames", "direWinRate", "pickRate", "bans", "banRate",
               "contestRate", "kda") + tuple(field for field, _ in ROW_AVERAGES)
PLAYER_FIELDS = ("profileId", "name", "teamId", "teamName", "teamSlug", "teamLogoUrl", "games", "wins", "losses",
                 "winRate", "mostPlayedPosition", "kda") + tuple(field for field, _ in ROW_AVERAGES)
TEAM_FIELDS = ("teamId", "name", "tag", "slug", "logoUrl", "games", "wins", "losses", "winRate", "series", "seriesWins",
               "seriesLosses") + tuple(field for field, _ in TEAM_SUMS) + (
               "avgDurationSeconds", "avgDurationWinsSeconds", "avgDurationLossesSeconds")
FILTER_TEAM_FIELDS = ("id", "name", "tag", "slug", "logoUrl")
TABLES = {  # table: (fields, id field, default minGames)
    "heroes": (HERO_FIELDS, "heroId", 0),
    "players": (PLAYER_FIELDS, "profileId", 1),
    "teams": (TEAM_FIELDS, "teamId", 1),
}


# Values -----------------------------------------------------------------------------------------------------------

def round2(value: Decimal) -> Decimal:
    """Postgres round(numeric, 2): half away from zero (ROUND_HALF_UP rounds ties away from zero in decimal)."""
    return value.quantize(TWO_PLACES, rounding=ROUND_HALF_UP)


def rate(part: int, whole: int) -> Decimal | None:
    """A percentage from 0 to 100; null with a zero denominator."""
    return round2(Decimal(part) * 100 / Decimal(whole)) if whole else None


def mean(values) -> Decimal | None:
    """The mean of the present values; null when none is left. Missing is never zero."""
    present = [value for value in values if value is not None]
    return round2(Decimal(sum(present)) / Decimal(len(present))) if present else None


def kda(rows) -> Decimal | None:
    """(sum of kills + sum of assists) / max(sum of deaths, 1); null over no rows."""
    if not rows:
        return None
    kills = sum(row.values["kills"] for row in rows)
    assists = sum(row.values["assists"] for row in rows)
    deaths = sum(row.values["deaths"] for row in rows)
    return round2(Decimal(kills + assists) / Decimal(max(deaths, 1)))


def is_int(value) -> bool:
    return isinstance(value, int) and not isinstance(value, bool)


def ascii_lower(text: str) -> str:
    """Postgres lower() under collate "C": only ASCII letters change."""
    return re.sub("[A-Z]", lambda match: match.group(0).lower(), text)


class OneOf:
    """An expected value that may be any of a few candidates (a name that depends on load order)."""

    def __init__(self, *options):
        self.options = tuple(options)

    def __repr__(self):
        return " or ".join(repr(option) for option in self.options)

    def __eq__(self, other):
        return isinstance(other, OneOf) and other.options == self.options

    def __hash__(self):
        return hash(self.options)


def shown(value):
    if isinstance(value, (Decimal, datetime, OneOf)):
        return str(value)
    return value


class Tally(Comparison):
    """recompute.Comparison with one-of expectations, unexpected rows and notes."""

    def __init__(self):
        super().__init__()
        self.notes: list[str] = []

    def check(self, scope: str, field: str, expected, actual) -> None:
        self.compared += 1
        ok = actual in expected.options if isinstance(expected, OneOf) else equal(expected, actual)
        if not ok:
            self.mismatches.append({"scope": scope, "field": field, "expected": shown(expected),
                                    "actual": shown(actual)})

    def extra(self, scope: str, what: str) -> None:
        self.compared += 1
        self.mismatches.append({"scope": scope, "field": what, "expected": "absent", "actual": "present"})


# Names (ReplayNaming.java and HeroSyncService.java) ------------------------------------------------------------------

def clean(text) -> str:
    return re.sub(r"[ \t\n\x0b\f\r]+", " ", (text or "").strip())


def truncate(text: str, limit: int) -> str:
    return text if len(text) <= limit else text[:limit].strip()


def team_name_candidates(name, opendota_team_id: int) -> list[str]:
    cleaned = clean(name)
    if len(cleaned) < 2:
        cleaned = "Team " + (cleaned or str(opendota_team_id))
    suffix = f" ({opendota_team_id})"
    return [truncate(cleaned, 80), truncate(cleaned, 80 - len(suffix)) + suffix]


def nickname_candidates(handle, account_id: int) -> list[str]:
    cleaned = clean(handle)
    candidates = [cleaned] if 2 <= len(cleaned) <= 40 else []
    suffix = f"-{account_id}"
    return candidates + [(truncate(cleaned, 40 - len(suffix)) if cleaned else "player") + suffix]


def slugify(text) -> str:
    """ReplayNaming.slugify: NFD, marks removed, lower case, runs of anything else as one dash, at most 80."""
    decomposed = unicodedata.normalize("NFD", text or "")
    unmarked = "".join(char for char in decomposed if not unicodedata.category(char).startswith("M")).lower()
    slug = re.sub("[^a-z0-9]+", "-", unmarked).strip("-")
    return slug if len(slug) <= 80 else slug[:80].rstrip("-")


def slug_candidates(name: str, fallback: str) -> list[str]:
    """ReplayNaming.slugCandidates: the slug of the name, then with the fallback key appended (at most 80)."""
    slug = slugify(name)
    if not slug:
        return [fallback]
    limit = 80 - len(fallback) - 1
    return [slug, (slug if len(slug) <= limit else slug[:limit].rstrip("-")) + "-" + fallback]


def team_slugs(names: dict) -> dict:
    """The slug of every replayed team (ReplayLoader: the first slug candidate of its stored name that no other team
    holds, fallback team-<OpenDota team id>). names: OpenDota team id -> name or OneOf. When a name is one of two
    candidates, or two teams' first slugs collide, the slug depends on load order and every candidate is accepted."""
    candidates = {}
    for team_id, name in names.items():
        slugs = []
        for option in (name.options if isinstance(name, OneOf) else (name,)):
            slugs += [slug for slug in slug_candidates(option, f"team-{team_id}") if slug not in slugs]
        candidates[team_id] = slugs
    first = Counter(slugs[0] for slugs in candidates.values())
    return {team_id: OneOf(*slugs) if isinstance(names[team_id], OneOf) or first[slugs[0]] > 1 else slugs[0]
            for team_id, slugs in candidates.items()}


def manifest_text(value):
    """ReplayManifest.text(): a non-blank string, trimmed; otherwise null."""
    return value.strip() if isinstance(value, str) and value.strip() else None


def hero_catalog(heroes: list[dict]) -> dict[int, dict]:
    """The heroes table as HeroSyncService writes it from heroes.json, by dota hero id."""
    catalog = {}
    for hero in heroes:
        normalized = hero["name"].strip().lower()
        if normalized.startswith(HERO_NAME_PREFIX):
            asset = normalized[len(HERO_NAME_PREFIX):]
        else:
            asset = re.sub("[^a-z0-9_]+", "_", normalized).strip("_")
        catalog[hero["id"]] = {
            "dotaHeroId": hero["id"],
            "name": hero["localized_name"].strip(),
            "slug": re.sub("[^a-z0-9]+", "-", asset).strip("-"),
            "iconUrl": f"{HERO_ASSET_BASE_URL}/icons/{asset}.png",
            "imageUrl": f"{HERO_ASSET_BASE_URL}/{asset}.png",
        }
    return catalog


# Season -------------------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Row:
    slot: int
    radiant: bool
    team: int | None  # OpenDota team id of the row's side
    account: int | None
    hero: int | None  # dota hero id
    won: bool
    position: int | None  # only at high or medium confidence
    values: dict


@dataclass
class Game:
    match_id: int
    league_id: int
    series_key: str
    started_at: datetime
    patch: int | None
    duration: int | None
    radiant_team: int | None
    dire_team: int | None
    radiant_win: bool
    rows: list
    draft: list  # (order, is_pick, "RADIANT" or "DIRE", dota hero id), validated as recompute_advanced does

    @property
    def complete(self) -> bool:
        return len(self.rows) == 10

    def side_of(self, team: int) -> str | None:
        """The side of the team's own rows in this game."""
        for row in self.rows:
            if row.team == team:
                return "RADIANT" if row.radiant else "DIRE"
        return None


@dataclass
class Season:
    games: list
    series_winner: dict  # (league id, series key) -> OpenDota team id or None
    heroes: dict  # dota hero id -> catalog fields
    teams: dict  # OpenDota team id -> {"name", "tag", "logoUrl", "slug"}
    players: dict  # account id -> expected public name
    tournaments: dict  # league id -> {"id", "slug", "title", "startsAt", "status"}
    patch_names: dict  # patch id -> name
    skipped: list  # (match id, reason)

    def with_games(self, games: list[Game]) -> Season:
        """Limit the games while retaining the season catalogs and series results."""
        return Season(
            games=games, series_winner=self.series_winner, heroes=self.heroes, teams=self.teams,
            players=self.players, tournaments=self.tournaments, patch_names=self.patch_names, skipped=self.skipped,
        )


def parse_time(value) -> datetime | None:
    if isinstance(value, datetime):
        return value
    if not isinstance(value, str):
        return None
    try:
        parsed = datetime.fromisoformat(value.replace("Z", "+00:00"))
    except ValueError:
        return None
    return parsed if parsed.tzinfo else parsed.replace(tzinfo=timezone.utc)


def decided_winner(series: dict) -> int | None:
    winner = series.get("winner_team_id")
    if winner is None:
        return None
    score = series.get("score") or {}
    return winner if int(score.get(str(winner), score.get(winner, 0))) >= (series["best_of"] + 1) // 2 else None


def game_sides(payload: dict, series_teams: list[int]) -> tuple[int, int] | None:
    radiant, dire = payload.get("radiant_team_id"), payload.get("dire_team_id")
    first, second = series_teams
    other = {first: second, second: first}
    if radiant in other and dire in other and radiant != dire:
        return radiant, dire
    if radiant in other and dire is None:
        return radiant, other[radiant]
    if dire in other and radiant is None:
        return other[dire], dire
    return None


def game_row(player: dict, sides, advanced: dict, radiant_win: bool) -> Row:
    slot = player["player_slot"]
    radiant = slot < 128
    inferred = advanced["players"].get(slot) or {}
    position = inferred.get("position") if inferred.get("position_confidence") in COUNTED_CONFIDENCE else None
    values = {column: max(0, player[column]) if is_int(player.get(column)) else 0 for column in CLAMPED_STATS}
    values.update({column: player[column] if is_int(player.get(column)) else None for column in NULLABLE_STATS})
    hero = player.get("hero_id")
    account = player.get("account_id")
    return Row(slot=slot, radiant=radiant, team=sides[0] if radiant else sides[1],
               account=account if is_int(account) else None,
               hero=hero if is_int(hero) and hero > 0 else None,
               won=radiant == radiant_win, position=position, values=values)


def build_game(payload: dict, league_id: int, series: dict) -> Game | str:
    """One game of the dataset, or the reason it is not in it."""
    radiant_win = payload.get("radiant_win")
    if not isinstance(radiant_win, bool):
        return "no known winner"
    sides = game_sides(payload, series["team_ids"])
    if sides is None:
        return "sides not decidable from the payload's team ids"
    advanced = ra.expected_game(payload)
    rows = [game_row(player, sides, advanced, radiant_win) for player in payload.get("players") or []
            if is_int(player.get("player_slot"))]
    if not rows:
        return "no player rows"
    start = payload.get("start_time")
    started_at = (datetime.fromtimestamp(start, timezone.utc) if is_int(start)
                  else parse_time(series["games"][0].get("start_time")))
    duration = payload.get("duration")
    return Game(match_id=payload.get("match_id"), league_id=league_id, series_key=series["key"],
                started_at=started_at, patch=ra.whole(payload.get("patch"), 0, 10000),
                duration=duration if is_int(duration) and duration > 0 else None,
                radiant_team=sides[0], dire_team=sides[1], radiant_win=radiant_win, rows=rows,
                draft=advanced["draft"])


def team_info(manifest: dict) -> dict[int, dict]:
    """Name, tag, logo and slug of every team as the replay writes them: the latest event's values win."""
    latest: dict[int, dict] = {}
    for event in sorted(manifest["events"], key=lambda e: (e.get("starts_at") is not None, e.get("starts_at") or "")):
        for team in event["teams"]:
            latest[team["opendota_team_id"]] = team
    first_names = Counter(team_name_candidates(team.get("name"), team_id)[0] for team_id, team in latest.items())
    info = {}
    for team_id, team in latest.items():
        candidates = team_name_candidates(team.get("name"), team_id)
        info[team_id] = {
            "name": OneOf(*candidates) if first_names[candidates[0]] > 1 else candidates[0],
            "tag": manifest_text(team.get("tag")),
            "logoUrl": manifest_text(team.get("logo_url")),
        }
    for team_id, slug in team_slugs({team_id: entry["name"] for team_id, entry in info.items()}).items():
        info[team_id]["slug"] = slug
    return info


def player_names(manifest: dict) -> dict[int, object]:
    """The public name of every replayed profile: the display name (the handle) trimmed, else the nickname."""
    handles = {int(account): handle for account, handle in (manifest.get("players") or {}).items()}
    names = {}
    for event in manifest["events"]:
        for rows in (event.get("rosters") or {}).values():
            for row in rows:
                account = int(row["account_id"])
                handle = handles.get(account, f"player-{account}")
                names[account] = handle.strip() or OneOf(*nickname_candidates(handle, account))
    return names


def load_series_games(series, league, cache, index, games, skipped):
    for listed in series["games"]:
        built = build_game(cache.read(listed["match_id"], index), league, series)
        if isinstance(built, str):
            skipped.append((listed["match_id"], built))
        else:
            games.append(built)


def load_season(manifest: dict, cache: RawCache, index: dict, heroes: list[dict], patches: list | None) -> Season:
    teams = team_info(manifest)
    games, series_winner, tournaments, skipped = [], {}, {}, []
    for event in manifest["events"]:
        league = event["league_id"]
        starts = [parse_time(game.get("start_time")) for series in event["series"] for game in series["games"]]
        starts = [start for start in starts if start is not None]
        slug = slugify(event["name"])
        tournaments[league] = {
            "id": replay_id(f"tournament:{league}"),
            "slug": slug or f"league-{league}",
            "title": event["name"],
            "startsAt": min(starts) if starts else parse_time(event.get("starts_at")),
            "status": "finished",
        }
        for series in event["series"]:
            if len(series["team_ids"]) != 2 or not all(team in teams for team in series["team_ids"]):
                skipped.extend((game["match_id"], "series without two known teams") for game in series["games"])
                continue
            series_winner[(league, series["key"])] = decided_winner(series)
            load_series_games(series, league, cache, index, games, skipped)
    patch_names = {entry["id"]: entry.get("name") for entry in patches or [] if is_int(entry.get("id"))}
    return Season(games=games, series_winner=series_winner, heroes=hero_catalog(heroes), teams=teams,
                  players=player_names(manifest), tournaments=tournaments, patch_names=patch_names, skipped=skipped)


# Expected tables ----------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Filters:
    league: int | None = None
    patch: int | None = None
    team: int | None = None  # OpenDota team id
    position: int | None = None
    min_games: int | None = None  # None: the table's default

    def params(self) -> dict:
        params = {}
        if self.league is not None:
            params["tournamentId"] = replay_id(f"tournament:{self.league}")
        if self.patch is not None:
            params["patchId"] = self.patch
        if self.team is not None:
            params["teamId"] = replay_id(f"team:{self.team}")
        if self.position is not None:
            params["position"] = self.position
        if self.min_games is not None:
            params["minGames"] = self.min_games
        return params

    def keeps(self, row: Row) -> bool:
        return (self.team is None or row.team == self.team) and (self.position is None or row.position == self.position)


def in_scope(season: Season, filters: Filters) -> list[Game]:
    """Games in scope: tournament, patch and team (the team's games); position and minGames never change it."""
    return [game for game in season.games
            if (filters.league is None or game.league_id == filters.league)
            and (filters.patch is None or game.patch == filters.patch)
            and (filters.team is None or any(row.team == filters.team for row in game.rows))]


def scope_counts(games: list[Game]) -> dict:
    return {"games": len(games), "gamesWithDraft": sum(1 for game in games if game.draft)}


def outcome(rows) -> dict:
    wins = sum(1 for row in rows if row.won)
    return {"games": len(rows), "wins": wins, "losses": len(rows) - wins, "winRate": rate(wins, len(rows))}


def row_averages(rows) -> dict:
    values = {field: mean(row.values[column] for row in rows) for field, column in ROW_AVERAGES}
    values["kda"] = kda(rows)
    return values


def at_least(rows: dict, filters: Filters, table: str) -> dict:
    minimum = TABLES[table][2] if filters.min_games is None else filters.min_games
    return {key: row for key, row in rows.items() if row["games"] >= minimum}


def draft_counts(drafted, season, filters):
    bans, contested = Counter(), Counter()
    for game in drafted:
        side = game.side_of(filters.team) if filters.team is not None else None
        heroes = set()
        for _, is_pick, draft_side, hero in game.draft:
            if hero in season.heroes and (side is None or draft_side == side):
                if not is_pick:
                    bans[hero] += 1
                heroes.add(hero)
        contested.update(heroes)
    return bans, contested


def expected_heroes(season: Season, filters: Filters) -> tuple[dict, dict]:
    games = in_scope(season, filters)
    rows = defaultdict(list)
    for game in games:
        for row in game.rows:
            if filters.keeps(row) and row.hero in season.heroes:
                rows[row.hero].append(row)
    drafted = [game for game in games if game.draft]
    bans, contested = draft_counts(drafted, season, filters)

    listed = set(rows) if filters.position is not None else set(rows) | set(bans)
    result = {}
    for hero in listed:
        hero_rows = rows.get(hero, [])
        radiant = [row for row in hero_rows if row.radiant]
        dire = [row for row in hero_rows if not row.radiant]
        expected = {**season.heroes[hero], **outcome(hero_rows),
                    "radiantGames": len(radiant), "radiantWinRate": outcome(radiant)["winRate"],
                    "direGames": len(dire), "direWinRate": outcome(dire)["winRate"],
                    "pickRate": rate(len(hero_rows), len(games)),
                    "bans": None, "banRate": None, "contestRate": None, **row_averages(hero_rows)}
        if filters.position is None:
            expected.update(bans=bans[hero], banRate=rate(bans[hero], len(drafted)),
                            contestRate=rate(contested[hero], len(drafted)))
        result[hero] = expected
    return at_least(result, filters, "heroes"), scope_counts(games)


def player_team(entries: list[tuple[Game, Row]]) -> int | None:
    """Most rows; ties: the latest game, then the lower team id (the replayed team's uuid)."""
    counts = Counter(row.team for _, row in entries if row.team is not None)
    if not counts:
        return None
    latest = {team: max(game.started_at for game, row in entries if row.team == team) for team in counts}
    best = max(counts.values())
    tied = [team for team in counts if counts[team] == best]
    newest = max(latest[team] for team in tied)
    return min((team for team in tied if latest[team] == newest), key=lambda team: replay_id(f"team:{team}"))


def most_played_position(rows) -> int | None:
    counts = Counter(row.position for row in rows if row.position is not None)
    return min(counts, key=lambda position: (-counts[position], position)) if counts else None


def expected_players(season: Season, filters: Filters) -> tuple[dict, dict]:
    games = in_scope(season, filters)
    entries = defaultdict(list)
    for game in games:
        for row in game.rows:
            if filters.keeps(row) and row.account in season.players:
                entries[row.account].append((game, row))
    result = {}
    for account, played in entries.items():
        rows = [row for _, row in played]
        team = player_team(played)
        info = season.teams.get(team, {}) if team is not None else {}
        profile_id = replay_id(f"profile:{account}")
        result[profile_id] = {
            "profileId": profile_id, "name": season.players[account],
            "teamId": replay_id(f"team:{team}") if team is not None else None,
            "teamName": info.get("name"), "teamSlug": info.get("slug"), "teamLogoUrl": info.get("logoUrl"),
            **outcome(rows), "mostPlayedPosition": most_played_position(rows), **row_averages(rows),
        }
    return at_least(result, filters, "players"), scope_counts(games)


def team_game_sum(rows, column: str):
    present = [row.values[column] for row in rows if row.values[column] is not None]
    return sum(present) if present else None


def expected_teams(season: Season, filters: Filters) -> tuple[dict, dict]:
    games = in_scope(season, filters)
    played = defaultdict(list)  # team -> [(game, won, the team's rows)]
    for game in games:
        if not game.complete:
            continue
        for team, radiant in ((game.radiant_team, True), (game.dire_team, False)):
            rows = [row for row in game.rows if row.team == team]
            if team is None or not rows or (filters.team is not None and team != filters.team):
                continue
            played[team].append((game, game.radiant_win == radiant, rows))
    result = {}
    for team, entries in played.items():
        wins = sum(1 for _, won, _ in entries if won)
        series = {(game.league_id, game.series_key) for game, _, _ in entries}
        winners = [season.series_winner.get(key) for key in series]
        team_id = replay_id(f"team:{team}")
        result[team_id] = {
            "teamId": team_id, **season.teams[team],
            "games": len(entries), "wins": wins, "losses": len(entries) - wins, "winRate": rate(wins, len(entries)),
            "series": len(series), "seriesWins": sum(1 for winner in winners if winner == team),
            "seriesLosses": sum(1 for winner in winners if winner is not None and winner != team),
            **{field: mean(team_game_sum(rows, column) for _, _, rows in entries) for field, column in TEAM_SUMS},
            "avgDurationSeconds": mean(game.duration for game, _, _ in entries),
            "avgDurationWinsSeconds": mean(game.duration for game, won, _ in entries if won),
            "avgDurationLossesSeconds": mean(game.duration for game, won, _ in entries if not won),
        }
    return at_least(result, filters, "teams"), scope_counts(games)


EXPECTED = {"heroes": expected_heroes, "players": expected_players, "teams": expected_teams}


def expected_filters(season: Season) -> dict:
    leagues = {game.league_id for game in season.games}
    earliest = datetime.min.replace(tzinfo=timezone.utc)
    tournaments = sorted((season.tournaments[league] for league in leagues),
                         key=lambda t: t["startsAt"] or earliest, reverse=True)
    patches = sorted({game.patch for game in season.games if game.patch is not None}, reverse=True)
    teams = {row.team for game in season.games for row in game.rows if row.team is not None}
    heroes = {row.hero for game in season.games for row in game.rows if row.hero in season.heroes}
    return {
        "tournaments": tournaments,
        "patches": [{"id": patch, "name": season.patch_names.get(patch)} for patch in patches],
        "teams": {replay_id(f"team:{team}"): {"id": replay_id(f"team:{team}"), **season.teams[team]} for team in teams},
        "heroes": {hero: season.heroes[hero] for hero in heroes},  # heroes with at least one counted row
    }


# Checks -------------------------------------------------------------------------------------------------------------

def order_key(item: dict, id_field: str, numeric: str | None):
    name = item.get("name") if isinstance(item.get("name"), str) else ""
    games = item.get(numeric) if numeric else None
    score = 0
    if numeric:
        score = -Decimal(games) if games is not None else Decimal("Infinity")
    return score, ascii_lower(name), name, str(item.get(id_field) or "")


def check_order(tally: Tally, scope: str, items: list[dict], id_field: str, numeric: str | None) -> None:
    """numeric descending (nulls last), then lower(name), name and id ascending; see rule 1 in the docstring."""
    problem = None
    for first, second in zip(items, items[1:]):
        if order_key(first, id_field, numeric) <= order_key(second, id_field, numeric):
            continue
        same_rank = numeric is None or equal(first.get(numeric), second.get(numeric))
        names = f"{first.get('name')!r} before {second.get('name')!r}"
        if same_rank and not (str(first.get("name")).isascii() and str(second.get("name")).isascii()):
            tally.notes.append(f"{scope}: non-ASCII names in a tie, {names} (Postgres case folding)")
            continue
        problem = problem or names + (f" ({first.get(numeric)} and {second.get(numeric)} {numeric})" if numeric else "")
    tally.check(scope, "order", "sorted", problem or "sorted")


def check_pages(tally: Tally, scope: str, pages: list[dict], total: int, size: int) -> None:
    """totalPages = ceil(totalElements / size); an empty result may report 0 or 1 pages (the contract is silent)."""
    total_pages = math.ceil(total / size)
    tally.check(scope, "pages fetched", max(total_pages, 1), len(pages))
    for number, data in enumerate(pages):
        page = data.get("page") or {}
        expected = {"page": number, "size": size, "totalElements": total,
                    "totalPages": total_pages if total else OneOf(0, 1),
                    "hasNext": number < total_pages - 1, "hasPrevious": number > 0}
        for field, value in expected.items():
            tally.check(scope, f"page {number} {field}", value, page.get(field))
        tally.check(scope, f"page {number} items", min(size, max(total - number * size, 0)),
                    len(data.get("items") or []))


def fetch_all(api: Api, table: str, params: dict) -> list[dict]:
    pages = []
    while len(pages) < MAX_PAGES:
        data = api.get(f"/api/public/stats/{table}", {**params, "page": len(pages), "size": PAGE_SIZE})
        pages.append(data)
        if not (data.get("page") or {}).get("hasNext"):
            break
    return pages


def check_row_fields(tally, row_scope, fields, key, expected, actual, hero_ids):
    for field in fields:
        if field == "heroId":  # a random uuid in the catalog: present, and the same in every response
            hero_id = actual.get("heroId")
            first_seen = hero_ids.setdefault(key, hero_id)
            tally.check(row_scope, "heroId", first_seen if first_seen else "a uuid", hero_id)
        else:
            tally.check(row_scope, field, expected[field], actual.get(field))


def index_rows(tally, scope, items, key_field):
    actual_rows = {}
    for item in items:
        key = item.get(key_field)
        if key in actual_rows:
            tally.extra(scope, f"row {item.get('name')!r} a second time")
        actual_rows[key] = item
    return actual_rows


def compare_table(api: Api, tally: Tally, season: Season, table: str, label: str, filters: Filters,
                  hero_ids: dict, check_second_page: bool = False) -> None:
    fields, id_field, _ = TABLES[table]
    expected_rows, expected_scope = EXPECTED[table](season, filters)
    scope = f"{table} | {label}"
    pages = fetch_all(api, table, filters.params())
    items = [item for data in pages for item in data.get("items") or []]

    check_pages(tally, scope, pages, len(expected_rows), PAGE_SIZE)
    for number, data in enumerate(pages):
        for field in ("games", "gamesWithDraft"):
            tally.check(scope, f"page {number} scope.{field}", expected_scope[field], (data.get("scope") or {}).get(field))
    tally.check(scope, "sort", "games", pages[0].get("sort"))
    tally.check(scope, "direction", "desc", pages[0].get("direction"))
    if items:  # exactly the contract's fields: nothing of section 8 leaks, nothing is left out
        tally.check(scope, "row fields", sorted(fields), sorted({key for item in items for key in item}))
    check_order(tally, scope, items, id_field, "games")

    key_field = "dotaHeroId" if table == "heroes" else id_field
    actual_rows = index_rows(tally, scope, items, key_field)
    for key, expected in sorted(expected_rows.items(), key=lambda entry: str(entry[0])):
        row_scope = f"{scope} | {shown(expected['name'])}"
        actual = actual_rows.pop(key, None)
        if actual is None:
            tally.missing(row_scope, "row")
            continue
        check_row_fields(tally, row_scope, fields, key, expected, actual, hero_ids)
    for item in actual_rows.values():
        tally.extra(scope, f"row {item.get('name')!r} ({item.get(id_field)}) is not in the payloads")

    if check_second_page:
        size = 20
        data = api.get(f"/api/public/stats/{table}", {**filters.params(), "page": 1, "size": size})
        want = [item.get(id_field) for item in items[size:2 * size]]
        tally.check(scope + " | page=1 size=20", "rows", want, [item.get(id_field) for item in data.get("items") or []])
        tally.check(scope + " | page=1 size=20", "totalElements", len(expected_rows),
                    (data.get("page") or {}).get("totalElements"))


def check_tournament_filters(tally, scope, data, expected):
    actual_tournaments = data.get("tournaments") or []
    starts = [parse_time(t.get("startsAt")) for t in actual_tournaments]
    tally.check(scope, "tournaments newest first", "sorted",
                "sorted" if None not in starts and starts == sorted(starts, reverse=True) else "not sorted")
    season_ids = [t["id"] for t in expected["tournaments"]]
    tally.check(scope, "season tournaments in order", season_ids,
                [t.get("id") for t in actual_tournaments if t.get("id") in set(season_ids)])
    by_id = {t.get("id"): t for t in actual_tournaments}
    for tournament in expected["tournaments"]:
        actual = by_id.pop(tournament["id"], None)
        if actual is None:
            tally.missing(f"{scope} | {tournament['title']}", "tournament")
            continue
        for field in ("slug", "title", "status"):
            tally.check(f"{scope} | {tournament['title']}", field, tournament[field], actual.get(field))
        tally.check(f"{scope} | {tournament['title']}", "startsAt", tournament["startsAt"],
                    parse_time(actual.get("startsAt")) or actual.get("startsAt"))
    return by_id


def check_patch_filters(tally, scope, data, expected):
    actual_patches = [{"id": p.get("id"), "name": p.get("name")} for p in data.get("patches") or []]
    patch_ids = [p["id"] for p in actual_patches]
    descending = all(is_int(a) and is_int(b) and a > b for a, b in zip(patch_ids, patch_ids[1:]))
    tally.check(scope, "patches by id descending", "sorted", "sorted" if descending else "not sorted")
    remaining_patches = {p["id"]: p for p in actual_patches}
    for patch in expected["patches"]:
        actual = remaining_patches.pop(patch["id"], None)
        if actual is None:
            tally.missing(f"{scope} | patch {patch['id']}", "patch")
        else:
            tally.check(f"{scope} | patch {patch['id']}", "name", patch["name"], actual["name"])
    return remaining_patches


def check_team_filters(tally, scope, data, expected):
    actual_teams = data.get("teams") or []
    check_order(tally, scope + " | teams", actual_teams, "id", None)
    if actual_teams:  # exactly the contract's fields (section 7)
        tally.check(scope + " | teams", "fields", sorted(FILTER_TEAM_FIELDS),
                    sorted({key for team in actual_teams for key in team}))
    remaining_teams = {team.get("id"): team for team in actual_teams}
    for team_id, team in expected["teams"].items():
        actual = remaining_teams.pop(team_id, None)
        if actual is None:
            tally.missing(f"{scope} | {shown(team['name'])}", "team")
            continue
        for field in ("name", "tag", "slug", "logoUrl"):
            tally.check(f"{scope} | {shown(team['name'])}", field, team[field], actual.get(field))
    return remaining_teams


def check_hero_filters(tally, scope, data, expected, hero_ids):
    actual_heroes = data.get("heroes") or []
    check_order(tally, scope + " | heroes", actual_heroes, "id", None)
    remaining_heroes = {hero.get("dotaHeroId"): hero for hero in actual_heroes}
    hero_ids = {} if hero_ids is None else hero_ids
    for dota_hero_id, hero in sorted(expected["heroes"].items()):
        actual = remaining_heroes.pop(dota_hero_id, None)
        hero_scope = f"{scope} | hero {hero['name']}"
        if actual is None:
            tally.missing(hero_scope, "hero")
            continue
        for field in ("name", "slug", "iconUrl"):
            tally.check(hero_scope, field, hero[field], actual.get(field))
        first_seen = hero_ids.setdefault(dota_hero_id, actual.get("id"))
        tally.check(hero_scope, "id", first_seen if first_seen else "a uuid", actual.get("id"))
    return remaining_heroes


def compare_filters(api: Api, tally: Tally, season: Season, exact: bool, hero_ids: dict | None = None) -> None:
    """The season's tournaments, patches, teams and heroes must be in /filters with the right fields, and every list in
    the contract's order. Other entries (games outside the season) are mismatches only when exact. A hero's id must be
    the heroId seen in the heroes table (hero_ids, by dota hero id), or the first one seen."""
    expected = expected_filters(season)
    data = api.get("/api/public/stats/filters")
    scope = "filters"

    by_id = check_tournament_filters(tally, scope, data, expected)

    remaining_patches = check_patch_filters(tally, scope, data, expected)

    remaining_teams = check_team_filters(tally, scope, data, expected)

    remaining_heroes = check_hero_filters(tally, scope, data, expected, hero_ids)

    if exact:
        for kind, extras in (("tournament", by_id.values()), ("patch", remaining_patches.values()),
                             ("team", remaining_teams.values()), ("hero", remaining_heroes.values())):
            for item in extras:
                tally.extra(scope, f"{kind} {item.get('title') or item.get('name') or item.get('id')!r} "
                                   "is not in the season")


EVERY = ("heroes", "players", "teams")


def top_teams(games: list[Game], count: int = 2) -> list[int]:
    """The teams with the most complete games (ties: the lower OpenDota team id)."""
    complete = Counter(team for game in games if game.complete
                       for team in (game.radiant_team, game.dire_team) if team is not None)
    return sorted(complete, key=lambda team: (-complete[team], team))[:count]


def tournament_plan(season: Season) -> list[tuple[str, tuple[str, ...], Filters, bool]]:
    """(label, tables, filters, also check page=1 size=20) inside each tournament: exact on any database."""
    scopes = []
    patches = sorted({game.patch for game in season.games if game.patch is not None})
    leagues = sorted({game.league_id for game in season.games}, key=lambda league: season.tournaments[league]["title"])
    for league in leagues:
        title = season.tournaments[league]["title"]
        scopes.append((title, EVERY, Filters(league=league), True))
        for patch in patches:  # a patch the tournament did not play gives an empty result
            scopes.append((f"{title} | patchId={patch}", EVERY, Filters(league=league, patch=patch), False))
        for position in (1, 5):
            scopes.append((f"{title} | position={position}", ("heroes", "players"),
                           Filters(league=league, position=position), False))
        for team in top_teams([game for game in season.games if game.league_id == league]):
            scopes.append((f"{title} | team {shown(season.teams[team]['name'])}", EVERY,
                           Filters(league=league, team=team), False))
        scopes.append((f"{title} | minGames=1", ("heroes",), Filters(league=league, min_games=1), False))
        scopes.append((f"{title} | minGames=10", EVERY, Filters(league=league, min_games=10), False))
    return scopes


def season_plan(season: Season) -> list[tuple[str, tuple[str, ...], Filters, bool]]:
    """Scopes without tournamentId: exact only when the public dataset is the season alone."""
    scopes = [("season", EVERY, Filters(), True)]
    for patch in sorted({game.patch for game in season.games if game.patch is not None}):
        scopes.append((f"season | patchId={patch}", EVERY, Filters(patch=patch), False))
    for position in range(1, 6):
        scopes.append((f"season | position={position}", ("heroes", "players"), Filters(position=position), False))
    for team in top_teams(season.games):
        scopes.append((f"season | team {shown(season.teams[team]['name'])}", EVERY, Filters(team=team), False))
    scopes.append(("season | minGames=1", ("heroes",), Filters(min_games=1), False))
    scopes.append(("season | minGames=20", EVERY, Filters(min_games=20), False))
    return scopes


def api_is_local(base: str) -> bool:
    host = urllib.parse.urlsplit(base).hostname or ""
    if host in LOCAL_API_HOSTS:
        return True
    try:
        return ipaddress.ip_address(host).is_loopback
    except ValueError:
        return False


def check_season_tables(args, api, season, tallies, hero_ids):
    unscoped = args.unscoped
    if not unscoped:
        api_games = (api.get("/api/public/stats/teams", {"size": 1}).get("scope") or {}).get("games")
        unscoped = api_games == len(season.games)
        if not unscoped:
            print(f"unscoped checks skipped: API scope {api_games} games, season {len(season.games)}; "
                  "the database holds games outside the season")
    plan = tournament_plan(season) + (season_plan(season) if unscoped else [])
    for label, tables, filters, second_page in plan:
        for table in tables:
            compare_table(api, tallies[table], season, table, label, filters, hero_ids, second_page)
    compare_filters(api, tallies["filters"], season, exact=unscoped, hero_ids=hero_ids)


def report_comparisons(args, api, season, manifest, tallies) -> int:
    mismatches = [{"table": table, **mismatch} for table, tally in tallies.items() for mismatch in tally.mismatches]
    notes = [note for tally in tallies.values() for note in tally.notes]
    for note in notes:
        print(f"note: {note}")
    for mismatch in mismatches[:args.show]:
        print(f"MISMATCH {mismatch['scope']}: {mismatch['field']}: expected {mismatch['expected']}, "
              f"got {mismatch['actual']}")
    if len(mismatches) > args.show:
        print(f"... {len(mismatches) - args.show} more (use --json for all)")
    for table, tally in tallies.items():
        print(f"{table}: {tally.compared - len(tally.mismatches)}/{tally.compared} values match; "
              f"{len(tally.mismatches)} mismatch(es)")
    compared = sum(tally.compared for tally in tallies.values())
    print(f"total: {compared - len(mismatches)}/{compared} values match; {len(mismatches)} mismatch(es); "
          f"{api.requests} API request(s)")

    if args.json:
        args.json.parent.mkdir(parents=True, exist_ok=True)
        with args.json.open("w", encoding="utf-8", newline="\n") as handle:
            json.dump({"season_id": manifest["season_id"], "dataset": manifest["dataset"], "api": args.api,
                       "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                       "tables": {table: {"values_compared": tally.compared,
                                          "values_matched": tally.compared - len(tally.mismatches)}
                                  for table, tally in tallies.items()},
                       "games_left_out": [{"match_id": m, "reason": r} for m, r in season.skipped],
                       "notes": notes, "mismatches": mismatches}, handle, indent=2, ensure_ascii=False)
            handle.write("\n")
    return 1 if mismatches else 0


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(errors="backslashreplace")  # player and team names on a non-UTF-8 console
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--api", default="http://127.0.0.1:8080", help="backend base URL")
    parser.add_argument("--allow-remote-api", action="store_true",
                        help="call an API that is not on this machine (it is checked against the local cache)")
    parser.add_argument("--unscoped", action="store_true",
                        help="also run the scopes without tournamentId and require /filters to list only the season, "
                             "for a database that holds only the season (otherwise they run only when the API's "
                             "unfiltered scope has exactly the season's games)")
    parser.add_argument("--cache", default=str(RawCache().root))
    parser.add_argument("--json", type=Path, help="also write the full report with every mismatch to this file")
    parser.add_argument("--show", type=int, default=30, help="mismatches to print (default 30)")
    args = parser.parse_args()

    if urllib.parse.urlsplit(args.api).scheme not in ("http", "https"):
        print(f"--api must be an http or https URL, not {args.api!r}", file=sys.stderr)
        return 2
    if not api_is_local(args.api) and not args.allow_remote_api:
        print(f"Refusing the API at {args.api}: it is not on this machine (127.0.0.1, ::1 or localhost); "
              "pass --allow-remote-api on purpose.", file=sys.stderr)
        return 2

    manifest_path = HERE / "manifests" / f"{args.season}.json"
    if not manifest_path.exists():
        print(f"{manifest_path} does not exist; run manifest.py build first", file=sys.stderr)
        return 2
    with manifest_path.open(encoding="utf-8") as handle:
        manifest = json.load(handle)
    cache = RawCache(Path(args.cache))
    index = cache.index()
    match_ids = [game["match_id"] for event in manifest["events"] for series in event["series"]
                 for game in series["games"]]
    missing = [match_id for match_id in match_ids if not cache.has(match_id, index)]
    heroes_file = cache.root / "heroes.json"
    if missing or not heroes_file.exists():
        print(f"{len(missing)} game(s) or heroes.json are not in the cache; run fetch.py first", file=sys.stderr)
        return 2
    try:
        patches = cache.read_constant("patch") if cache.has_constant("patch") else None
        season = load_season(manifest, cache, index, json.loads(heroes_file.read_bytes()), patches)
    except ValueError as error:  # a checksum that does not match the index
        print(error, file=sys.stderr)
        return 2

    drafted = sum(1 for game in season.games if game.draft)
    per_patch = Counter(game.patch for game in season.games)
    print(f"Expected: {len(season.games)} games ({drafted} with draft), "
          f"{len({game.league_id for game in season.games})} tournaments, patches "
          + ", ".join(f"{patch} ({count} games)" for patch, count in sorted(per_patch.items(), key=str)))
    for match_id, reason in season.skipped:
        print(f"  game {match_id} is left out: {reason}")

    api = Api(args.api, None)
    tallies = {table: Tally() for table in ("heroes", "players", "teams", "filters")}
    hero_ids: dict = {}
    try:
        check_season_tables(args, api, season, tallies, hero_ids)
    except ApiError as error:
        print(error, file=sys.stderr)
        return 2

    return report_comparisons(args, api, season, manifest, tallies)


if __name__ == "__main__":
    sys.exit(main())

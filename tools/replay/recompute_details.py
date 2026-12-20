"""Independent recompute of the public hero, player and team pages (public analytics plan, phase 4), compared with
the API.

    python -I tools/replay/recompute_details.py --season 2026 [--api http://127.0.0.1:8080] [--league 19719]
                                                [--json report.json] [--show 30] [--unscoped] [--allow-remote-api]

From the manifest, the raw cache (payloads read through RawCache.read, which verifies checksums), heroes.json and the
cached patch constants only, never the database or the Java code, it computes every value of
docs/reference/public-analytics-api.md sections 15 to 19:

- GET /api/public/stats/heroes/{slug}: hero (HeroRef with primaryAttr, attackType and roles), scope, row (the heroes
  table item), positions and unassignedGames, players (the ten with the most games on the hero, each with the team of
  most of those rows) and teams (the ten with the most picks plus bans, bans by the team's side);
- GET /api/public/stats/players/{profileId}: player, scope, row (the players table item, teamSlug included), the team
  history with first and last game times, noTeamGames, heroes, positions and unassignedGames;
- GET /api/public/stats/teams/{slug}: team, scope (the team's games), row (the teams table item, slug included), and
  from the team's complete games: players with inLatestLineup, heroes, opponentPicks and opponentBans (ten each).

Every object must have exactly the contract's fields, so nothing else leaks. A list is checked as its keys in the
contract's order (one value, which also catches a list of ten that runs longer), its field set, and each entry
against the expected entry with the same key.

Scopes. Inside each tournament of the season (exact on any database), with tournamentId: every hero, player and team of
the tournament (every row of its three tables, and any entity with rows there that a table leaves out). For a sample,
the tournament's two heroes and two players with the most rows and its team with the most complete games, also with
each patch of the season (a patch the tournament did not play gives 200 with an empty page) and with a from/to window
over the middle half of its games; and one hero, player and team with an unknown tournament id (an empty page).
Without tournamentId (season-wide): every entity of the season, the exit check on the season's tables, and 404 for a
catalog hero without any public trace. A local database can hold public test tournaments besides the season, so the
season-wide checks run only when the API's unfiltered scope.games equals the season's game count, or with --unscoped
(a database that holds only the season); otherwise one line says they were skipped.

Exit check of phase 4, "from any table row a guest reaches the page and its games" (its own area): for every row of
the heroes, players and teams tables in each scope, the row's key (hero slug, profileId, team slug) is the expected one
and opens its page with 200, the page's row is exactly that table item, and GET /api/public/games with the row's
heroId, profileId or teamId and the same scope parameters answers 200 with as many games as the cache gives (games
with a counted row of the entity; for a team every game it played, complete or not, so the page's scope.games) and the
newest of them first.

Errors and headers: 404 RESOURCE_NOT_FOUND for an unknown hero slug, team slug and profile id; 400 for a malformed slug
(Bad_Slug, and 81 characters) on both slug endpoints, for a malformed profile id and for from after to;
Cache-Control public, max-age=60 on each of the three endpoints.

Dataset and values are those of recompute_stats.load_season (contract section 1 on a replayed season; its docstring
has the rules): counted rows after the scope's game filters, recompute_stats' rounding (Decimal, two decimals, half
away from zero), null for no value. The row of each page is recompute_stats' table item with the same parameters.

Rules where the contract leaves room, and how this script reads them:

1. Order of lists: the stated keys, then lower(name) (ASCII letters only, as Postgres under collate "C"), then the
   name by code point, then the id (profile, team or hero uuid). A name that depends on load order (two candidates) is
   ordered as the API spells it.
2. Hero page teams: picks are the team's rows on the hero in every game in scope (the hero page has no completeness
   rule); bans are ban rows of the hero by the team's side in games in scope in which the team has counted rows.
3. Team page: players, heroes, opponentPicks and opponentBans use the team's complete games in scope. The other side
   is the side without the team's rows, and all its rows count. opponentPicks' games are the other side's rows on the
   hero; wins and losses are the team's results in those games.
4. A row on a hero that heroes.json does not know is left out of the player's and the team's hero lists and of
   opponentPicks, and such a ban of opponentBans; it still counts in row, scope and positions.
5. inLatestLineup: the profiles with rows for the team in its latest complete game in scope (game time descending,
   nulls last, then the Dota match id as a number, descending).
6. primaryAttr and attackType: the hero sync (HeroSyncService) stores only name, localized name, slug, roles and
   images, so heroes.primary_attr and attack_type are null unless something else (the demo seed) filled them; null
   or the heroes.json value is accepted. roles is the heroes.json list, [] when it has none.
7. Ids and names: profile, team and tournament ids are the replay's deterministic ids; a hero's uuid is random and must
   be the same for the hero in every response (the one /filters lists, or the first one seen). Team names and slugs
   that depend on load order accept every candidate (recompute_stats.team_slugs).
8. A from/to window uses the game time coalesce(match_games.started_at, matches.started_at), from inclusive, to
   exclusive (contract section 2).

Requests. For the 2026 season (905 games, 8 tournaments, 1,561 table rows in the tournament scopes) a run makes about
3,300 requests inside the tournaments (3 tables and, per table row, the page and one games-list call; 15 sample pages
per tournament; the error checks) and about 660 more season-wide, so about 3,950 in all; the start line prints the
estimate. The public limit is 600 a minute per address: on a 429 the script waits for the next minute and tries again
(recompute.Api), so a full run takes six to seven minutes. --league checks one tournament (350 to 500 requests, well
under a minute).

Writes reports/recompute-details-<season>.json (or --json) with the counts per area and the mismatches. An API that is
not on this machine is refused unless --allow-remote-api is given.

Exit code: 0 when every value matches, 1 on any mismatch, 2 when the check cannot run (cache, manifest or API).
"""

from __future__ import annotations

import argparse
import json
import re
import sys
import urllib.parse
from collections import Counter, defaultdict
from dataclasses import dataclass, field
from datetime import datetime, timezone
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

import recompute_games as rg  # noqa: E402
import recompute_stats as rs  # noqa: E402
from cache import RawCache  # noqa: E402
from recompute import Api, ApiError, replay_id  # noqa: E402

HERE = Path(__file__).resolve().parent
PAGE_SIZE = 200
MAX_PAGES = 50
TOP = 10
MAX_REPORTED_MISMATCHES = 10000
KINDS = ("heroes", "players", "teams")
KEY_FIELD = {"heroes": "slug", "players": "profileId", "teams": "slug"}  # the table row's key of the page
GAMES_FILTER = {"heroes": "heroId", "players": "profileId", "teams": "teamId"}  # the table row's id for /games
HERO_POSITIONS = "hero positions"
PLAYER_POSITIONS = "player positions"
PLAYER_TEAMS = "player teams"
TEAM_OPPONENTS = "team opponents"
EXIT_CHECK = "exit check"
AREAS = ("hero", "hero row", HERO_POSITIONS, "hero players", "hero teams",
         "player", "player row", PLAYER_TEAMS, "player heroes", PLAYER_POSITIONS,
         "team", "team row", "team players", "team heroes", TEAM_OPPONENTS,
         EXIT_CHECK, "errors")
HEADER_AREA = {"heroes": "hero", "players": "player", "teams": "team"}
PAGE_AREAS = {
    "heroes": {"hero": "hero", "scope": "hero", "row": "hero row", "positions": HERO_POSITIONS,
               "unassignedGames": HERO_POSITIONS, "players": "hero players", "teams": "hero teams"},
    "players": {"player": "player", "scope": "player", "row": "player row", "teams": PLAYER_TEAMS,
                "noTeamGames": PLAYER_TEAMS, "heroes": "player heroes", "positions": PLAYER_POSITIONS,
                "unassignedGames": PLAYER_POSITIONS},
    "teams": {"team": "team", "scope": "team", "row": "team row", "players": "team players", "heroes": "team heroes",
              "opponentPicks": TEAM_OPPONENTS, "opponentBans": TEAM_OPPONENTS},
}
LIST_REF = {"players": ("player", "profileId"), "teams": ("team", "id"), "heroes": ("hero", "dotaHeroId"),
            "opponentPicks": ("hero", "dotaHeroId"), "opponentBans": ("hero", "dotaHeroId")}


# Scopes -----------------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Scope:
    """The game filters of the detail endpoints: tournamentId, patchId, from (inclusive) and to (exclusive)."""
    league: int | None = None
    patch: int | None = None
    start: datetime | None = None
    end: datetime | None = None

    def params(self) -> dict:
        params = {}
        if self.league is not None:
            params["tournamentId"] = replay_id(f"tournament:{self.league}")
        if self.patch is not None:
            params["patchId"] = self.patch
        if self.start is not None:
            params["from"] = rg.iso(self.start)
        if self.end is not None:
            params["to"] = rg.iso(self.end)
        return params

    def keeps(self, game) -> bool:
        started = game.started_at
        return ((self.league is None or game.league_id == self.league)
                and (self.patch is None or game.patch == self.patch)
                and (self.start is None or (started is not None and started >= self.start))
                and (self.end is None or (started is not None and started < self.end)))


@dataclass
class ScopeData:
    """The games in a scope, the three expected tables, and the counted rows per hero, profile and team."""
    games: list
    counts: dict  # scope.games and scope.gamesWithDraft
    tables: dict  # "heroes" | "players" | "teams" -> recompute_stats' expected rows
    by_hero: dict  # dota hero id (in the catalog) -> [(game, row)]
    by_account: dict  # account id (a replayed profile) -> [(game, row)]
    by_team: dict  # OpenDota team id -> [(game, row)]
    drafted: set  # catalog heroes with a draft row in scope


def scope_data(season: rs.Season, scope: Scope) -> ScopeData:
    view = season.with_games([game for game in season.games if scope.keeps(game)])
    heroes, counts = rs.expected_heroes(view, rs.Filters())
    tables = {"heroes": heroes, "players": rs.expected_players(view, rs.Filters())[0],
              "teams": rs.expected_teams(view, rs.Filters())[0]}
    by_hero, by_account, by_team = defaultdict(list), defaultdict(list), defaultdict(list)
    for game in view.games:
        for row in game.rows:
            if row.hero in season.heroes:
                by_hero[row.hero].append((game, row))
            if row.account in season.players:
                by_account[row.account].append((game, row))
            if row.team is not None:
                by_team[row.team].append((game, row))
    drafted = {hero for game in view.games for _, _, _, hero in game.draft if hero in season.heroes}
    return ScopeData(games=view.games, counts=counts, tables=tables, by_hero=dict(by_hero),
                     by_account=dict(by_account), by_team=dict(by_team), drafted=drafted)


def entities(kind: str, data: ScopeData) -> list:
    """Every hero, profile or team of the scope: its table rows and anything else with rows (or draft rows) there."""
    if kind == "heroes":
        return sorted(set(data.tables["heroes"]) | set(data.by_hero) | data.drafted)
    return sorted(data.by_account if kind == "players" else data.by_team)


def games_of(kind: str, entity, data: ScopeData) -> list:
    """The games GET /api/public/games lists for the entity: games with a counted row of it."""
    rows = {"heroes": data.by_hero, "players": data.by_account, "teams": data.by_team}[kind].get(entity, [])
    seen = {}
    for game, _ in rows:
        seen.setdefault(game.match_id, game)
    return rg.list_order(seen.values())


# Expected pages ---------------------------------------------------------------------------------------------------

@dataclass
class Entry:
    """One expected list entry: its key in the list, the stated sort keys (ascending tuple), name and id."""
    key: object
    rank: tuple
    name: object  # str or recompute_stats.OneOf
    id: object  # uuid string or recompute_games.HeroId
    value: dict


@dataclass
class Listing:
    """An expected list; ordered only when compared, so names that depend on load order sort as the API spells them."""
    entries: list
    limit: int | None = None


def ordered(listing: Listing, actual_names: dict, hero_ids: dict) -> list[Entry]:
    def name_of(entry):
        if isinstance(entry.name, rs.OneOf):
            got = actual_names.get(entry.key)
            return got if got in entry.name.options else entry.name.options[0]
        return entry.name or ""

    def id_of(entry):
        if isinstance(entry.id, rg.HeroId):
            return hero_ids.get(entry.id.dota_hero_id) or ""
        return entry.id or ""

    def sort_key(entry):
        name = name_of(entry)
        return entry.rank, rs.ascii_lower(name), name, id_of(entry)

    entries = sorted(listing.entries, key=sort_key)
    return entries[:listing.limit] if listing.limit is not None else entries


def descending(value) -> tuple:
    """A descending sort key with nulls last."""
    if value is None:
        return 1, 0
    return 0, -(value.timestamp() if isinstance(value, datetime) else value)


def brief(rows) -> dict:
    return {"kda": rs.kda(rows), "avgGpm": rs.mean(row.values["gold_per_min"] for row in rows),
            "avgXpm": rs.mean(row.values["xp_per_min"] for row in rows)}


def played_times(entries) -> dict:
    times = [game.started_at for game, _ in entries if game.started_at is not None]
    return {"firstPlayedAt": min(times) if times else None, "lastPlayedAt": max(times) if times else None}


def hero_extra(heroes: list[dict]) -> dict:
    """primaryAttr, attackType and roles per dota hero id (rule 6)."""
    extra = {}
    for hero in heroes:
        values = {}
        for name, key in (("primaryAttr", "primary_attr"), ("attackType", "attack_type")):
            value = hero.get(key)
            values[name] = rs.OneOf(value, None) if isinstance(value, str) and value else None
        values["roles"] = [role for role in hero.get("roles") or [] if isinstance(role, str)]
        extra[hero["id"]] = values
    return extra


@dataclass
class Details:
    season: rs.Season
    extra: dict  # dota hero id -> primaryAttr, attackType, roles
    hero_ids: dict = field(default_factory=dict)  # dota hero id -> the uuid the API gives the hero
    team_slugs: dict = field(default_factory=dict)  # OpenDota team id -> the API's slug, when two are possible

    def __post_init__(self):
        self.accounts = {replay_id(f"profile:{account}"): account for account in self.season.players}
        self.team_ids = {replay_id(f"team:{team}"): team for team in self.season.teams}

    def hero_ref(self, hero):
        return rg.Ref(id=rg.HeroId(hero), **self.season.heroes[hero])

    def player_ref(self, account):
        return rg.Ref(profileId=replay_id(f"profile:{account}"), name=self.season.players[account])

    def team_ref(self, team):
        if team is None:
            return None
        info = self.season.teams[team]
        return rg.Ref(id=replay_id(f"team:{team}"), name=info["name"], tag=info["tag"], slug=info["slug"],
                      logoUrl=info["logoUrl"])

    def name(self, kind: str, entity):
        if kind == "heroes":
            return self.season.heroes[entity]["name"]
        return self.season.players[entity] if kind == "players" else self.season.teams[entity]["name"]

    def expected_key(self, kind: str, entity):
        if kind == "heroes":
            return self.season.heroes[entity]["slug"]
        return replay_id(f"profile:{entity}") if kind == "players" else self.season.teams[entity]["slug"]

    def key(self, kind: str, entity) -> str:
        """The key to call the page with: the expected one, or for a slug with two candidates the one the API gave."""
        expected = self.expected_key(kind, entity)
        if isinstance(expected, rs.OneOf):
            return self.team_slugs.get(entity) or expected.options[0]
        return expected

    def entity_of(self, kind: str, item: dict):
        """The hero, account or team of a table item; None when it is not one of the season."""
        if kind == "heroes":
            hero = item.get("dotaHeroId")
            return hero if rs.is_int(hero) and hero in self.season.heroes else None
        if kind == "players":
            return self.accounts.get(item.get("profileId"))
        return self.team_ids.get(item.get("teamId"))


def table_row(kind: str, row: dict | None) -> dict | None:
    """recompute_stats' table item with exactly the table's fields; heroId is the hero's uuid (rule 7)."""
    if row is None:
        return None
    return {name: rg.HeroId(row["dotaHeroId"]) if name == "heroId" else row[name] for name in rs.TABLES[kind][0]}


def position_listing(rows, with_averages: bool) -> Listing:
    entries = []
    for position in range(1, 6):
        at = [row for row in rows if row.position == position]
        if at:
            value = {"position": position, **rs.outcome(at), **(brief(at) if with_averages else {})}
            entries.append(Entry(position, (position,), "", "", value))
    return Listing(entries)


def hero_page(d: Details, data: ScopeData, hero: int) -> dict:
    entries = data.by_hero.get(hero, [])
    rows = [row for _, row in entries]

    by_player = defaultdict(list)
    for game, row in entries:
        if row.account in d.season.players:
            by_player[row.account].append((game, row))
    players = []
    for account, played in by_player.items():
        own = [row for _, row in played]
        value = {"player": d.player_ref(account), "team": d.team_ref(rs.player_team(played)), **rs.outcome(own),
                 **brief(own)}
        profile_id = replay_id(f"profile:{account}")
        players.append(Entry(profile_id, (-len(own), *descending(value["winRate"])), d.season.players[account],
                             profile_id, value))

    picks, bans = defaultdict(list), Counter()
    for row in rows:
        if row.team is not None:
            picks[row.team].append(row)
    for game in data.games:
        for team in {row.team for row in game.rows if row.team is not None}:
            side = game.side_of(team)
            bans[team] += sum(1 for _, is_pick, draft_side, drafted in game.draft
                              if drafted == hero and not is_pick and draft_side == side)
    teams = []
    for team in set(picks) | {team for team, count in bans.items() if count}:
        own = picks.get(team, [])
        outcome = rs.outcome(own)
        value = {"team": d.team_ref(team), "picks": len(own), "wins": outcome["wins"], "losses": outcome["losses"],
                 "winRate": outcome["winRate"], "bans": bans[team]}
        team_id = replay_id(f"team:{team}")
        teams.append(Entry(team_id, (-(len(own) + bans[team]), -len(own)), d.season.teams[team]["name"], team_id,
                           value))

    return {
        "hero": {"id": rg.HeroId(hero), **d.season.heroes[hero], **d.extra.get(hero, {
            "primaryAttr": None, "attackType": None, "roles": []})},
        "scope": dict(data.counts),
        "row": table_row("heroes", data.tables["heroes"].get(row_key("heroes", hero))),
        "positions": position_listing(rows, with_averages=True),
        "unassignedGames": sum(1 for row in rows if row.position is None),
        "players": Listing(players, TOP),
        "teams": Listing(teams, TOP),
    }


def player_page(d: Details, data: ScopeData, account: int) -> dict:
    entries = data.by_account.get(account, [])
    rows = [row for _, row in entries]
    profile_id = replay_id(f"profile:{account}")

    by_team, by_hero = defaultdict(list), defaultdict(list)
    for game, row in entries:
        if row.team is not None:
            by_team[row.team].append((game, row))
        if row.hero in d.season.heroes:
            by_hero[row.hero].append(row)
    teams = []
    for team, played in by_team.items():
        value = {"team": d.team_ref(team), **rs.outcome([row for _, row in played]), **played_times(played)}
        team_id = replay_id(f"team:{team}")
        teams.append(Entry(team_id, descending(value["lastPlayedAt"]), d.season.teams[team]["name"], team_id, value))
    heroes = [Entry(hero, (-len(own),), d.season.heroes[hero]["name"], rg.HeroId(hero),
                    {"hero": d.hero_ref(hero), **rs.outcome(own), **brief(own)}) for hero, own in by_hero.items()]

    return {
        "player": dict(d.player_ref(account)),  # the header's fields count one by one
        "scope": dict(data.counts),
        "row": table_row("players", data.tables["players"].get(profile_id)),
        "teams": Listing(teams),
        "noTeamGames": sum(1 for row in rows if row.team is None),
        "heroes": Listing(heroes),
        "positions": position_listing(rows, with_averages=False),
        "unassignedGames": sum(1 for row in rows if row.position is None),
    }


def collect_team_rows(game, team, side, season, by_player, by_hero, opponent_picks):
    won = game.radiant_win == (side == "RADIANT")
    for row in game.rows:
        own = row.team == team
        if own and row.account in season.players:
            by_player[row.account].append((game, row))
        if own and row.hero in season.heroes:
            by_hero[row.hero].append(row)
        if ("RADIANT" if row.radiant else "DIRE") != side and row.hero in season.heroes:
            opponent_picks[row.hero].append(won)


def team_page(d: Details, data: ScopeData, team: int) -> dict:
    team_id = replay_id(f"team:{team}")
    team_games = [game for game in data.games if any(row.team == team for row in game.rows)]
    complete = [game for game in team_games if game.complete]
    newest = rg.list_order(complete)[0] if complete else None
    lineup = {row.account for row in newest.rows if row.team == team} if newest else set()

    by_player, by_hero, opponent_picks = defaultdict(list), defaultdict(list), defaultdict(list)
    opponent_bans = Counter()
    for game in complete:
        side = game.side_of(team)
        collect_team_rows(game, team, side, d.season, by_player, by_hero, opponent_picks)
        for _, is_pick, draft_side, hero in game.draft:
            if not is_pick and draft_side != side and hero in d.season.heroes:
                opponent_bans[hero] += 1

    players = []
    for account, played in by_player.items():
        own = [row for _, row in played]
        in_lineup = account in lineup
        value = {"player": d.player_ref(account), **rs.outcome(own), "kda": rs.kda(own),
                 "mostPlayedPosition": rs.most_played_position(own), **played_times(played),
                 "inLatestLineup": in_lineup}
        profile_id = replay_id(f"profile:{account}")
        players.append(Entry(profile_id, (not in_lineup, -len(own)), d.season.players[account], profile_id, value))
    heroes = [Entry(hero, (-len(own),), d.season.heroes[hero]["name"], rg.HeroId(hero),
                    {"hero": d.hero_ref(hero), **rs.outcome(own)}) for hero, own in by_hero.items()]
    picks = []
    for hero, results in opponent_picks.items():
        wins = sum(1 for won in results if won)
        picks.append(Entry(hero, (-len(results),), d.season.heroes[hero]["name"], rg.HeroId(hero),
                           {"hero": d.hero_ref(hero), "games": len(results), "wins": wins,
                            "losses": len(results) - wins, "winRate": rs.rate(wins, len(results))}))
    bans = [Entry(hero, (-count,), d.season.heroes[hero]["name"], rg.HeroId(hero),
                  {"hero": d.hero_ref(hero), "bans": count}) for hero, count in opponent_bans.items()]

    return {
        "team": dict(d.team_ref(team)),
        "scope": rs.scope_counts(team_games),
        "row": table_row("teams", data.tables["teams"].get(team_id)),
        "players": Listing(players),
        "heroes": Listing(heroes),
        "opponentPicks": Listing(picks, TOP),
        "opponentBans": Listing(bans, TOP),
    }


PAGES = {"heroes": hero_page, "players": player_page, "teams": team_page}


def expected_page(d: Details, data: ScopeData, kind: str, entity) -> dict:
    return PAGES[kind](d, data, entity)


def row_key(kind: str, entity):
    """The key of recompute_stats' expected table rows: dota hero id, profile id or team id."""
    if kind == "heroes":
        return entity
    return replay_id(f"profile:{entity}") if kind == "players" else replay_id(f"team:{entity}")


# Comparison -------------------------------------------------------------------------------------------------------

def list_key(path: str, item):
    if not isinstance(item, dict):
        return None
    if path == "positions":
        return item.get("position")
    ref, key = LIST_REF[path]
    return item[ref].get(key) if isinstance(item.get(ref), dict) else None


def list_name(path: str, item):
    if not isinstance(item, dict) or path == "positions":
        return None
    ref = item.get(LIST_REF[path][0])
    return ref.get("name") if isinstance(ref, dict) else None


class DetailChecker(rg.Checker):
    """recompute_games.Checker with the areas of the detail pages, and lists compared by key."""

    def __init__(self, hero_ids: dict | None = None):
        super().__init__(hero_ids)
        self.tallies = {area: rg.GamesTally() for area in AREAS}
        self.pages: Counter = Counter()

    def compare_page(self, kind: str, scope: str, expected: dict, actual) -> None:
        self.pages[kind] += 1
        header = HEADER_AREA[kind]
        if not isinstance(actual, dict):
            self.check(header, scope, "response", "an object", None if actual is None else type(actual).__name__)
            return
        self.check(header, scope, "fields", sorted(expected), sorted(actual))
        for key, value in expected.items():
            area = PAGE_AREAS[kind][key]
            if isinstance(value, Listing):
                self.compare_listing(area, scope, key, value, actual.get(key))
            else:
                self.compare(scope, key, value, actual.get(key), area=area)

    def compare_listing(self, area: str, scope: str, path: str, listing: Listing, actual) -> None:
        if not isinstance(actual, list):
            self.check(area, scope, path, "a list", None if actual is None else type(actual).__name__)
            return
        by_key = {}
        for item in actual:
            key = list_key(path, item)
            if key in by_key:
                self.tallies[area].extra(scope, f"{path}: {key} a second time")
                continue
            by_key[key] = item
        entries = ordered(listing, {key: list_name(path, item) for key, item in by_key.items()}, self.hero_ids)
        self.check(area, scope, f"{path} order", [entry.key for entry in entries],
                   [list_key(path, item) for item in actual])
        objects = [item for item in actual if isinstance(item, dict)]
        if entries and objects:  # every entry has exactly the contract's fields
            wanted = sorted(entries[0].value)
            union = sorted({key for item in objects for key in item})
            common = sorted(set.intersection(*(set(item) for item in objects)))
            self.check(area, scope, f"{path}[] fields", [wanted, wanted], [union, common])
        for entry in entries:
            label = f"{path}[{rs.shown(entry.name) or entry.key}]"
            item = by_key.pop(entry.key, None)
            if item is None:
                self.missing(area, scope, label)
                continue
            self.compare(scope, label, entry.value, item, area=area, fields_checked=True)
        for key in by_key:
            self.tallies[area].extra(scope, f"{path}[{key}] is not expected")


# API --------------------------------------------------------------------------------------------------------------

def page_path(kind: str, key: str) -> str:
    return f"/api/public/stats/{kind}/{urllib.parse.quote(str(key), safe='')}"


def fetch_table(client, checker: DetailChecker, kind: str, label: str, params: dict) -> list[dict] | None:
    """Every page of a table at size 200; None (and a mismatch) when the API does not answer 200."""
    items, pages = [], 0
    while pages < MAX_PAGES:
        status, body, _ = client.call(f"/api/public/stats/{kind}", {**params, "page": pages, "size": PAGE_SIZE})
        data = rg.data_of(body)
        if status != 200 or not isinstance(data, dict):
            checker.check(EXIT_CHECK, f"{label} | {kind} table", "HTTP status", 200, status)
            return None
        items.extend(item for item in data.get("items") or [] if isinstance(item, dict))
        pages += 1
        if not (data.get("page") or {}).get("hasNext"):
            break
    return items


def check_table_entry(checker, d, kind, entity, item, listed, where):
    if listed and item is None:
        checker.missing(EXIT_CHECK, where, f"{kind} table row")
    elif item is not None and not listed:
        checker.tallies[EXIT_CHECK].extra(where, f"{kind} table row")
    key = None
    if item is not None:
        expected_key, got = d.expected_key(kind, entity), item.get(KEY_FIELD[kind])
        checker.check(EXIT_CHECK, where, f"table row {KEY_FIELD[kind]}", expected_key, got)
        if isinstance(expected_key, rs.OneOf) and got in expected_key.options:
            d.team_slugs[entity] = got
        key = got if isinstance(got, str) and got else None
        if kind == "heroes" and rg.is_uuid(item.get("heroId")):
            d.hero_ids.setdefault(entity, item["heroId"])
    return key


def check_game_listing(client, checker, scope, kind, entity_id, expected_games, where):
    status, body, _ = client.call("/api/public/games", {**scope.params(), GAMES_FILTER[kind]: entity_id, "size": 1})
    listing = rg.data_of(body) if status == 200 else None
    listing = listing if isinstance(listing, dict) else {}
    newest = (listing.get("items") or [None])[0]
    checker.check(EXIT_CHECK, where, "games status", 200, status)
    checker.check(EXIT_CHECK, where, "games totalElements", len(expected_games),
                  (listing.get("page") or {}).get("totalElements"))
    checker.check(EXIT_CHECK, where, "newest game", str(expected_games[0].match_id) if expected_games else None,
                  newest.get("dotaMatchId") if isinstance(newest, dict) else None)


def check_entity(client, checker: DetailChecker, d: Details, data: ScopeData, scope: Scope, label: str, kind: str,
                 entity, item: dict | None = None, listed: bool = False) -> None:
    """The entity's page in the scope against the expected page. With a table item (the exit check): the item's key
    opens the page with 200, the page's row is the item, and the games list with the item's id has the entity's
    games. listed: the expected table lists the entity."""
    where = f"{label} | {HEADER_AREA[kind]} {rs.shown(d.name(kind, entity))}"
    key = check_table_entry(checker, d, kind, entity, item, listed, where)

    status, body, _ = client.call(page_path(kind, key or d.key(kind, entity)), scope.params())
    page = rg.data_of(body)
    ok = status == 200 and isinstance(page, dict)
    if item is not None:
        checker.check(EXIT_CHECK, where, "page status", 200, status)
    elif not ok:
        checker.check(HEADER_AREA[kind], where, "HTTP status", 200, status)
    if ok:
        checker.compare_page(kind, where, expected_page(d, data, kind, entity), page)
        if item is not None:
            checker.check(EXIT_CHECK, where, "row is the table item", "same",
                          "same" if page.get("row") == item else "differs")
    if item is None:
        return

    expected_games = games_of(kind, entity, data)
    entity_id = item.get(GAMES_FILTER[kind]) or (d.hero_ids.get(entity) if kind == "heroes" else None)
    check_game_listing(client, checker, scope, kind, entity_id, expected_games, where)


def check_scope(client, checker: DetailChecker, d: Details, scope: Scope, label: str) -> None:
    """Every entity of the scope, through its table row where the table lists it (the exit check)."""
    data = scope_data(d.season, scope)
    for kind in KINDS:
        items = fetch_table(client, checker, kind, label, scope.params()) or []
        table, unknown = {}, []
        for item in items:
            entity = d.entity_of(kind, item)
            if entity is None or entity in table:
                unknown.append(item)
            else:
                table[entity] = item
        for item in unknown:
            checker.tallies[EXIT_CHECK].extra(label, f"{kind} table row {item.get('name')!r} is not in the season "
                                                       "(or a second time)")
        for entity in sorted(set(entities(kind, data)) | set(table)):
            check_entity(client, checker, d, data, scope, label, kind, entity, table.get(entity),
                         listed=row_key(kind, entity) in data.tables[kind])


def sample(data: ScopeData) -> list[tuple[str, object]]:
    """The two heroes and two players with the most rows and the team with the most complete games."""
    heroes = rg.top(Counter({hero: len(rows) for hero, rows in data.by_hero.items()}), 2)
    players = rg.top(Counter({account: len(rows) for account, rows in data.by_account.items()}), 2)
    teams = rs.top_teams(data.games, 1)
    return [("heroes", hero) for hero in heroes] + [("players", account) for account in players] + [
        ("teams", team) for team in teams]


def sample_scopes(season: rs.Season, league: int) -> list[tuple[str, Scope]]:
    """Each patch of the season, and the middle half of the tournament's games as a from/to window."""
    title = season.tournaments[league]["title"]
    scopes = [(f"{title} | patchId={patch}", Scope(league=league, patch=patch))
              for patch in sorted({game.patch for game in season.games if game.patch is not None})]
    starts = sorted(game.started_at for game in season.games
                    if game.league_id == league and game.started_at is not None)
    if len(starts) >= 4:
        start, end = starts[len(starts) // 4], starts[3 * len(starts) // 4]
        if start < end:
            scopes.append((f"{title} | from {rg.iso(start)} to {rg.iso(end)}", Scope(league=league, start=start,
                                                                                      end=end)))
    return scopes


def check_samples(client, checker: DetailChecker, d: Details, picks: list, scopes: list) -> None:
    for label, scope in scopes:
        data = scope_data(d.season, scope)
        for kind, entity in picks:
            check_entity(client, checker, d, data, scope, label, kind, entity)


def untraced_heroes(season: rs.Season) -> list[int]:
    """Catalog heroes with no counted row and no draft row in the season, whose slug no other hero has."""
    traced = {row.hero for game in season.games for row in game.rows}
    traced |= {hero for game in season.games for _, _, _, hero in game.draft}
    slugs = Counter(hero["slug"] for hero in season.heroes.values())
    return sorted(hero for hero, info in season.heroes.items() if hero not in traced and slugs[info["slug"]] == 1)


def check_errors(client, checker: DetailChecker, d: Details, keys: dict, untraced: list[int]) -> None:
    """404 and 400 answers, and Cache-Control on each endpoint. keys: one key per kind that has a page."""
    taken = {hero["slug"] for hero in d.season.heroes.values()}
    taken |= {slug for info in d.season.teams.values() for slug in rg.options(info["slug"])}
    unknown_slug = next(slug for slug in (f"zz-no-such-entity-{n}" for n in range(100)) if slug not in taken)
    cases = [(page_path("heroes", unknown_slug), 404), (page_path("teams", unknown_slug), 404),
             (page_path("players", replay_id("profile:0")), 404),
             (page_path("heroes", "Bad_Slug"), 400), (page_path("teams", "Bad_Slug"), 400),
             (page_path("heroes", "a" * 81), 400), (page_path("teams", "a" * 81), 400),
             (page_path("players", "not-a-uuid"), 400)]
    cases += [(page_path("heroes", d.season.heroes[hero]["slug"]), 404) for hero in untraced]
    for path, want in cases:
        status, body, _ = client.call(path)
        checker.check("errors", path, "status", want, status)
        if want == 404:
            checker.check("errors", path, "code", "RESOURCE_NOT_FOUND",
                          body.get("code") if isinstance(body, dict) else None)
    for kind, key in keys.items():
        status, _, _ = client.call(page_path(kind, key), {"from": "2026-09-01T00:00:00Z", "to": "2026-08-01T00:00:00Z"})
        checker.check("errors", f"{page_path(kind, key)} from after to", "status", 400, status)
        status, _, headers = client.call(page_path(kind, key))
        checker.check("errors", page_path(kind, key), "status", 200, status)
        checker.check("errors", page_path(kind, key), "Cache-Control", "public, max-age=60",
                      rg.cache_control_ok(headers))


def seed_team_slugs(d: Details, teams: list) -> None:
    for team in teams:
        if not isinstance(team, dict):
            continue
        entity = d.team_ids.get(team.get("id"))
        expected = d.season.teams[entity]["slug"] if entity is not None else None
        if isinstance(expected, rs.OneOf) and team.get("slug") in expected.options:
            d.team_slugs[entity] = team["slug"]


def seed_from_filters(client, d: Details, checker: DetailChecker) -> None:
    """Hero uuids and team slugs as /filters lists them, so every response is held to the same ones."""
    status, body, _ = client.call("/api/public/stats/filters")
    data = rg.data_of(body) or {}
    for hero in data.get("heroes") or []:
        if isinstance(hero, dict) and rs.is_int(hero.get("dotaHeroId")) and rg.is_uuid(hero.get("id")):
            d.hero_ids.setdefault(hero["dotaHeroId"], hero["id"])
    seed_team_slugs(d, data.get("teams") or [])
    if not d.hero_ids:
        checker.notes.append(f"/api/public/stats/filters gave no hero ids (HTTP {status}); hero uuids are checked for "
                             "consistency only")


def estimate(d: Details, leagues: list[int], unscoped: bool) -> int:
    """Requests of a full run: tables, pages and games lists, samples, errors (rough, without 429 retries)."""
    total = 2 + 8 + 2 * 3 + 3  # filters, scope probe, errors, from-after-to and Cache-Control, unknown tournament
    for league in leagues:
        data = scope_data(d.season, Scope(league=league))
        rows = sum(len(table) for table in data.tables.values())
        pages = sum(len(entities(kind, data)) for kind in KINDS)
        total += 3 + pages + rows + len(sample(data)) * len(sample_scopes(d.season, league))
    if unscoped:
        data = scope_data(d.season, Scope())
        total += 3 + sum(len(entities(kind, data)) for kind in KINDS) + sum(len(t) for t in data.tables.values())
        total += len(untraced_heroes(d.season))
    return total


# Main -------------------------------------------------------------------------------------------------------------

def check_details(client, checker, d, leagues, args):
    season = d.season
    unscoped = args.unscoped
    seed_from_filters(client, d, checker)
    if not unscoped:
        status, body, _ = client.call("/api/public/stats/teams", {"size": 1})
        api_games = ((rg.data_of(body) or {}).get("scope") or {}).get("games") if status == 200 else None
        unscoped = api_games == len(season.games)
        if not unscoped:
            print(f"season-wide checks skipped: API scope {api_games} games, season {len(season.games)}; "
                  "the database holds games outside the season")

    picks_of = {}
    for number, league in enumerate(leagues, start=1):
        title = season.tournaments[league]["title"]
        check_scope(client, checker, d, Scope(league=league), title)
        picks_of[league] = sample(scope_data(season, Scope(league=league)))
        check_samples(client, checker, d, picks_of[league], sample_scopes(season, league))
        print(f"  {number}/{len(leagues)} tournaments checked ({client.requests} requests)")
    first = picks_of[leagues[0]]
    picks = [next(pick for pick in first if pick[0] == kind) for kind in KINDS if any(p[0] == kind for p in first)]
    check_samples(client, checker, d, picks, [("unknown tournament", Scope(league=0))])

    untraced = []
    if unscoped and not args.league:
        check_scope(client, checker, d, Scope(), "season")
        untraced = untraced_heroes(season)
        print(f"  season-wide checked ({client.requests} requests)")
    check_errors(client, checker, d, {kind: d.key(kind, entity) for kind, entity in picks}, untraced)
    return unscoped


def report_details(args, checker, client, leagues, manifest, season, unscoped) -> int:
    mismatches = [{"area": area, **mismatch} for area, tally in checker.tallies.items()
                  for mismatch in tally.mismatches]
    notes = checker.notes + [note for tally in checker.tallies.values() for note in tally.notes]
    for note in notes:
        print(f"note: {note}")
    for mismatch in mismatches[:args.show]:
        print(f"MISMATCH {mismatch['scope']}: {mismatch['field']}: expected {mismatch['expected']}, "
              f"got {mismatch['actual']}")
    if len(mismatches) > args.show:
        print(f"... {len(mismatches) - args.show} more (see the report)")
    for area, tally in checker.tallies.items():
        if tally.compared:
            print(f"{area}: {tally.compared - len(tally.mismatches)}/{tally.compared} values match; "
                  f"{len(tally.mismatches)} mismatch(es)")
    compared = sum(tally.compared for tally in checker.tallies.values())
    print(f"total: {compared - len(mismatches)}/{compared} values match; {len(mismatches)} mismatch(es); "
          f"pages compared: " + ", ".join(f"{count} {kind}" for kind, count in sorted(checker.pages.items()))
          + f"; {client.requests} API request(s)")

    by_field = Counter((m["area"], re.sub(r"\[[^\]]*\]", "[]", m["field"])) for m in mismatches)
    report_path = args.json or HERE / "reports" / f"recompute-details-{args.season}.json"
    report_path.parent.mkdir(parents=True, exist_ok=True)
    with report_path.open("w", encoding="utf-8", newline="\n") as handle:
        json.dump({"season_id": manifest["season_id"], "dataset": manifest["dataset"], "api": args.api,
                   "generated_at": datetime.now(timezone.utc).isoformat(timespec="seconds"),
                   "leagues": leagues, "unscoped": bool(unscoped and not args.league),
                   "pages_compared": dict(sorted(checker.pages.items())), "requests": client.requests,
                   "values_compared": compared, "values_matched": compared - len(mismatches),
                   "areas": {area: {"values_compared": tally.compared,
                                    "values_matched": tally.compared - len(tally.mismatches)}
                             for area, tally in checker.tallies.items()},
                   "games_left_out": [{"match_id": m, "reason": r} for m, r in season.skipped],
                   "notes": notes,
                   "mismatches_by_field": [{"area": area, "field": name, "count": count}
                                           for (area, name), count in by_field.most_common()],
                   "mismatches": mismatches[:MAX_REPORTED_MISMATCHES]},
                  handle, indent=2, ensure_ascii=False, default=str)
        handle.write("\n")
    print(f"report: {report_path}")
    return 1 if mismatches else 0


def main() -> int:
    for stream in (sys.stdout, sys.stderr):
        if hasattr(stream, "reconfigure"):
            stream.reconfigure(errors="backslashreplace")  # player and team names on a non-UTF-8 console
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("--season", required=True)
    parser.add_argument("--league", type=int, action="append", help="only the tournaments of these league ids")
    parser.add_argument("--api", default="http://127.0.0.1:8080", help="backend base URL")
    parser.add_argument("--allow-remote-api", action="store_true",
                        help="call an API that is not on this machine (it is checked against the local cache)")
    parser.add_argument("--unscoped", action="store_true",
                        help="also run the season-wide checks, for a database that holds only the season (otherwise "
                             "they run only when the API's unfiltered scope has exactly the season's games)")
    parser.add_argument("--cache", default=str(RawCache().root))
    parser.add_argument("--json", type=Path,
                        help="write the report here instead of reports/recompute-details-<season>.json")
    parser.add_argument("--show", type=int, default=30, help="mismatches to print (default 30)")
    args = parser.parse_args()

    if urllib.parse.urlsplit(args.api).scheme not in ("http", "https"):
        print(f"--api must be an http or https URL, not {args.api!r}", file=sys.stderr)
        return 2
    if not rs.api_is_local(args.api) and not args.allow_remote_api:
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
        heroes = json.loads(heroes_file.read_bytes())
        patches = cache.read_constant("patch") if cache.has_constant("patch") else None
        season = rs.load_season(manifest, cache, index, heroes, patches)
    except ValueError as error:  # a checksum that does not match the index
        print(error, file=sys.stderr)
        return 2

    d = Details(season=season, extra=hero_extra(heroes))
    leagues = sorted({game.league_id for game in season.games if not args.league or game.league_id in args.league},
                     key=lambda league: season.tournaments[league]["title"])
    if not leagues:
        print("no tournament of the season matches --league", file=sys.stderr)
        return 2
    whole = scope_data(season, Scope())
    print(f"Expected: {len(season.games)} games, {len(entities('heroes', whole))} heroes, "
          f"{len(entities('players', whole))} players, {len(entities('teams', whole))} teams in "
          f"{len(season.tournaments)} tournaments; checking {len(leagues)} tournament(s), about "
          f"{estimate(d, leagues, not args.league)} requests (600 a minute; a 429 waits for the next minute)")
    for match_id, reason in season.skipped:
        print(f"  game {match_id} is left out: {reason}")

    client = rg.Client(Api(args.api, None))
    checker = DetailChecker(d.hero_ids)

    try:
        unscoped = check_details(client, checker, d, leagues, args)
    except ApiError as error:
        print(error, file=sys.stderr)
        return 2

    return report_details(args, checker, client, leagues, manifest, season, unscoped)


if __name__ == "__main__":
    sys.exit(main())

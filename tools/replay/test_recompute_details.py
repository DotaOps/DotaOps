"""Unit tests for recompute_details.py: python -I -m unittest discover -s tools/replay -p "test_*.py".

Tiny hand-built payloads and a fake API; no network, no database, no cache.
"""

from __future__ import annotations

import copy
import dataclasses
import math
import re
import sys
import unittest
import uuid
from datetime import datetime, timezone
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import recompute_details as rd  # noqa: E402
import recompute_games as rg  # noqa: E402
import recompute_stats as rs  # noqa: E402
from recompute import replay_id  # noqa: E402

A, B, C = 111, 222, 333
LEAGUE, OTHER = 1, 2
ROSTER = {A: [100, 101, 102, 103, 104], B: [200, 201, 202, 203, 204], C: [300, 301, 302, 303, 304]}
EXTRA_PLAYERS = [105] + list(range(1000, 1012))
TEAMS = {A: {"name": "Alpha", "tag": "A", "logoUrl": None, "slug": "alpha"},
         B: {"name": "Beta", "tag": "B", "logoUrl": "https://example.invalid/b.png", "slug": "beta"},
         C: {"name": "Gamma", "tag": None, "logoUrl": None, "slug": "gamma"}}
HEROES = [{"id": hero, "name": f"npc_dota_hero_h{hero}", "localized_name": f"Hero {hero}",
           "primary_attr": "agi" if hero % 2 else "str", "attack_type": "Melee", "roles": ["Carry", "Escape"]}
          for hero in list(range(1, 31)) + [50, 51, 60]]
HEROES[1]["roles"] = None
# Safe, safe, mid, off, off; by net worth this is positions 1, 5, 2, 3, 4 at high confidence.
LANES = (1, 1, 2, 3, 3)
NET_WORTH = (20000, 6000, 17000, 14000, 8000)
STATS = {"kills": 2, "deaths": 1, "assists": 3, "last_hits": 100, "denies": 5, "gold_per_min": 500,
         "xp_per_min": 600, "hero_damage": 10000, "tower_damage": 1000, "hero_healing": 0, "level": 20}


def payload(match_id, radiant, dire, radiant_win, heroes, start, picks_bans=None, changes=None, patch=60):
    """Ten players: slots 0-4 for the radiant team's roster, 128-132 for the dire team's. changes[slot] updates a
    player; None drops it."""
    players = []
    for index in range(10):
        slot = index if index < 5 else 128 + index - 5
        change = (changes or {}).get(slot, {})
        if change is None:
            continue
        players.append({"player_slot": slot, "hero_id": heroes[index],
                        "account_id": ROSTER[radiant if index < 5 else dire][index % 5], **STATS,
                        "lane_role": LANES[index % 5], "net_worth": NET_WORTH[index % 5], "is_roaming": False,
                        **change})
    game = {"match_id": match_id, "radiant_team_id": radiant, "dire_team_id": dire, "radiant_win": radiant_win,
            "start_time": start, "duration": 2000, "patch": patch, "version": 22, "players": players}
    if picks_bans is not None:
        game["picks_bans"] = picks_bans
    return game


def draft(*entries):
    """(order, is_pick, team 0 Radiant or 1 Dire, hero)."""
    return [{"order": order, "is_pick": pick, "team": team, "hero_id": hero} for order, pick, team, hero in entries]


def series(key, a, b):
    return {"key": key, "team_ids": [a, b], "best_of": 1, "winner_team_id": None, "score": {},
            "games": [{"start_time": "2026-01-01T00:00:00+00:00"}]}


def season_of(*games):
    """games: (payload, league, (team, team)); every game is its own series."""
    built = []
    for number, (game, league, teams) in enumerate(games):
        result = rs.build_game(game, league, series(f"s{number}", *teams))
        assert isinstance(result, rs.Game), result
        built.append(result)
    names = {account: f"p{account}" for roster in ROSTER.values() for account in roster}
    names.update({account: f"x{account}" for account in EXTRA_PLAYERS})
    tournaments = {league: {"id": replay_id(f"tournament:{league}"), "slug": f"cup-{league}", "title": f"Cup {league}",
                            "startsAt": None, "status": "finished"} for league in (LEAGUE, OTHER)}
    return rs.Season(games=built, series_winner={}, heroes=rs.hero_catalog(HEROES), teams=copy.deepcopy(TEAMS),
                     players=names, tournaments=tournaments, patch_names={}, skipped=[])


def details(season):
    return rd.Details(season=season, extra=rd.hero_extra(HEROES))


def three_games():
    """g1 A beats B (A Radiant), g2 B beats A (B Radiant), g3 C beats A (A Radiant); hero 1 is A's carry (p100) in
    all three. In g1 A bans 50 and B bans 51; in g2 B (Radiant) bans 50."""
    g1 = payload(1, A, B, True, [1, 2, 3, 4, 5, 6, 7, 8, 9, 10], 1000,
                 picks_bans=draft((0, False, 0, 50), (1, False, 1, 51), (2, True, 0, 1)),
                 changes={0: {"kills": 3, "deaths": 0, "assists": 4, "gold_per_min": None}})
    g2 = payload(2, B, A, True, [11, 12, 13, 14, 15, 1, 2, 3, 4, 16], 2000, picks_bans=draft((0, False, 0, 50)))
    g3 = payload(3, A, C, False, [1, 17, 18, 19, 20, 21, 22, 23, 24, 25], 3000)
    return season_of((g1, LEAGUE, (A, B)), (g2, LEAGUE, (A, B)), (g3, LEAGUE, (A, C)))


def page(d, kind, entity, scope=rd.Scope()):
    return rd.expected_page(d, rd.scope_data(d.season, scope), kind, entity)


def listed(value, names=None):
    """A Listing's entries in the contract's order, as plain values."""
    return [entry.value for entry in rd.ordered(value, names or {}, {})]


def hero_uuid(dota_hero_id):
    return f"00000000-0000-3000-8000-{dota_hero_id:012d}"


def render(value):
    """An expected value as the API would send it (first candidate of a OneOf, a uuid per hero)."""
    if isinstance(value, rd.Listing):
        return [render(entry.value) for entry in rd.ordered(value, {}, {})]
    if isinstance(value, rg.HeroId):
        return hero_uuid(value.dota_hero_id)
    if isinstance(value, rs.OneOf):
        return render(value.options[0])
    if isinstance(value, datetime):
        return value.strftime("%Y-%m-%dT%H:%M:%SZ")
    if isinstance(value, dict):
        return {key: render(item) for key, item in value.items()}
    if isinstance(value, list):
        return [render(item) for item in value]
    return value


def mismatch_fields(checker, area=None):
    return [m["field"] for name, tally in checker.tallies.items() for m in tally.mismatches
            if area is None or name == area]


class ScopeTest(unittest.TestCase):
    def test_params_and_from_inclusive_to_exclusive(self):
        start = datetime.fromtimestamp(1000, timezone.utc)
        end = datetime.fromtimestamp(3000, timezone.utc)
        scope = rd.Scope(league=LEAGUE, patch=60, start=start, end=end)
        self.assertEqual(scope.params(), {"tournamentId": replay_id(f"tournament:{LEAGUE}"), "patchId": 60,
                                          "from": "1970-01-01T00:16:40Z", "to": "1970-01-01T00:50:00Z"})
        season = three_games()
        self.assertEqual([game.match_id for game in season.games if scope.keeps(game)], [1, 2])
        self.assertEqual([game.match_id for game in season.games if rd.Scope(patch=61).keeps(game)], [])
        self.assertEqual(rd.Scope().params(), {})

    def test_samples_take_each_patch_and_the_middle_half(self):
        season = three_games()
        season.games.append(rs.build_game(payload(4, A, B, True, list(range(1, 11)), 4000, patch=61), LEAGUE,
                                          series("s4", A, B)))
        labels = [label for label, _ in rd.sample_scopes(season, LEAGUE)]
        self.assertEqual(labels, ["Cup 1 | patchId=60", "Cup 1 | patchId=61",
                                  "Cup 1 | from 1970-01-01T00:33:20Z to 1970-01-01T01:06:40Z"])
        picks = rd.sample(rd.scope_data(season, rd.Scope(league=LEAGUE)))
        self.assertEqual(picks, [("heroes", 1), ("heroes", 2), ("players", 100), ("players", 101), ("teams", A)])


class HeroPageTest(unittest.TestCase):
    def setUp(self):
        self.d = details(three_games())

    def test_header_scope_row_and_positions(self):
        hero = page(self.d, "heroes", 1)
        self.assertEqual(sorted(hero), ["hero", "players", "positions", "row", "scope", "teams", "unassignedGames"])
        self.assertEqual({key: hero["hero"][key] for key in ("dotaHeroId", "name", "slug", "roles")},
                         {"dotaHeroId": 1, "name": "Hero 1", "slug": "h1", "roles": ["Carry", "Escape"]})
        self.assertEqual(hero["hero"]["primaryAttr"], rs.OneOf("agi", None), "the sync does not store it")
        self.assertEqual(page(self.d, "heroes", 2)["hero"]["roles"], [], "roles [] when heroes.json has none")
        self.assertEqual(hero["scope"], {"games": 3, "gamesWithDraft": 2})
        self.assertEqual((hero["row"]["games"], hero["row"]["heroId"], sorted(hero["row"])),
                         (3, rg.HeroId(1), sorted(rs.HERO_FIELDS)))
        self.assertEqual(listed(hero["positions"]),
                         [{"position": 1, "games": 3, "wins": 1, "losses": 2, "winRate": Decimal("33.33"),
                           "kda": Decimal("8.50"), "avgGpm": Decimal("500.00"), "avgXpm": Decimal("600.00")}],
                         "(7 + 10) / 2; the missing GPM of g1 is skipped")
        self.assertEqual(hero["unassignedGames"], 0)

    def test_positions_and_unassigned_add_up_to_the_row(self):
        conflict = {0: {"lane_role": 2}, 1: {"lane_role": 2}, 2: {"lane_role": 1}}  # low confidence on Radiant
        season = season_of((payload(1, A, B, True, list(range(1, 11)), 1, changes=conflict), LEAGUE, (A, B)),
                           (payload(2, B, A, True, [6, 7, 8, 9, 10, 1, 2, 3, 4, 5], 2), LEAGUE, (A, B)))
        hero = page(details(season), "heroes", 1)
        self.assertEqual(hero["unassignedGames"], 1)
        positions = listed(hero["positions"])
        self.assertEqual(sum(p["games"] for p in positions) + hero["unassignedGames"], hero["row"]["games"])
        self.assertEqual([p["position"] for p in positions], [1])
        self.assertNotIn("kda", listed(page(details(season), "players", 100)["positions"])[0], "players: no averages")

    def test_players_and_teams_with_bans_by_side(self):
        hero = page(self.d, "heroes", 1)
        players = listed(hero["players"])
        self.assertEqual([(p["player"]["name"], p["team"]["name"], p["games"]) for p in players],
                         [("p100", "Alpha", 3)])
        self.assertEqual(sorted(players[0]), sorted(["player", "team", "games", "wins", "losses", "winRate", "kda",
                                                     "avgGpm", "avgXpm"]))
        self.assertEqual(listed(hero["teams"]), [{"team": self.d.team_ref(A), "picks": 3, "wins": 1, "losses": 2,
                                                  "winRate": Decimal("33.33"), "bans": 0}])
        banned = page(self.d, "heroes", 50)
        self.assertEqual((banned["row"]["games"], banned["row"]["bans"], banned["positions"].entries,
                          banned["unassignedGames"], banned["players"].entries), (0, 2, [], 0, []))
        self.assertEqual([(t["team"]["name"], t["picks"], t["bans"], t["winRate"]) for t in listed(banned["teams"])],
                         [("Alpha", 0, 1, None), ("Beta", 0, 1, None)], "A's ban in g1, B's in g2; name order")
        self.assertEqual([(t["team"]["name"], t["bans"]) for t in listed(page(self.d, "heroes", 51)["teams"])],
                         [("Beta", 1)])

    def test_players_stop_at_ten_by_games_then_win_rate_then_name(self):
        games = [(payload(10 + index, A, B, index % 2 == 0, list(range(1, 11)), 100 + index,
                          changes={0: {"account_id": 1000 + index}}), LEAGUE, (A, B)) for index in range(12)]
        games.append((payload(30, A, B, False, list(range(1, 11)), 500, changes={0: {"account_id": 1011}}),
                      LEAGUE, (A, B)))
        season = season_of(*games)
        players = listed(page(details(season), "heroes", 1)["players"])
        self.assertEqual(len(players), 10)
        self.assertEqual([p["player"]["name"] for p in players],
                         ["x1011", "x1000", "x1002", "x1004", "x1006", "x1008", "x1010", "x1001", "x1003", "x1005"],
                         "two games first; then a win rate of 100 before 0, each by name")

    def test_player_team_on_the_hero_ties_go_to_the_latest_game(self):
        for_a = payload(1, A, B, True, list(range(1, 11)), 1000)
        for_c = payload(2, C, B, True, list(range(1, 11)), 5000, changes={0: {"account_id": 100}})
        hero = page(details(season_of((for_a, LEAGUE, (A, B)), (for_c, LEAGUE, (C, B)))), "heroes", 1)
        self.assertEqual(listed(hero["players"])[0]["team"]["name"], "Gamma")
        names = [t["team"]["name"] for t in listed(hero["teams"])]
        self.assertEqual(names, ["Alpha", "Gamma"], "one pick each, then by name")


class PlayerPageTest(unittest.TestCase):
    def test_teams_history_heroes_and_positions(self):
        season = three_games()
        season.games.append(rs.build_game(payload(4, C, B, True, [26, 27, 28, 29, 30, 6, 7, 8, 9, 10], 4000,
                                                  changes={1: {"account_id": 100}}), LEAGUE, series("s4", C, B)))
        player = page(details(season), "players", 100)
        self.assertEqual(sorted(player), ["heroes", "noTeamGames", "player", "positions", "row", "scope", "teams",
                                          "unassignedGames"])
        self.assertEqual(player["player"], {"profileId": replay_id("profile:100"), "name": "p100"})
        self.assertEqual((player["row"]["games"], player["row"]["teamSlug"], player["row"]["teamName"]),
                         (4, "alpha", "Alpha"))
        teams = listed(player["teams"])
        self.assertEqual([(t["team"]["slug"], t["games"], t["wins"]) for t in teams],
                         [("gamma", 1, 1), ("alpha", 3, 1)],
                         "latest game first")
        moment = lambda seconds: datetime.fromtimestamp(seconds, timezone.utc)  # noqa: E731
        self.assertEqual((teams[1]["firstPlayedAt"], teams[1]["lastPlayedAt"]), (moment(1000), moment(3000)))
        heroes = listed(player["heroes"])
        self.assertEqual([(h["hero"]["name"], h["games"]) for h in heroes], [("Hero 1", 3), ("Hero 27", 1)])
        self.assertEqual([(p["position"], p["games"]) for p in listed(player["positions"])], [(1, 3), (5, 1)])
        self.assertEqual((player["noTeamGames"], player["unassignedGames"]), (0, 0))

    def test_rows_without_team_and_unknown_heroes_still_count_in_row(self):
        season = season_of((payload(1, A, B, True, [99, 2, 3, 4, 5, 6, 7, 8, 9, 10], 1000), LEAGUE, (A, B)),
                           (payload(2, A, B, True, list(range(1, 11)), 2000), LEAGUE, (A, B)))
        game = season.games[1]
        game.rows = [dataclasses.replace(row, team=None) if row.slot == 0 else row for row in game.rows]
        player = page(details(season), "players", 100)
        self.assertEqual((player["row"]["games"], player["noTeamGames"]), (2, 1))
        self.assertEqual([t["games"] for t in listed(player["teams"])], [1])
        self.assertEqual([h["hero"]["dotaHeroId"] for h in listed(player["heroes"])], [1], "hero 99 is not in heroes")
        self.assertEqual(sum(t["games"] for t in listed(player["teams"])) + player["noTeamGames"],
                         player["row"]["games"])


class TeamPageTest(unittest.TestCase):
    def season(self):
        """three_games, A's slot 4 in g1 is the substitute 105, and g5 (A against B, last) has nine players."""
        season = three_games()
        g1 = payload(1, A, B, True, [1, 2, 3, 4, 5, 6, 7, 8, 9, 10], 1000,
                     picks_bans=draft((0, False, 0, 50), (1, False, 1, 51), (2, True, 0, 1)),
                     changes={4: {"account_id": 105}})
        season.games[0] = rs.build_game(g1, LEAGUE, series("s0", A, B))
        nine = payload(5, A, B, False, list(range(1, 11)), 9000, changes={132: None})
        season.games.append(rs.build_game(nine, LEAGUE, series("s5", A, B)))
        return season

    def test_complete_games_lineup_and_order(self):
        d = details(self.season())
        team = page(d, "teams", A)
        self.assertEqual(sorted(team), ["heroes", "opponentBans", "opponentPicks", "players", "row", "scope", "team"])
        self.assertEqual(team["team"], {"id": replay_id(f"team:{A}"), "name": "Alpha", "tag": "A", "slug": "alpha",
                                        "logoUrl": None})
        self.assertEqual(team["scope"], {"games": 4, "gamesWithDraft": 2}, "every game of the team, complete or not")
        self.assertEqual((team["row"]["games"], team["row"]["slug"]), (3, "alpha"), "the table counts complete games")
        players = listed(team["players"])
        self.assertEqual([(p["player"]["name"], p["games"], p["inLatestLineup"]) for p in players],
                         [("p100", 3, True), ("p101", 3, True), ("p102", 3, True), ("p103", 3, True),
                          ("p104", 2, True), ("x105", 1, False)], "g3 is the latest complete game")
        self.assertEqual((players[0]["mostPlayedPosition"], players[4]["mostPlayedPosition"]), (1, 4))
        self.assertEqual(sorted(players[0]), ["firstPlayedAt", "games", "inLatestLineup", "kda", "lastPlayedAt",
                                              "losses", "mostPlayedPosition", "player", "winRate", "wins"])
        heroes = listed(team["heroes"])
        self.assertEqual([(h["hero"]["name"], h["games"]) for h in heroes[:5]],
                         [("Hero 1", 3), ("Hero 2", 2), ("Hero 3", 2), ("Hero 4", 2), ("Hero 16", 1)])
        self.assertEqual(sorted(heroes[0]), ["games", "hero", "losses", "winRate", "wins"])

    def test_opponents_stop_at_ten_and_count_the_other_side(self):
        team = page(details(self.season()), "teams", A)
        picks = listed(team["opponentPicks"])
        self.assertEqual([p["hero"]["name"] for p in picks],
                         ["Hero 10", "Hero 11", "Hero 12", "Hero 13", "Hero 14", "Hero 15", "Hero 21", "Hero 22",
                          "Hero 23", "Hero 24"], "fifteen heroes with one game each, by name by code point")
        self.assertEqual((picks[0]["wins"], picks[0]["losses"], picks[0]["winRate"]), (1, 0, Decimal("100.00")),
                         "A won g1, where B played hero 10")
        self.assertEqual((picks[1]["wins"], picks[1]["winRate"]), (0, Decimal("0.00")))
        self.assertEqual(listed(team["opponentBans"]), [{"hero": details(self.season()).hero_ref(50), "bans": 1},
                                                        {"hero": details(self.season()).hero_ref(51), "bans": 1}],
                         "B's bans in g1 (Dire) and g2 (Radiant); A's own ban of 50 does not count")

    def test_games_of_a_team_include_incomplete_games(self):
        d = details(self.season())
        data = rd.scope_data(d.season, rd.Scope(league=LEAGUE))
        self.assertEqual([game.match_id for game in rd.games_of("teams", A, data)], [5, 3, 2, 1])
        self.assertEqual([game.match_id for game in rd.games_of("heroes", 50, data)], [], "a ban is not a game")
        self.assertEqual([game.match_id for game in rd.games_of("players", 105, data)], [1])

    def test_empty_scope_gives_empty_lists(self):
        d = details(self.season())
        for kind, entity in (("heroes", 1), ("players", 100), ("teams", A)):
            empty = page(d, kind, entity, rd.Scope(league=0))
            self.assertIsNone(empty["row"], kind)
            self.assertEqual(empty["scope"], {"games": 0, "gamesWithDraft": 0})
            self.assertTrue(all(value.entries == [] for value in empty.values() if isinstance(value, rd.Listing)))


class OrderTest(unittest.TestCase):
    def test_names_from_the_api_ascii_lower_and_the_id(self):
        def entry(key, name, entity_id, rank=(0,)):
            return rd.Entry(key, rank, name, entity_id, {"key": key})

        listing = rd.Listing([entry(1, "beta", "b"), entry(2, "Alpha", "z"), entry(3, "alpha", "a"),
                              entry(4, "Émile", "c"), entry(5, rs.OneOf("Zed", "Aaa (5)"), "d"),
                              entry(6, "zz", "e", rank=(-1,))])
        self.assertEqual([e.key for e in rd.ordered(listing, {}, {})], [6, 2, 3, 1, 5, 4])
        self.assertEqual([e.key for e in rd.ordered(listing, {5: "Aaa (5)"}, {})], [6, 5, 2, 3, 1, 4])
        self.assertEqual(len(rd.ordered(rd.Listing(listing.entries, 2), {}, {})), 2)
        self.assertEqual(rd.descending(None), (1, 0))
        self.assertLess(rd.descending(Decimal("60.00")), rd.descending(Decimal("50.00")))
        self.assertLess(rd.descending(Decimal("0")), rd.descending(None))


class FakeApi:
    """Serves the tables, the detail pages, the games list and /filters from the expected values, as the contract
    says; hook(path, params, status, body) may change an answer."""

    SLUG = re.compile(r"[a-z0-9]+(?:-[a-z0-9]+)*")

    def __init__(self, d, hook=None):
        self.d, self.hook, self.requests = d, hook, 0
        self.leagues = {replay_id(f"tournament:{league}"): league for league in (LEAGUE, OTHER)}
        everything = rd.scope_data(d.season, rd.Scope())
        self.public = {"heroes": {d.season.heroes[h]["slug"]: h for h in rd.entities("heroes", everything)},
                       "players": {replay_id(f"profile:{a}"): a for a in rd.entities("players", everything)},
                       "teams": {rg.options(d.season.teams[t]["slug"])[0]: t for t in rd.entities("teams", everything)}}

    def scope(self, params):
        tournament = params.get("tournamentId")
        return rd.Scope(league=self.leagues.get(tournament, 0) if tournament else None, patch=params.get("patchId"),
                        start=rs.parse_time(params.get("from")), end=rs.parse_time(params.get("to")))

    def call(self, path, params=None):
        self.requests += 1
        params = dict(params or {})
        status, body = self.answer(path, params)
        if self.hook:
            status, body = self.hook(path, params, status, copy.deepcopy(body))
        return status, body, {"Cache-Control": "public, max-age=60"} if status == 200 else {}

    def games(self, params, scope, number, size):
        games = self.d.season.games
        for name, test in (("heroId", lambda g, v: any(hero_uuid(r.hero) == v for r in g.rows)),
                           ("profileId", lambda g, v: any(replay_id(f"profile:{r.account}") == v for r in g.rows)),
                           ("teamId", lambda g, v: any(replay_id(f"team:{r.team}") == v for r in g.rows))):
            if name in params:
                games = [game for game in games if test(game, params[name])]
        items = [{"dotaMatchId": str(game.match_id)} for game in rg.list_order(g for g in games if scope.keeps(g))]
        return 200, self.paged(items, number, size)

    def answer(self, path, params):
        d = self.d
        if path == "/api/public/stats/filters":
            heroes = [{"id": hero_uuid(h), "dotaHeroId": h} for h in sorted(d.season.heroes)]
            return 200, {"data": {"heroes": heroes, "teams": []}}
        scope = self.scope(params)
        if scope.start and scope.end and scope.start > scope.end:
            return 400, {"code": "VALIDATION_FAILED"}
        data = rd.scope_data(d.season, scope)
        size, number = params.get("size", 50), params.get("page", 0)
        if path == "/api/public/games":
            return self.games(params, scope, number, size)
        match = re.fullmatch(r"/api/public/stats/(heroes|players|teams)(?:/(.+))?", path)
        kind, key = match.groups()
        if key is None:
            fields, id_field, _ = rs.TABLES[kind]
            rows = [render({"heroId": rg.HeroId(row["dotaHeroId"]), **row} if kind == "heroes" else row)
                    for row in data.tables[kind].values()]
            rows.sort(key=lambda item: rs.order_key(item, id_field, "games"))
            return 200, self.paged(rows, number, size)
        if kind == "players":
            try:
                valid = str(uuid.UUID(key)) == key
            except ValueError:
                valid = False
        else:
            valid = bool(self.SLUG.fullmatch(key)) and len(key) <= 80
        if not valid:
            return 400, {"code": "VALIDATION_FAILED"}
        entity = self.public[kind].get(key)
        if entity is None:
            return 404, {"code": "RESOURCE_NOT_FOUND"}
        return 200, {"data": render(rd.expected_page(d, data, kind, entity))}

    @staticmethod
    def paged(items, number, size):
        pages = math.ceil(len(items) / size)
        return {"data": {"items": items[number * size:(number + 1) * size],
                         "page": {"page": number, "size": size, "totalElements": len(items), "totalPages": pages,
                                  "hasNext": number < pages - 1, "hasPrevious": number > 0}}}


class ComparisonTest(unittest.TestCase):
    def setUp(self):
        season = TeamPageTest().season()
        season.games.append(rs.build_game(payload(7, B, C, True, list(range(1, 11)), 7000), OTHER, series("s7", B, C)))
        self.season = season

    def run_scope(self, hook=None, scope=rd.Scope(league=LEAGUE)):
        d = details(self.season)
        checker = rd.DetailChecker(d.hero_ids)
        api = FakeApi(d, hook)
        rd.seed_from_filters(api, d, checker)
        rd.check_scope(api, checker, d, scope, "Cup 1")
        return checker, api

    def test_a_matching_api_passes_every_area(self):
        checker, api = self.run_scope()
        self.assertEqual(mismatch_fields(checker), [])
        self.assertEqual(dict(checker.pages), {"heroes": 27, "players": 16, "teams": 3})
        self.assertEqual(api.requests, 1 + 3 + 2 * (27 + 16 + 3), "filters, tables, a page and a games list a row")
        for area in rd.AREAS[:-1]:
            self.assertGreater(checker.tallies[area].compared, 0, area)
        checker, _ = self.run_scope(scope=rd.Scope())
        self.assertEqual(mismatch_fields(checker), [])

    def test_changes_are_reported_in_their_area(self):
        def hook(path, params, status, body):
            data = (body or {}).get("data")
            if path == "/api/public/stats/heroes/h1":
                data["row"]["accountId"] = 1
                data["players"][0]["winRate"] = Decimal("1.00")
            if path == "/api/public/stats/teams/alpha":
                data["opponentPicks"].append(copy.deepcopy(data["opponentPicks"][-1]))
                data["opponentPicks"][-1]["hero"]["dotaHeroId"] = 9
                data["players"].reverse()
            if path == "/api/public/stats/players/" + replay_id("profile:100"):
                data["teams"][0]["firstPlayedAt"] = "2020-01-01T00:00:00Z"
            if path == "/api/public/games" and params.get("teamId") == replay_id(f"team:{B}"):
                data["page"]["totalElements"] += 1
            return status, body

        checker, _ = self.run_scope(hook)
        found = {area: mismatch_fields(checker, area) for area in rd.AREAS if mismatch_fields(checker, area)}
        self.assertEqual(found["hero row"], ["row fields"])
        self.assertEqual(found["hero players"], ["players[p100].winRate"])
        self.assertEqual(sorted(found["team opponents"]), ["opponentPicks order", "opponentPicks[9] is not expected"])
        self.assertEqual(found["team players"], ["players order"])
        self.assertEqual(found["player teams"], ["teams[Alpha].firstPlayedAt"])
        self.assertEqual(sorted(found["exit check"]), ["games totalElements", "row is the table item"])

    def test_a_wrong_key_does_not_open_the_page(self):
        def hook(path, _params, status, body):
            if path == "/api/public/stats/teams" and body:
                for item in body["data"]["items"]:
                    if item["slug"] == "beta":
                        item["slug"] = "beta-wrong"
            if path == "/api/public/stats/players" and body:
                body["data"]["items"] = body["data"]["items"][1:]
            return status, body

        checker, _ = self.run_scope(hook)
        found = mismatch_fields(checker, "exit check")
        self.assertEqual(sorted(found), ["page status", "players table row", "table row slug"])

    def test_errors_and_headers(self):
        d = details(self.season)
        checker = rd.DetailChecker(d.hero_ids)
        keys = {"heroes": "h1", "players": replay_id("profile:100"), "teams": "alpha"}
        untraced = rd.untraced_heroes(d.season)
        self.assertEqual(untraced, [26, 27, 28, 29, 30, 60])
        rd.check_errors(FakeApi(d), checker, d, keys, untraced)
        self.assertEqual(mismatch_fields(checker), [])
        statuses, codes, per_key = 8 + len(untraced), 3 + len(untraced), 3  # from after to, status, Cache-Control
        self.assertEqual(checker.tallies["errors"].compared, statuses + codes + per_key * len(keys))

        def lenient(path, _params, status, body):
            return (200, {"data": {}}) if path.endswith("/Bad_Slug") else (status, body)

        checker = rd.DetailChecker(d.hero_ids)
        rd.check_errors(FakeApi(d, lenient), checker, d, keys, [])
        self.assertEqual(mismatch_fields(checker), ["status", "status"])

    def test_samples_compare_pages_without_the_exit_check(self):
        d = details(self.season)
        checker = rd.DetailChecker(d.hero_ids)
        api = FakeApi(d)
        picks = rd.sample(rd.scope_data(d.season, rd.Scope(league=LEAGUE)))
        rd.check_samples(api, checker, d, picks, rd.sample_scopes(d.season, LEAGUE) + [
            ("unknown tournament", rd.Scope(league=0))])
        self.assertEqual(mismatch_fields(checker), [])
        self.assertEqual(api.requests, len(picks) * 3)
        self.assertEqual(checker.tallies["exit check"].compared, 0)

    def test_estimate_counts_tables_pages_games_and_samples(self):
        d = details(self.season)
        self.assertEqual(rd.estimate(d, [LEAGUE], unscoped=False),
                         19 + 3 + (27 + 16 + 3) + (27 + 16 + 3) + 5 * 2)


if __name__ == "__main__":
    unittest.main()

"""Unit tests for recompute_stats.py: python -I -m unittest discover -s tools/replay -p "test_*.py".

Tiny hand-built payloads; no network, no database, no cache.
"""

from __future__ import annotations

import copy
import math
import sys
import unittest
import urllib.error
from decimal import Decimal
from pathlib import Path
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parent))

import recompute_stats as rs  # noqa: E402

A, B, C = 111, 222, 333
LEAGUE = 1
ROSTER = {A: [100, 101, 102, 103, 104], B: [200, 201, 202, 203, 204], C: [300, 301, 302, 303, 304]}
TEAMS = {A: {"name": "Alpha", "tag": "A", "logoUrl": None, "slug": "alpha"},
         B: {"name": "Beta", "tag": "B", "logoUrl": "https://example.invalid/b.png", "slug": "beta"},
         C: {"name": "Gamma", "tag": None, "logoUrl": None, "slug": "gamma"}}
HEROES = [{"id": hero, "name": f"npc_dota_hero_h{hero}", "localized_name": f" Hero {hero} "}
          for hero in list(range(1, 21)) + [50, 51]]
# Safe, safe, mid, off, off; by net worth this is positions 1, 5, 2, 3, 4 at high confidence.
LANES = (1, 1, 2, 3, 3)

NET_WORTH = (20000, 6000, 17000, 14000, 8000)
STATS = {"kills": 2, "deaths": 1, "assists": 3, "last_hits": 100, "denies": 5, "gold_per_min": 500,
         "xp_per_min": 600, "hero_damage": 10000, "tower_damage": 1000, "hero_healing": 0, "level": 20}


def payload(match_id, radiant, dire, radiant_win, heroes, start, picks_bans=None, changes=None, version=22,
            duration=2000, patch=60):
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
            "start_time": start, "duration": duration, "patch": patch, "version": version, "players": players}
    if picks_bans is not None:
        game["picks_bans"] = picks_bans
    return game


def series(key, a, b, winner=None, score=None, best_of=3):
    return {"key": key, "team_ids": [a, b], "best_of": best_of, "winner_team_id": winner,
            "score": {str(team): value for team, value in (score or {}).items()},
            "games": [{"start_time": "2026-01-01T00:00:00+00:00"}]}


def draft(*entries):
    """(order, is_pick, team 0 Radiant or 1 Dire, hero)."""
    return [{"order": order, "is_pick": pick, "team": team, "hero_id": hero} for order, pick, team, hero in entries]


def season_of(*games, players=None):
    built, winners = [], {}
    for game, listed in games:
        result = rs.build_game(game, LEAGUE, listed)
        assert isinstance(result, rs.Game), result
        built.append(result)
        winners[(LEAGUE, listed["key"])] = rs.decided_winner(listed)
    names = {account: f"p{account}" for roster in ROSTER.values() for account in roster}
    return rs.Season(games=built, series_winner=winners, heroes=rs.hero_catalog(HEROES), teams=TEAMS,
                     players=names if players is None else players, tournaments={}, patch_names={}, skipped=[])


def filter_heroes(season):
    """/filters heroes as the API lists them: the heroes with counted rows, by name, each with a uuid."""
    fields = ("dotaHeroId", "name", "slug", "iconUrl")
    played = {row.hero for game in season.games for row in game.rows if row.hero in season.heroes}
    heroes = [{"id": f"uuid-{hero}", **{key: season.heroes[hero][key] for key in fields}} for hero in played]
    return sorted(heroes, key=lambda hero: rs.order_key(hero, "id", None))


def three_games():
    """g1 A beats B (A Radiant), g2 B beats A (B Radiant), g3 C beats A (A Radiant); hero 1 is A's carry in all."""
    g1 = payload(1, A, B, True, [1, 2, 3, 4, 5, 6, 7, 8, 9, 10], 1000,
                 picks_bans=draft((0, False, 0, 50), (1, False, 1, 51), (2, True, 0, 1), (3, False, 1, 999)),
                 changes={0: {"kills": 3, "deaths": 0, "assists": 4, "gold_per_min": None}})
    g2 = payload(2, B, A, True, [11, 12, 13, 14, 15, 1, 2, 3, 4, 16], 2000,
                 picks_bans=draft((0, False, 1, 50)), changes={128: {"kills": 1, "deaths": 2, "assists": 0}})
    g3 = payload(3, A, C, False, [1, 17, 18, 19, 20, 11, 12, 13, 14, 15], 3000)
    return season_of((g1, series("s1", A, B)), (g2, series("s2", A, B)), (g3, series("s3", A, C)))


class ApiFailureTest(unittest.TestCase):
    def test_unavailable_api_raises_a_recoverable_error(self):
        client = rs.Api("https://example.invalid", None)
        with patch("urllib.request.urlopen", side_effect=urllib.error.URLError("offline")):
            with self.assertRaisesRegex(rs.ApiError, "offline"):
                client.get("/example")
        self.assertEqual(client.requests, 1)


class ValueRules(unittest.TestCase):
    def test_scoped_season_keeps_catalogs_and_does_not_change_the_source(self):
        season = three_games()
        subset = season.games[1:]
        view = season.with_games(subset)
        self.assertIsInstance(view, rs.Season)
        self.assertIsNot(view, season)
        self.assertEqual(view.games, subset)
        self.assertEqual(len(season.games), 3)
        for key, value in vars(season).items():
            if key != "games":
                self.assertIs(getattr(view, key), value, key)

    def test_rounding_is_half_away_from_zero(self):
        self.assertEqual(rs.round2(Decimal("0.625")), Decimal("0.63"))
        self.assertEqual(rs.round2(Decimal("-0.625")), Decimal("-0.63"))
        self.assertEqual(rs.rate(1, 160), Decimal("0.63"))
        self.assertEqual(rs.rate(2, 3), Decimal("66.67"))
        self.assertEqual(rs.mean([1, 0, 0, 0, 0, 0, 0, 0]), Decimal("0.13"))

    def test_zero_denominators_and_missing_values_are_null(self):
        self.assertIsNone(rs.rate(0, 0))
        self.assertIsNone(rs.mean([None, None]))
        self.assertEqual(rs.mean([None, 3, 4]), Decimal("3.50"))
        self.assertIsNone(rs.kda([]))

    def test_names_follow_the_replay_and_hero_sync(self):
        self.assertEqual(rs.team_name_candidates("  Team \t Liquid ", 2163), ["Team Liquid", "Team Liquid (2163)"])
        self.assertEqual(rs.team_name_candidates("X", 5)[0], "Team X")
        self.assertEqual(rs.slugify("Équipe  Dota: World Cup 2026!"), "equipe-dota-world-cup-2026")
        hero = rs.hero_catalog([{"id": 21, "name": "npc_dota_hero_windrunner", "localized_name": "Windranger"}])[21]
        self.assertEqual((hero["name"], hero["slug"]), ("Windranger", "windrunner"))
        self.assertTrue(hero["iconUrl"].endswith("/heroes/icons/windrunner.png"))
        self.assertEqual(rs.ascii_lower("ÄBc"), "Äbc")

    def test_team_slugs_follow_replay_naming(self):
        self.assertEqual(rs.slug_candidates("Team Liquid", "team-2163"), ["team-liquid", "team-liquid-team-2163"])
        self.assertEqual(rs.slug_candidates("!!!", "team-7"), ["team-7"])
        self.assertEqual(len(rs.slug_candidates("x" * 80, "team-123")[1]), 80)
        slugs = rs.team_slugs({1: "Team Spirit", 2: "Team-Spirit", 3: rs.OneOf("LGD", "LGD (3)"), 4: "Liquid"})
        self.assertEqual(slugs[1], rs.OneOf("team-spirit", "team-spirit-team-1"))
        self.assertEqual(slugs[2], rs.OneOf("team-spirit", "team-spirit-team-2"))
        self.assertEqual(slugs[3], rs.OneOf("lgd", "lgd-team-3", "lgd-3", "lgd-3-team-3"))
        self.assertEqual(slugs[4], "liquid")
        manifest = {"events": [{"starts_at": "2026-01-01", "teams": [
            {"opendota_team_id": 5, "name": " Équipe  One ", "tag": "E1", "logo_url": " "},
            {"opendota_team_id": 6, "name": "Equipe One", "tag": None, "logo_url": None}]}]}
        info = rs.team_info(manifest)
        self.assertEqual((info[5]["name"], info[5]["logoUrl"]), ("Équipe One", None))
        self.assertEqual(info[6]["slug"], rs.OneOf("equipe-one", "equipe-one-team-6"), "first slugs collide")

    def test_series_winner_needs_the_majority(self):
        self.assertEqual(rs.decided_winner(series("s", A, B, winner=A, score={A: 2, B: 1})), A)
        self.assertIsNone(rs.decided_winner(series("s", A, B, winner=A, score={A: 1})))
        self.assertIsNone(rs.decided_winner(series("s", A, B, score={A: 1, B: 1}, best_of=2)))

    def test_sides_come_from_the_payload_team_ids(self):
        self.assertEqual(rs.game_sides({"radiant_team_id": B, "dire_team_id": None}, [A, B]), (B, A))
        self.assertIsNone(rs.game_sides({"radiant_team_id": C, "dire_team_id": A}, [A, B]))
        game = payload(9, A, B, None, list(range(1, 11)), 1)
        self.assertEqual(rs.build_game(game, LEAGUE, series("s", A, B)), "no known winner")

    def test_only_a_loopback_api_is_accepted(self):
        for base in ("http://127.0.0.1:8080", "http://localhost:8080", "http://[::1]:8080", "http://127.0.0.2"):
            self.assertTrue(rs.api_is_local(base), base)
        for base in ("http://10.0.0.5:8080", "https://example.com", "http://localhost.example.com"):
            self.assertFalse(rs.api_is_local(base), base)


class HeroTableTest(unittest.TestCase):
    def setUp(self):
        self.season = three_games()

    def test_win_rate_side_split_and_pick_rate(self):
        rows, scope = rs.expected_heroes(self.season, rs.Filters())
        self.assertEqual(scope, {"games": 3, "gamesWithDraft": 2})
        hero = rows[1]
        self.assertEqual((hero["games"], hero["wins"], hero["losses"], hero["winRate"]), (3, 1, 2, Decimal("33.33")))
        self.assertEqual((hero["radiantGames"], hero["radiantWinRate"]), (2, Decimal("50.00")))
        self.assertEqual((hero["direGames"], hero["direWinRate"]), (1, Decimal("0.00")))
        self.assertEqual(hero["pickRate"], Decimal("100.00"))
        self.assertEqual((rows[6]["radiantGames"], rows[6]["radiantWinRate"]), (0, None))
        self.assertEqual((hero["name"], hero["slug"]), ("Hero 1", "h1"))

    def test_kda_uses_sums_and_averages_skip_missing_values(self):
        hero = rs.expected_heroes(self.season, rs.Filters())[0][1]
        self.assertEqual(hero["kda"], Decimal("4.33"))  # (6 + 7) / 3
        self.assertEqual((hero["avgKills"], hero["avgDeaths"], hero["avgAssists"]),
                         (Decimal("2.00"), Decimal("1.00"), Decimal("2.33")))
        self.assertEqual(hero["avgGpm"], Decimal("500.00"))  # the missing GPM is skipped, not zero

    def test_bans_and_contest_without_a_team(self):
        rows, _ = rs.expected_heroes(self.season, rs.Filters())
        self.assertEqual((rows[50]["bans"], rows[50]["banRate"], rows[50]["contestRate"]),
                         (2, Decimal("100.00"), Decimal("100.00")))
        self.assertEqual((rows[51]["bans"], rows[51]["banRate"]), (1, Decimal("50.00")))
        self.assertEqual((rows[1]["bans"], rows[1]["banRate"], rows[1]["contestRate"]),
                         (0, Decimal("0.00"), Decimal("50.00")))  # the draft pick counts, the player rows do not
        self.assertEqual(rows[11]["contestRate"], Decimal("0.00"))
        self.assertNotIn(999, rows, "a draft hero outside the catalog is ignored")

    def test_ban_only_hero_has_null_rates_and_averages(self):
        hero = rs.expected_heroes(self.season, rs.Filters())[0][50]
        self.assertEqual((hero["games"], hero["wins"], hero["pickRate"]), (0, 0, Decimal("0.00")))
        for field in ("winRate", "radiantWinRate", "direWinRate", "kda", "avgKills", "avgNetWorth"):
            self.assertIsNone(hero[field], field)
        self.assertNotIn(50, rs.expected_heroes(self.season, rs.Filters(min_games=1))[0])

    def test_bans_and_contest_with_a_team_count_only_its_side(self):
        rows, scope = rs.expected_heroes(self.season, rs.Filters(team=B))
        self.assertEqual(scope, {"games": 2, "gamesWithDraft": 2})
        self.assertNotIn(50, rows, "banned by the other side only")
        self.assertNotIn(1, rows, "picked by the other team only")
        self.assertEqual((rows[51]["bans"], rows[51]["banRate"], rows[51]["contestRate"], rows[51]["games"]),
                         (1, Decimal("50.00"), Decimal("50.00"), 0))
        self.assertEqual((rows[11]["games"], rows[11]["wins"], rows[11]["pickRate"]), (1, 1, Decimal("50.00")))

    def test_position_filter_nulls_bans_and_keeps_the_scope(self):
        rows, scope = rs.expected_heroes(self.season, rs.Filters(position=1))
        self.assertEqual(scope["games"], 3)
        self.assertEqual(sorted(rows), [1, 6, 11])
        self.assertEqual(rows[11]["pickRate"], Decimal("66.67"))
        self.assertEqual((rows[1]["bans"], rows[1]["banRate"], rows[1]["contestRate"]), (None, None, None))

    def test_low_confidence_positions_do_not_count(self):
        conflict = {0: {"lane_role": 2}, 1: {"lane_role": 2}, 2: {"lane_role": 1}}
        season = season_of((payload(1, A, B, True, list(range(1, 11)), 1, changes=conflict), series("s", A, B)))
        self.assertEqual(sorted(rs.expected_heroes(season, rs.Filters(position=1))[0]), [6])

    def test_unparsed_game_has_no_draft_and_no_positions(self):
        game = payload(1, A, B, True, list(range(1, 11)), 1, picks_bans=draft((0, False, 0, 50)), version=None)
        season = season_of((game, series("s", A, B)))
        rows, scope = rs.expected_heroes(season, rs.Filters())
        self.assertEqual(scope, {"games": 1, "gamesWithDraft": 0})
        self.assertNotIn(50, rows)
        self.assertIsNone(rows[1]["banRate"])
        self.assertEqual(rs.expected_heroes(season, rs.Filters(position=1))[0], {})


class PlayerTableTest(unittest.TestCase):
    def test_rows_and_most_played_position_tie_goes_to_the_lower_number(self):
        swap = {0: {"account_id": 103}, 3: {"account_id": 100}}
        g1 = payload(1, A, B, True, list(range(1, 11)), 1000)
        g2 = payload(2, A, B, False, list(range(1, 11)), 2000, changes=swap)
        rows, _ = rs.expected_players(season_of((g1, series("s1", A, B)), (g2, series("s2", A, B))), rs.Filters())
        player = rows[rs.replay_id("profile:100")]
        self.assertEqual((player["games"], player["wins"], player["winRate"]), (2, 1, Decimal("50.00")))
        self.assertEqual(player["mostPlayedPosition"], 1)  # positions 1 and 3 once each
        self.assertEqual((player["name"], player["teamName"], player["teamId"]), ("p100", "Alpha", rs.replay_id(f"team:{A}")))
        self.assertEqual(player["teamSlug"], "alpha", "the slug of its teamId")
        g3 = payload(3, A, B, True, list(range(1, 11)), 3000, changes=swap)
        rows, _ = rs.expected_players(season_of((g1, series("s1", A, B)), (g2, series("s2", A, B)),
                                                (g3, series("s3", A, B))), rs.Filters())
        self.assertEqual(rows[rs.replay_id("profile:100")]["mostPlayedPosition"], 3)

    def test_player_team_ties_go_to_the_team_of_the_latest_game(self):
        for_a = payload(1, A, B, True, list(range(1, 11)), 1000)
        for_c = payload(2, C, B, True, list(range(1, 11)), 5000, changes={0: {"account_id": 100}})
        rows, _ = rs.expected_players(season_of((for_a, series("s1", A, B)), (for_c, series("s2", C, B))),
                                      rs.Filters())
        self.assertEqual(rows[rs.replay_id("profile:100")]["teamName"], "Gamma")
        for_c["start_time"] = 500
        rows, _ = rs.expected_players(season_of((for_a, series("s1", A, B)), (for_c, series("s2", C, B))),
                                      rs.Filters())
        self.assertEqual(rows[rs.replay_id("profile:100")]["teamName"], "Alpha")

    def test_unlinked_rows_are_left_out_and_the_team_filter_keeps_its_rows(self):
        game = payload(1, A, B, True, list(range(1, 11)), 1, changes={0: {"account_id": None}})
        names = {account: f"p{account}" for account in ROSTER[A] + ROSTER[B] if account != 201}
        season = season_of((game, series("s", A, B)), players=names)
        rows, _ = rs.expected_players(season, rs.Filters())
        self.assertEqual(len(rows), 8)
        self.assertNotIn(rs.replay_id("profile:201"), rows)
        rows, scope = rs.expected_players(season, rs.Filters(team=B))
        self.assertEqual(sorted(row["name"] for row in rows.values()), ["p200", "p202", "p203", "p204"])
        self.assertEqual(scope["games"], 1)


class TeamTableTest(unittest.TestCase):
    def test_only_complete_games_count_for_teams(self):
        full = payload(1, A, B, True, list(range(1, 11)), 1000)
        nine = payload(2, A, B, False, list(range(1, 11)), 2000, changes={4: None})
        season = season_of((full, series("s1", A, B)), (nine, series("s2", A, B)))
        rows, scope = rs.expected_teams(season, rs.Filters())
        self.assertEqual(scope, {"games": 2, "gamesWithDraft": 0})
        alpha = rows[rs.replay_id(f"team:{A}")]
        self.assertEqual((alpha["games"], alpha["wins"], alpha["series"]), (1, 1, 1))
        self.assertEqual((alpha["slug"], sorted(alpha)), ("alpha", sorted(rs.TEAM_FIELDS)))
        self.assertEqual(rs.expected_heroes(season, rs.Filters())[0][1]["games"], 2, "heroes keep the partial game")

    def test_series_are_counted_from_the_manifest(self):
        season = season_of(
            (payload(1, A, B, True, list(range(1, 11)), 1), series("won", A, B, winner=A, score={A: 2, B: 0})),
            (payload(2, B, A, True, list(range(1, 11)), 2), series("draw", A, B, score={A: 1, B: 1}, best_of=2)),
            (payload(3, A, B, False, list(range(1, 11)), 3), series("open", A, B, winner=B, score={B: 1})))
        rows, _ = rs.expected_teams(season, rs.Filters())
        alpha, beta = rows[rs.replay_id(f"team:{A}")], rows[rs.replay_id(f"team:{B}")]
        self.assertEqual((alpha["series"], alpha["seriesWins"], alpha["seriesLosses"]), (3, 1, 0))
        self.assertEqual((beta["series"], beta["seriesWins"], beta["seriesLosses"]), (3, 0, 1))
        only_beta, _ = rs.expected_teams(season, rs.Filters(team=B))
        self.assertEqual(list(only_beta), [rs.replay_id(f"team:{B}")])

    def test_team_values_are_per_game_sums_averaged_over_games(self):
        g1 = payload(1, A, B, True, list(range(1, 11)), 1, duration=2000, changes={1: {"gold_per_min": None}})
        g2 = payload(2, A, B, False, list(range(1, 11)), 2, duration=2601, changes={0: {"kills": 7}})
        rows, _ = rs.expected_teams(season_of((g1, series("s1", A, B)), (g2, series("s2", A, B))), rs.Filters())
        alpha = rows[rs.replay_id(f"team:{A}")]
        self.assertEqual(alpha["avgKills"], Decimal("12.50"))  # (10 + 15) / 2
        self.assertEqual(alpha["avgGpm"], Decimal("2250.00"))  # (2000 + 2500) / 2, the missing GPM skipped
        self.assertEqual((alpha["avgDurationSeconds"], alpha["avgDurationWinsSeconds"],
                          alpha["avgDurationLossesSeconds"]), (Decimal("2300.50"), Decimal("2000.00"), Decimal("2601.00")))
        only_wins, _ = rs.expected_teams(season_of((g1, series("s1", A, B))), rs.Filters())
        self.assertIsNone(only_wins[rs.replay_id(f"team:{A}")]["avgDurationLossesSeconds"])


class FakeApi:
    """Serves one prepared table, paged like the contract says."""

    def __init__(self, items: list[dict], scope: dict):
        self.items, self.scope = items, scope

    def get(self, _path, params=None):
        page, size = params["page"], params["size"]
        total = len(self.items)
        pages = math.ceil(total / size)
        return {"items": copy.deepcopy(self.items[page * size:(page + 1) * size]),
                "page": {"page": page, "size": size, "totalElements": total, "totalPages": pages,
                         "hasNext": page < pages - 1, "hasPrevious": page > 0},
                "scope": dict(self.scope), "sort": "games", "direction": "desc"}


class FiltersApi:
    def __init__(self, data):
        self.data = data

    def get(self, path):
        if path != "/api/public/stats/filters":
            raise AssertionError(f"Unexpected filters path: {path}")
        return copy.deepcopy(self.data)


class ChecksTest(unittest.TestCase):
    def api_for(self, season, table, filters=rs.Filters()):
        rows, scope = rs.EXPECTED[table](season, filters)
        id_field = rs.TABLES[table][1]
        items = [dict(row, heroId=f"uuid-{row['dotaHeroId']}") if table == "heroes" else dict(row)
                 for row in rows.values()]
        return FakeApi(sorted(items, key=lambda item: rs.order_key(item, id_field, "games")), scope)

    def test_matching_tables_pass_and_a_changed_value_is_reported(self):
        season = three_games()
        for table in ("heroes", "players", "teams"):
            tally = rs.Tally()
            rs.compare_table(self.api_for(season, table), tally, season, table, "default", rs.Filters(), {},
                             check_second_page=True)
            self.assertEqual(tally.mismatches, [], table)
        api = self.api_for(season, "heroes")
        api.items[0]["winRate"] = Decimal("1.00")
        api.items[1]["accountId"] = 1
        tally = rs.Tally()
        rs.compare_table(api, tally, season, "heroes", "default", rs.Filters(), {})
        self.assertEqual(sorted(m["field"] for m in tally.mismatches), ["row fields", "winRate"])

    def test_missing_rows_and_paging_are_reported(self):
        season = three_games()
        api = self.api_for(season, "heroes")
        del api.items[3]
        tally = rs.Tally()
        rs.compare_table(api, tally, season, "heroes", "default", rs.Filters(), {})
        self.assertIn("row", [m["field"] for m in tally.mismatches])
        self.assertIn("page 0 totalElements", [m["field"] for m in tally.mismatches])

    def test_hero_id_must_stay_the_same(self):
        season = three_games()
        hero_ids = {}
        rs.compare_table(self.api_for(season, "heroes"), rs.Tally(), season, "heroes", "a", rs.Filters(), hero_ids)
        api = self.api_for(season, "heroes")
        api.items[0]["heroId"] = "another"
        tally = rs.Tally()
        rs.compare_table(api, tally, season, "heroes", "b", rs.Filters(), hero_ids)
        self.assertEqual([m["field"] for m in tally.mismatches], ["heroId"])

    def test_order_is_games_then_lower_name_then_name_then_id(self):
        def items(*rows):
            return [{"games": games, "name": name, "teamId": team_id} for games, name, team_id in rows]

        for good in (items((5, "alpha", "2"), (5, "Beta", "1"), (4, "Aa", "3")),
                     items((5, "Ab", "9"), (5, "ab", "1"), (5, "ab", "2"))):
            tally = rs.Tally()
            rs.check_order(tally, "t", good, "teamId", "games")
            self.assertEqual(tally.mismatches, [])
        for bad in (items((4, "a", "1"), (5, "b", "2")), items((5, "Beta", "1"), (5, "alpha", "2")),
                    items((5, "ab", "2"), (5, "ab", "1"))):
            tally = rs.Tally()
            rs.check_order(tally, "t", bad, "teamId", "games")
            self.assertEqual(len(tally.mismatches), 1, bad)
        tally = rs.Tally()
        rs.check_order(tally, "t", items((5, "Émile", "1"), (5, "Zed", "2")), "teamId", "games")
        self.assertEqual((tally.mismatches, len(tally.notes)), ([], 1))

    def test_pages_are_checked_against_the_total(self):
        pages = [FakeApi([{}] * 250, {}).get("", {"page": page, "size": 200}) for page in (0, 1)]
        tally = rs.Tally()
        rs.check_pages(tally, "t", pages, 250, 200)
        self.assertEqual(tally.mismatches, [])
        pages[0]["page"]["hasNext"] = False
        rs.check_pages(tally, "t", pages, 250, 200)
        self.assertEqual([m["field"] for m in tally.mismatches], ["page 0 hasNext"])

    def test_an_empty_result_may_report_zero_or_one_page(self):
        for total_pages in (0, 1):
            tally = rs.Tally()
            page = {"page": 0, "size": 200, "totalElements": 0, "totalPages": total_pages, "hasNext": False,
                    "hasPrevious": False}
            rs.check_pages(tally, "t", [{"items": [], "page": page}], 0, 200)
            self.assertEqual(tally.mismatches, [])

    def test_every_tournament_gets_the_filter_combinations(self):
        season = three_games()
        season.tournaments = {LEAGUE: {"title": "Cup"}}
        labels = [(label, tables) for label, tables, _, _ in rs.tournament_plan(season)]
        self.assertIn(("Cup", rs.EVERY), labels)
        self.assertIn(("Cup | patchId=60", rs.EVERY), labels)
        self.assertIn(("Cup | position=5", ("heroes", "players")), labels)
        self.assertEqual([label for label, _ in labels if "team" in label], ["Cup | team Alpha", "Cup | team Beta"])
        self.assertTrue(all(filters.league == LEAGUE for _, _, filters, _ in rs.tournament_plan(season)))

    def test_filters_need_the_season_and_allow_other_entries_unless_exact(self):
        season = three_games()
        season.tournaments = {LEAGUE: {"id": "t-1", "slug": "cup", "title": "Cup", "status": "finished",
                                       "startsAt": rs.parse_time("2026-05-01T10:00:00Z")}}
        season.patch_names = {60: "7.41"}
        teams = sorted(({"id": rs.replay_id(f"team:{team}"), **TEAMS[team]} for team in (A, B, C)),
                       key=lambda team: team["name"])
        data = {"tournaments": [{"id": "other", "slug": "x", "title": "Test", "status": "finished",
                                 "startsAt": "2026-12-01T00:00:00Z"},
                                {"id": "t-1", "slug": "cup", "title": "Cup", "status": "finished",
                                 "startsAt": "2026-05-01T10:00:00Z"}],
                "patches": [{"id": 60, "name": "7.41"}], "teams": teams, "heroes": filter_heroes(season)}

        tally = rs.Tally()
        rs.compare_filters(FiltersApi(data), tally, season, exact=False)
        self.assertEqual(tally.mismatches, [])
        tally = rs.Tally()
        rs.compare_filters(FiltersApi(data), tally, season, exact=True)
        self.assertEqual([m["field"] for m in tally.mismatches], ["tournament 'Test' is not in the season"])
        data["teams"][0]["tag"] = "changed"
        tally = rs.Tally()
        rs.compare_filters(FiltersApi(data), tally, season, exact=False)
        self.assertEqual([m["field"] for m in tally.mismatches], ["tag"])
        data["teams"][0]["tag"] = TEAMS[A]["tag"]
        data["teams"][1]["slug"] = "wrong"
        del data["teams"][2]["slug"]
        data["teams"][2]["captainId"] = "x"
        tally = rs.Tally()
        rs.compare_filters(FiltersApi(data), tally, season, exact=False)
        self.assertEqual(sorted(m["field"] for m in tally.mismatches), ["fields", "slug", "slug"])

    def test_filter_heroes_are_the_played_heroes_by_name_with_the_table_ids(self):
        season = three_games()
        season.tournaments = {LEAGUE: {"id": "t-1", "slug": "cup", "title": "Cup", "status": "finished",
                                       "startsAt": rs.parse_time("2026-05-01T10:00:00Z")}}
        season.patch_names = {60: "7.41"}
        heroes = filter_heroes(season)
        self.assertEqual(sorted(hero["dotaHeroId"] for hero in heroes), list(range(1, 21)), "banned-only 50, 51 out")
        data = {"tournaments": [{"id": "t-1", "slug": "cup", "title": "Cup", "status": "finished",
                                 "startsAt": "2026-05-01T10:00:00Z"}],
                "patches": [{"id": 60, "name": "7.41"}],
                "teams": sorted(({"id": rs.replay_id(f"team:{team}"), **TEAMS[team]} for team in (A, B, C)),
                                key=lambda team: team["name"]),
                "heroes": heroes}

        def mismatches(exact=False, hero_ids=None):
            tally = rs.Tally()
            rs.compare_filters(FiltersApi(data), tally, season, exact=exact, hero_ids=hero_ids)
            return [m["field"] for m in tally.mismatches]

        self.assertEqual(mismatches(exact=True, hero_ids={1: "uuid-1"}), [])
        self.assertEqual(mismatches(hero_ids={1: "another"}), ["id"])
        heroes.append({"id": "uuid-99", "dotaHeroId": 99, "name": "Zz Test", "slug": "zz", "iconUrl": None})
        self.assertEqual(mismatches(), [], "a hero of a game outside the season is allowed unless exact")
        self.assertEqual(mismatches(exact=True), ["hero 'Zz Test' is not in the season"])
        heroes.pop()
        heroes.reverse()
        self.assertEqual(mismatches(), ["order"])
        heroes.reverse()
        heroes[0]["slug"] = "changed"
        del heroes[1]
        self.assertEqual(mismatches(), ["slug", "hero"])

    def test_one_of_accepts_any_candidate(self):
        tally = rs.Tally()
        tally.check("t", "name", rs.OneOf("LGD Gaming", "LGD Gaming (15)"), "LGD Gaming (15)")
        tally.check("t", "name", rs.OneOf("LGD Gaming", "LGD Gaming (15)"), "LGD")
        self.assertEqual((tally.compared, len(tally.mismatches)), (2, 1))


if __name__ == "__main__":
    unittest.main()

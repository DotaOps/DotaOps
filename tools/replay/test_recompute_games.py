"""Unit tests for recompute_games.py: python -I -m unittest discover -s tools/replay -p "test_*.py".

Tiny hand-built payloads and a fake client; no network, no database, no cache.
"""

from __future__ import annotations

import copy
import json
import math
import sys
import tempfile
import unittest
from collections import Counter
from datetime import datetime, timezone
from decimal import Decimal
from pathlib import Path
from types import SimpleNamespace

sys.path.insert(0, str(Path(__file__).resolve().parent))

import recompute_advanced as ra  # noqa: E402
import recompute_games as rg  # noqa: E402
import recompute_stats as rs  # noqa: E402

A, B = 111, 222
LEAGUE = 1
ROSTER = {A: [100, 101, 102, 103, 104], B: [200, 201, 202, 203, 204]}
HEROES = [{"id": hero, "name": f"npc_dota_hero_h{hero}", "localized_name": f"Hero {hero}"} for hero in range(1, 21)]
# Radiant: two in the bottom lane, mid, two on top; Dire mirrored (its safe lane is the top lane).
LANE = (1, 1, 2, 3, 3, 3, 3, 2, 1, 1)
ROLE = (1, 1, 2, 3, 3, 1, 1, 2, 3, 3)
NET_WORTH = (20000, 6000, 17000, 14000, 8000)
CONSTANTS = {
    "items": {"blink": {"dname": "Blink Dagger", "cost": 2250,
                        "img": "/apps/dota2/images/dota_react/items/blink.png?t=1"},
              "tango": {"dname": " Tango ", "cost": 90, "img": "https://elsewhere.example/tango.png"},
              "recipe_x": {"cost": "free"}},
    "item_ids": {"1": "blink", "44": "tango", "45": "tango", "46": "recipe_x", "0": "nothing", "47": "Bad Key"},
    "abilities": {"h1_q": {"dname": "Q", "img": "/apps/dota2/images/dota_react/abilities/h1_q.png"},
                  "special_bonus_x": {"dname": "+10 Damage"}},
    "ability_ids": {"5000": "h1_q", "6000": "special_bonus_x"},
    "patch": [{"id": 60, "name": "7.41"}, {"id": 61, "name": "7.41"}, {"id": 62, "name": "7.42"}],
}
# A small model in the model file's shape (contract section 20); never the real file.
MODEL = {"modelVersion": "wp-test-1", "modelType": "logistic_regression", "target": "radiant_win", "bias": -0.2,
         "features": [{"name": "gold_lead", "weight": 1.0}, {"name": "xp_lead", "weight": 0.5},
                      {"name": "minute", "weight": 0.1}, {"name": "gold_lead_x_minute", "weight": 0.2},
                      {"name": "xp_lead_x_minute", "weight": 0.0}, {"name": "tower_lead", "weight": 0.3},
                      {"name": "barracks_lead", "weight": 0.4}, {"name": "aegis", "weight": 0.6}],
         "training": {}, "validation": {}}


def player(index, hero, account, gold10=2000, **change):
    slot = index if index < 5 else 128 + index - 5
    return {"player_slot": slot, "hero_id": hero, "account_id": account, "kills": 2, "deaths": 1, "assists": 3,
            "last_hits": 50, "denies": 5, "gold_per_min": 500, "xp_per_min": 600, "net_worth": NET_WORTH[index % 5],
            "hero_damage": 10000, "tower_damage": 1000, "hero_healing": 0, "level": 20, "lane": LANE[index],
            "lane_role": ROLE[index], "is_roaming": False,
            "gold_t": [minute * gold10 // 10 for minute in range(12)], "xp_t": [minute * 300 for minute in range(12)],
            "lh_t": [minute * 4 for minute in range(12)], "dn_t": [minute // 2 for minute in range(12)],
            "kills_log": [], "purchase_log": [{"time": 300, "key": "blink"}, {"time": -90, "key": "tango"}],
            "ability_upgrades_arr": [5000, 6000, 7000], "item_0": 1, "item_neutral": 0, **change}


def payload(match_id, radiant_win=True, version=22, changes=None, heroes=range(1, 11), start=1_000_000, **extra):
    """Ten players: Alpha (A) on Radiant, Beta (B) on Dire. changes[index] updates a player; None drops it."""
    players = []
    for index, hero in enumerate(heroes):
        change = (changes or {}).get(index, {})
        if change is not None:
            players.append(player(index, hero, ROSTER[A if index < 5 else B][index % 5], **change))
    return {"match_id": match_id, "radiant_team_id": A, "dire_team_id": B, "radiant_win": radiant_win,
            "start_time": start, "duration": 2000, "patch": 60, "version": version, "radiant_score": 30,
            "dire_score": 20, "first_blood_time": 90, "players": players, **extra}


def series(key, match_ids, start="2026-01-01T00:00:00+00:00"):
    return {"key": key, "team_ids": [A, B], "best_of": 3, "winner_team_id": None, "score": {}, "stage": "Playoffs",
            "round_number": 2, "round_name": "Semifinal",
            "games": [{"match_id": match_id, "game_number": number, "start_time": start}
                      for number, match_id in enumerate(match_ids, start=1)]}


def manifest(*listed):
    return {"events": [{"league_id": LEAGUE, "name": "Cup", "starts_at": "2026-01-01T00:00:00+00:00",
                        "teams": [{"opendota_team_id": A, "name": "Alpha", "tag": "A", "logo_url": None},
                                  {"opendota_team_id": B, "name": "Beta", "tag": "B", "logo_url": None}],
                        "series": list(listed),
                        "rosters": {str(team): [{"account_id": account} for account in accounts]
                                    for team, accounts in ROSTER.items()}}],
            "players": {str(account): f"p{account}" for accounts in ROSTER.values() for account in accounts}}


def context(listed_manifest, payloads, model=None):
    games = []
    for event in listed_manifest["events"]:
        for listed in event["series"]:
            for game in listed["games"]:
                built = rs.build_game(payloads[game["match_id"]], LEAGUE, listed)
                if isinstance(built, rs.Game):
                    games.append(built)
    season = rs.Season(games=games, series_winner={}, heroes=rs.hero_catalog(HEROES),
                       teams=rs.team_info(listed_manifest), players=rs.player_names(listed_manifest),
                       tournaments={LEAGUE: {"id": rs.replay_id(f"tournament:{LEAGUE}"), "slug": "cup",
                                             "title": "Cup", "startsAt": None, "status": "finished"}},
                       patch_names={}, skipped=[])
    return rg.build_context(listed_manifest, season, payloads.__getitem__, CONSTANTS, HEROES, model)


def page_of(payloads, match_id, listed_manifest=None):
    listed_manifest = listed_manifest or manifest(series("s1", list(payloads)))
    ctx = context(listed_manifest, payloads)
    return ctx, rg.expected_page(ctx, ctx.games[match_id], payloads[match_id])


def jsonify(value):
    """An expected value as the API would send it (first candidate of a OneOf, a uuid per hero)."""
    if isinstance(value, rg.HeroId):
        return f"00000000-0000-3000-8000-{value.dota_hero_id:012d}"
    if isinstance(value, rs.OneOf):
        return jsonify(value.options[0])
    if isinstance(value, rg.Skip):
        return None
    if isinstance(value, rg.WinLine):
        return jsonify(value.line)
    if isinstance(value, datetime):
        return value.strftime("%Y-%m-%dT%H:%M:%SZ")
    if isinstance(value, dict):
        return {key: jsonify(item) for key, item in value.items()}
    if isinstance(value, list):
        return [jsonify(item) for item in value]
    return value


def by_slot(page):
    return {player_entry["slot"]: player_entry for player_entry in page["players"]}


def mismatch_fields(checker):
    return [m["field"] for tally in checker.tallies.values() for m in tally.mismatches]


class LaneCardsTest(unittest.TestCase):
    @staticmethod
    def p(slot, lane, gold, xp=1000, roaming=False):
        return {"slot": slot, "lane": lane, "is_roaming": roaming, "gold_10": gold, "xp_10": xp}

    def test_two_against_two_even_and_won(self):
        cards = rg.lane_cards([self.p(0, 1, 2000), self.p(1, 1, 1500), self.p(131, 1, 2000), self.p(132, 1, 1600),
                               self.p(3, 3, 3000), self.p(4, 3, 2000), self.p(128, 3, 2000), self.p(129, 3, 1500)])
        top, bot = cards["lanes"]
        self.assertEqual((top["lane"], bot["lane"]), ("TOP", "BOT"), "listed top, mid, bot; only lanes with players")
        self.assertEqual((bot["radiantSlots"], bot["direSlots"]), ([0, 1], [131, 132]))
        self.assertEqual((bot["radiantGold10"], bot["direGold10"], bot["goldDiff10"]), (3500, 3600, -100))
        self.assertEqual((bot["xpDiff10"], bot["verdict"]), (0, "EVEN"))
        self.assertEqual((top["goldDiff10"], top["verdict"]), (1500, "RADIANT"))
        self.assertEqual(cards["unlaned"], [])

    def test_threshold_is_500_per_player_and_strictly_below_is_even(self):
        def verdict(radiant, dire):
            return rg.lane_cards([self.p(2, 2, radiant), self.p(130, 2, dire)])["lanes"][0]["verdict"]

        self.assertEqual(verdict(2499, 2000), "EVEN")
        self.assertEqual(verdict(2500, 2000), "RADIANT")
        self.assertEqual(verdict(2000, 2500), "DIRE")
        self.assertEqual(rg.lane_verdict(2, 2, -999), "EVEN")
        self.assertEqual(rg.lane_verdict(2, 2, -1000), "DIRE")

    def test_uneven_lane_has_sums_but_no_verdict(self):
        bot = rg.lane_cards([self.p(0, 1, 2000), self.p(131, 1, 900), self.p(132, 1, 900)])["lanes"][0]
        self.assertEqual((bot["radiantGold10"], bot["direGold10"], bot["goldDiff10"]), (2000, 1800, 200))
        self.assertIsNone(bot["verdict"])

    def test_missing_gold_gives_no_sum_no_difference_and_no_verdict(self):
        top = rg.lane_cards([self.p(3, 3, None, xp=500), self.p(4, 3, 1000, xp=600), self.p(128, 3, 1000),
                             self.p(129, 3, 1000)])["lanes"][0]
        self.assertEqual((top["radiantGold10"], top["direGold10"], top["goldDiff10"], top["verdict"]),
                         (None, 2000, None, None))
        self.assertEqual((top["radiantXp10"], top["direXp10"], top["xpDiff10"]), (1100, 2000, -900))

    def test_roamer_jungle_and_no_lane_are_unlaned_and_a_one_sided_lane_has_no_verdict(self):
        cards = rg.lane_cards([self.p(0, 1, 2000), self.p(1, 1, 500, roaming=True), self.p(2, 4, 900),
                               self.p(130, 5, 900), self.p(132, None, 800), self.p(131, 2, 2500)])
        self.assertEqual(cards["unlaned"], [1, 2, 130, 132])
        mid, bot = cards["lanes"]
        self.assertEqual((mid["lane"], mid["radiantSlots"], mid["radiantGold10"], mid["direGold10"]),
                         ("MID", [], None, 2500))
        self.assertEqual((mid["goldDiff10"], mid["verdict"]), (None, None))
        self.assertEqual((bot["radiantSlots"], bot["direSlots"], bot["verdict"]), ([0], [], None))


class PlayerLaningTest(unittest.TestCase):
    def test_kills_and_deaths_before_ten_minutes(self):
        log = [{"time": -30, "key": "npc_dota_hero_h6"}, {"time": 599, "key": "npc_dota_hero_h7"},
               {"time": 600, "key": "npc_dota_hero_h8"}, {"time": 100, "key": "npc_dota_hero_h2"},
               {"time": 50, "key": "npc_dota_lone_druid_bear"}]
        payloads = {1: payload(1, changes={0: {"kills_log": log}})}
        players = by_slot(page_of(payloads, 1)[1])
        self.assertEqual(players[0]["laning"]["kills10"], 3, "time below 600, a deny counts, the bear does not")
        self.assertEqual([players[slot]["laning"]["deaths10"] for slot in (1, 128, 129, 130)], [1, 1, 1, 0])
        self.assertEqual(players[131]["laning"]["kills10"], 0)

    def test_partial_game_has_null_kills_build_timeline_and_laning(self):
        payloads = {1: payload(1, version=None, changes={0: {"kills_log": [{"time": 1, "key": "npc_dota_hero_h6"}]}})}
        page = page_of(payloads, 1)[1]
        self.assertEqual((page["state"], page["parsed"], page["timeline"], page["laning"]),
                         ("PARTIAL", False, None, None))
        self.assertEqual((page["draft"], page["objectives"], page["firstBloodSeconds"]), ([], [], None))
        first = page["players"][0]
        self.assertEqual((first["build"], first["laning"]["kills10"], first["laning"]["gold5"]), (None, None, None))
        self.assertEqual((first["position"], first["vision"]["stunSeconds"], first["laning"]["gold10VsHeroAvg"]),
                         (None, None, None))
        self.assertIsNone(first["laning"]["heroAvgGold10"], "checked, and null: the hero has no parsed row here")
        self.assertEqual(first["kills"], 2, "the scoreboard stays")

    def test_gold5_needs_a_sixth_entry_of_a_valid_series(self):
        payloads = {1: payload(1, changes={1: {"gold_t": [0, 1, 2, 3, 4]},
                                           2: {"gold_t": [0, 10, 20, 30, 40, 50]},
                                           3: {"gold_t": [0, -1, 2, 3, 4, 5, 6, 7, 8, 9, 10]}})}
        players = by_slot(page_of(payloads, 1)[1])
        self.assertEqual((players[1]["laning"]["gold5"], players[1]["laning"]["gold10"]), (None, None))
        self.assertEqual((players[2]["laning"]["gold5"], players[2]["laning"]["gold10"]), (50, None))
        self.assertEqual((players[3]["laning"]["gold5"], players[3]["laning"]["gold10"]), (None, 10),
                         "one bad entry voids the stored series, gold_10 is read on its own")
        self.assertEqual(players[0]["laning"]["gold5"], 1000)

    def test_hero_averages_cover_every_counted_row_of_the_hero(self):
        payloads = {1: payload(1), 2: payload(2, start=1_000_100, changes={0: {"gold_t": [0] * 10 + [2001, 2100]},
                                                                           5: {"lh_t": [0] * 10 + [37]}})}
        ctx, page = page_of(payloads, 1)
        laning = by_slot(page)[0]["laning"]
        self.assertEqual((laning["heroAvgGold10"], laning["gold10VsHeroAvg"]), (Decimal("2000.50"), Decimal("-0.50")))
        self.assertEqual((laning["heroAvgLastHits10"], laning["lastHits10VsHeroAvg"]),
                         (Decimal("40.00"), Decimal("0.00")))
        hero_six = by_slot(page)[128]["laning"]
        self.assertEqual((hero_six["heroAvgLastHits10"], hero_six["lastHits10VsHeroAvg"]),
                         (Decimal("38.50"), Decimal("1.50")))
        ctx.hero_averages = "skipped"
        skipped = by_slot(rg.expected_page(ctx, ctx.games[1], payloads[1]))[0]["laning"]
        self.assertEqual(skipped["heroAvgGold10"], rg.Skip("skipped"))

    def test_rounding_is_two_decimals_half_away_from_zero(self):
        self.assertEqual(rs.mean([1, 0, 0, 0, 0, 0, 0, 0]), Decimal("0.13"))
        self.assertEqual(rs.mean([0, 0, 1]), Decimal("0.33"))
        values = [10, 11, 10, 10, 10, 10, 10, 10]  # mean 10.125, rounded 10.13
        self.assertEqual(rs.mean(values), Decimal("10.13"))
        self.assertEqual(rg.versus(8, values), Decimal("-2.13"), "-2.125 rounds away from zero, as 8 - 10.13")
        self.assertEqual(rg.versus(12, values), Decimal("1.87"), "12 minus the rounded mean 10.13")
        self.assertEqual(rg.versus(3, [1, 2]), Decimal("1.50"))
        self.assertIsNone(rg.versus(None, values))
        self.assertIsNone(rg.versus(5, []))


class ItemsAndCatalogsTest(unittest.TestCase):
    def test_final_item_slots_keep_empty_slots_and_unknown_ids(self):
        ctx = context(manifest(series("s1", [1])), {1: payload(1)})
        items = rg.final_items(ctx, {"item_0": 1, "item_1": 0, "item_3": 99999, "item_4": None, "backpack_1": 44,
                                     "item_neutral": 0})
        self.assertEqual(items["main"][0]["name"], "Blink Dagger")
        self.assertEqual(items["main"][1:3], [None, None], "id 0 and a missing slot are empty")
        self.assertEqual(items["main"][3], {"id": 99999, "key": None, "name": None, "cost": None, "imageUrl": None})
        self.assertEqual(items["main"][4:], [None, None])
        self.assertEqual(items["backpack"], [None, {"id": 44, "key": "tango", "name": "Tango", "cost": 90,
                                                    "imageUrl": None}, None])
        self.assertIsNone(items["neutral"])

    def test_catalogs_follow_the_sync_rules(self):
        by_id, by_key = rg.item_catalog(CONSTANTS["items"], CONSTANTS["item_ids"])
        self.assertEqual(sorted(by_id), [1, 44, 46], "id 0, a repeated key and a bad key are skipped")
        self.assertEqual(by_id[1]["imageUrl"], "https://cdn.cloudflare.steamstatic.com/apps/dota2/images/dota_react/"
                                                "items/blink.png")
        self.assertEqual((by_id[46]["name"], by_id[46]["cost"]), (None, None))
        self.assertEqual(by_key["tango"]["id"], 44)
        abilities = rg.ability_catalog(CONSTANTS["abilities"], CONSTANTS["ability_ids"])
        self.assertEqual((abilities[5000]["isTalent"], abilities[6000]["isTalent"]), (False, True))
        self.assertEqual(rg.patch_catalog(CONSTANTS["patch"]), {60: "7.41", 62: "7.42"}, "a repeated name is skipped")

    def test_build_lists_purchases_in_time_order_and_unknown_abilities(self):
        page = page_of({1: payload(1)}, 1)[1]
        build = page["players"][0]["build"]
        self.assertEqual([(p["timeSeconds"], p["item"]["key"]) for p in build["purchases"]],
                         [(-90, "tango"), (300, "blink")])
        self.assertEqual([(s["level"], s["ability"]["key"]) for s in build["skillOrder"]],
                         [(1, "h1_q"), (2, "special_bonus_x"), (3, None)])
        self.assertEqual(build["skillOrder"][2]["ability"],
                         {"id": 7000, "key": None, "name": None, "isTalent": None, "imageUrl": None})
        bad = page_of({1: payload(1, changes={0: {"purchase_log": [{"time": 1, "key": "Bad Key"}],
                                                   "ability_upgrades_arr": None}})}, 1)[1]
        self.assertEqual(bad["players"][0]["build"], {"purchases": [], "skillOrder": []})


class GameHeaderTest(unittest.TestCase):
    def test_winner_side_falls_back_to_the_winner_team(self):
        self.assertEqual(rg.winner_side("RADIANT", A, B, B), "RADIANT", "the stored side wins")
        self.assertEqual(rg.winner_side(None, A, B, B), "DIRE")
        self.assertEqual(rg.winner_side(None, A, B, A), "RADIANT")
        self.assertIsNone(rg.winner_side(None, A, B, None))
        self.assertIsNone(rg.winner_side(None, A, B, 333))
        self.assertIsNone(rg.winner_side(None, None, None, None))

    def test_list_order_is_start_descending_nulls_last_then_match_id_as_a_number(self):
        def game(match_id, minute):
            started = None if minute is None else datetime(2026, 1, 1, 0, minute, tzinfo=timezone.utc)
            return SimpleNamespace(match_id=match_id, started_at=started)

        games = [game(5, None), game(999, 10), game(1000, 10), game(7, 30), game(3, None)]
        self.assertEqual([g.match_id for g in rg.list_order(games)], [7, 1000, 999, 5, 3])

    def test_page_header_series_strip_and_players(self):
        no_rows = payload(3, start=1_000_200, changes={index: None for index in range(10)})
        payloads = {1: payload(1, radiant_win=False), 2: payload(2, start=1_000_100), 3: no_rows}
        listed = manifest(series("s2", [9], start="2026-02-01T00:00:00+00:00"), series("s1", [1, 2, 3]))
        payloads[9] = payload(9, start=2_000_000)
        ctx, page = page_of(payloads, 2, listed)
        self.assertEqual((page["dotaMatchId"], page["gameNumber"], page["state"], page["winnerSide"]),
                         ("2", 2, "FULL", "RADIANT"))
        self.assertEqual(page["startedAt"], datetime.fromtimestamp(1_000_100, timezone.utc))
        self.assertEqual(page["patch"], {"id": 60, "name": "7.41"})
        self.assertEqual({key: page["series"][key] for key in ("stageName", "roundName", "roundNumber", "seriesNumber",
                                                                "bestOf")},
                         {"stageName": "Playoffs", "roundName": "Semifinal", "roundNumber": 2, "seriesNumber": 1,
                          "bestOf": 3})
        self.assertEqual(ctx.series_refs[(LEAGUE, "s2")]["seriesNumber"], 2, "numbered by first game start")
        self.assertEqual(page["series"]["games"],
                         [{"gameNumber": 1, "dotaMatchId": "1", "winnerSide": "DIRE", "current": False},
                          {"gameNumber": 2, "dotaMatchId": "2", "winnerSide": "RADIANT", "current": True},
                          {"gameNumber": 3, "dotaMatchId": None, "winnerSide": "RADIANT", "current": False}])
        self.assertEqual((page["radiant"]["score"], page["radiant"]["team"]["slug"], page["dire"]["team"]["name"]),
                         (30, "alpha", "Beta"))
        self.assertEqual([p["slot"] for p in page["players"]], [0, 1, 2, 3, 4, 128, 129, 130, 131, 132])
        first, last = page["players"][0], page["players"][-1]
        self.assertEqual((first["side"], first["teamId"], first["won"], first["player"]["name"]),
                         ("RADIANT", rs.replay_id(f"team:{A}"), True, "p100"))
        self.assertEqual((last["side"], last["won"], last["position"], last["positionConfidence"], last["laneRole"]),
                         ("DIRE", False, 4, "high", "off"))
        lanes = {card["lane"]: card for card in page["laning"]["lanes"]}
        self.assertEqual((lanes["BOT"]["radiantSlots"], lanes["BOT"]["direSlots"]), ([0, 1], [131, 132]))
        self.assertEqual(lanes["TOP"]["verdict"], "EVEN")

    def test_unlinked_player_and_unknown_hero(self):
        payloads = {1: payload(1, heroes=[1, 2, 3, 4, 99, 6, 7, 8, 9, 10], changes={1: {"account_id": None}},
                               picks_bans=[{"order": 1, "is_pick": False, "team": 1, "hero_id": 99},
                                           {"order": 0, "is_pick": True, "team": 0, "hero_id": 1}])}
        ctx, page = page_of(payloads, 1)
        players = by_slot(page)
        self.assertIsNone(players[1]["player"])
        self.assertIsNone(players[4]["hero"])
        self.assertIsInstance(players[4]["laning"]["heroAvgGold10"], rg.Skip)
        self.assertEqual([(d["order"], d["side"], d["dotaHeroId"], d["hero"] is None) for d in page["draft"]],
                         [(0, "RADIANT", 1, False), (1, "DIRE", 99, True)])
        row = rg.expected_list_row(ctx, ctx.games[1])
        self.assertEqual([p["slot"] for p in row["radiant"]["players"]], [0, 1, 2, 3, 4])
        self.assertEqual(sorted(row), ["dire", "dotaMatchId", "durationSeconds", "gameNumber", "parsed", "patch",
                                       "radiant", "series", "startedAt", "tournament", "winnerSide"])

    def test_objectives_are_in_time_order_with_slot_and_building(self):
        objectives = [{"time": 900, "type": "CHAT_MESSAGE_ROSHAN_KILL", "team": 3},
                      {"time": 300, "type": "building_kill", "key": "npc_dota_goodguys_tower1_bot", "player_slot": 130},
                      {"time": 300, "type": "CHAT_MESSAGE_FIRSTBLOOD", "player_slot": 2},
                      {"time": 905, "type": "CHAT_MESSAGE_AEGIS", "player_slot": 131},
                      {"time": 1200, "type": "building_kill", "key": "npc_dota_badguys_range_rax_mid"},
                      {"time": 50, "type": "CHAT_MESSAGE_COURIER_LOST", "team": 2},
                      {"time": 1000, "type": "CHAT_MESSAGE_MINIBOSS_KILL", "team": 2, "player_slot": 3},
                      {"time": 10.5, "type": "CHAT_MESSAGE_AEGIS", "player_slot": 1}]
        game = payload(1, objectives=objectives)
        found = rg.expected_objectives(game)
        self.assertEqual([(o["timeSeconds"], o["objective"], o["side"], o["playerSlot"], o["building"]) for o in found],
                         [(300, "tower", "DIRE", 130, "npc_dota_goodguys_tower1_bot"),
                          (300, "first_blood", "RADIANT", 2, None),
                          (900, "roshan", "DIRE", None, None),
                          (905, "aegis", "DIRE", 131, None),
                          (1000, "tormentor", "RADIANT", 3, None),
                          (1200, "barracks", "RADIANT", None, "npc_dota_badguys_range_rax_mid")])
        counted = Counter((o["objective"], o["timeSeconds"], o["side"]) for o in found)
        self.assertEqual(counted, ra.expected_game(game)["objectives"], "the same rows as recompute_advanced")
        self.assertEqual(rg.expected_objectives({**game, "version": None}), [])

    def test_team_slugs_take_the_key_when_names_or_slugs_collide(self):
        refs = rg.team_refs({1: {"name": "Team Spirit", "tag": None, "logoUrl": None},
                             2: {"name": "Team-Spirit", "tag": None, "logoUrl": None},
                             3: {"name": rs.OneOf("LGD", "LGD (3)"), "tag": None, "logoUrl": None},
                             4: {"name": "Liquid", "tag": None, "logoUrl": None}})
        self.assertEqual(refs[1]["slug"], rs.OneOf("team-spirit", "team-spirit-team-1"))
        self.assertEqual(refs[3]["slug"], rs.OneOf("lgd", "lgd-team-3", "lgd-3", "lgd-3-team-3"))
        self.assertEqual(refs[4]["slug"], "liquid")


class FakeClient:
    """Serves prepared list items, paged like the contract, and prepared game pages."""

    def __init__(self, items=(), pages=None):
        self.items, self.pages, self.requests = list(items), pages or {}, 0

    def call(self, path, params=None):
        self.requests += 1
        if path.startswith("/api/public/games/"):
            match_id = path.rsplit("/", 1)[1]
            return (200, {"data": copy.deepcopy(self.pages[match_id])}, {}) if match_id in self.pages else (404, {}, {})
        params = params or {}
        page, size = params.get("page", 0), params.get("size", rg.DEFAULT_LIST_SIZE)
        total = len(self.items)
        pages = math.ceil(total / size)
        return 200, {"data": {"items": copy.deepcopy(self.items[page * size:(page + 1) * size]),
                              "page": {"page": page, "size": size, "totalElements": total, "totalPages": pages,
                                       "hasNext": page < pages - 1, "hasPrevious": page > 0}}}, {}


class ComparisonTest(unittest.TestCase):
    def setUp(self):
        self.payloads = {match_id: payload(match_id, start=1_000_000 + match_id * 10,
                                           changes={0: {"kills_log": [{"time": 5, "key": "npc_dota_hero_h6"}]}})
                         for match_id in range(1, 31)}
        self.ctx = context(manifest(series("s1", list(self.payloads))), self.payloads)

    def page(self, match_id):
        return rg.expected_page(self.ctx, self.ctx.games[match_id], self.payloads[match_id])

    def test_a_matching_page_passes_and_changes_are_reported_by_area(self):
        actual = jsonify(self.page(1))
        checker = rg.Checker()
        checker.compare("game 1", "", self.page(1), copy.deepcopy(actual))
        self.assertEqual(mismatch_fields(checker), [])
        self.assertGreater(checker.tallies["builds"].compared, 0)
        actual["players"][3]["vision"]["stunSeconds"] = 1
        actual["players"][0]["laning"]["gold5"] = 1
        actual["players"][1]["steamAccountId"] = "765"
        actual["laning"]["lanes"][0]["verdict"] = "RADIANT"
        actual["timeline"]["kills"][0]["victimSlot"] = 4
        actual["players"][2]["won"] = 1
        checker = rg.Checker()
        checker.compare("game 1", "", self.page(1), actual)
        found = {area: [m["field"] for m in tally.mismatches] for area, tally in checker.tallies.items()
                 if tally.mismatches}
        self.assertEqual(found, {"vision": ["players[3].vision.stunSeconds"],
                                 "player laning": ["players[0].laning.gold5"],
                                 "scoreboard": ["players[] fields", "players[2].won"],
                                 "lane cards": ["laning.lanes[0].verdict"],
                                 "timeline": ["timeline.kills[0].victimSlot"]})

    def test_a_reference_counts_once_and_hero_ids_must_stay_the_same(self):
        expected = {"hero": self.ctx.hero_ref(1)}
        checker = rg.Checker()
        checker.compare("t", "", expected, {"hero": jsonify(self.ctx.hero_ref(1))})
        self.assertEqual((checker.tallies["header"].compared, mismatch_fields(checker)), (2, []))
        other = dict(jsonify(self.ctx.hero_ref(1)), id="11111111-1111-3111-8111-111111111111", slug="x")
        checker.compare("t", "", expected, {"hero": other})
        self.assertEqual(mismatch_fields(checker), ["hero (id, slug)"])

    def test_tournament_list_and_pages_against_a_fake_api(self):
        games = rg.list_order(self.ctx.season.games)
        items = [jsonify(rg.expected_list_row(self.ctx, game)) for game in games]
        client = FakeClient(items, {str(game.match_id): jsonify(self.page(game.match_id)) for game in games[:2]})
        checker = rg.Checker()
        rg.compare_tournament_list(client, checker, self.ctx, LEAGUE)
        self.assertTrue(rg.compare_page(client, checker, self.ctx, games[0], self.payloads[games[0].match_id]))
        self.assertFalse(rg.compare_page(client, checker, self.ctx, games[5], self.payloads[games[5].match_id]))
        self.assertEqual(mismatch_fields(checker), ["game page (404)"])
        self.assertGreater(checker.tallies["list"].compared, 30 * 5)

        items[0], items[1] = items[1], items[0]
        items[2]["radiant"]["score"] = 99
        checker = rg.Checker()
        rg.compare_tournament_list(FakeClient(items), checker, self.ctx, LEAGUE)
        self.assertEqual(sorted(set(mismatch_fields(checker))), ["games", "games in order", "radiant.score"])

    def test_filtered_list_checks_ids_and_paging(self):
        games = [game for game in self.ctx.season.games if game.match_id % 2]
        items = [{"dotaMatchId": str(game.match_id)} for game in rg.list_order(games)]
        checker = rg.Checker()
        rg.compare_ids(FakeClient(items), checker, "list filters", "odd", {}, games)
        self.assertEqual(mismatch_fields(checker), [])
        rg.compare_ids(FakeClient(items[1:]), checker, "list filters", "odd", {}, games)
        self.assertIn("games in order", mismatch_fields(checker))

    def test_filter_plan_covers_patch_team_hero_player_series_and_time(self):
        self.ctx.hero_uuids[1] = "uuid-1"
        plan = rg.filter_plan(self.ctx, self.ctx.season.games, "Cup", {"tournamentId": "t"}, with_series=True)
        keys = [sorted(set(params) - {"tournamentId"}) for _, params, _ in plan]
        self.assertEqual(keys, [["patchId"], ["teamId"], ["teamId"], ["heroId"], ["profileId"], ["seriesId"],
                                ["from", "to"]])
        self.assertEqual(len(self.ctx.notes), 1, "no uuid for the second hero yet")
        label, params, expected = plan[-1]
        self.assertEqual(len(expected), 15, "from inclusive, to exclusive")
        self.assertEqual(params["from"], rg.iso(datetime.fromtimestamp(1_000_000 + 8 * 10, timezone.utc)))

    def test_booleans_are_never_numbers(self):
        checker = rg.Checker()
        checker.compare("t", "isRoaming", False, 0)
        checker.compare("t", "kills", 1, True)
        checker.compare("t", "kills", 1, Decimal("1"))
        self.assertEqual(mismatch_fields(checker), ["isRoaming", "kills"])

    def test_areas_follow_the_path(self):
        self.assertEqual([rg.area_of(path) for path in (
            "players[2].items.main[0]", "players[0].build.purchases[] fields", "players[1].kills", "players[] fields",
            "laning.lanes[0].verdict", "timeline.kills", "series.games[1].current", "startedAt", "fields")],
            ["items", "builds", "scoreboard", "scoreboard", "lane cards", "timeline", "series", "header", "header"])


def building(time, key):
    return {"time": time, "type": "building_kill", "key": key}


def aegis(time, slot=None):
    return {"time": time, "type": "CHAT_MESSAGE_AEGIS", **({} if slot is None else {"player_slot": slot})}


def objectives_of(*entries):
    """The page's objectives (expected_objectives) of a parsed payload with these OpenDota entries."""
    return rg.expected_objectives(payload(1, objectives=list(entries)))


class WinProbabilityFeaturesTest(unittest.TestCase):
    def test_leads_minute_and_their_products(self):
        rows = rg.win_features([0, 1000, -2500, 5000], [0, 500, -1000], [])
        self.assertEqual(len(rows), 3, "n is the shorter of the two arrays")
        self.assertEqual((rows[1]["gold_lead"], rows[1]["xp_lead"], rows[1]["minute"]), (0.1, 0.05, 0.1))
        self.assertEqual(rows[2], {"gold_lead": -0.25, "xp_lead": -0.1, "minute": 0.2,
                                   "gold_lead_x_minute": -0.25 * 0.2, "xp_lead_x_minute": -0.1 * 0.2,
                                   "tower_lead": 0, "barracks_lead": 0, "aegis": 0})
        self.assertEqual(sorted(rows[0]), sorted(rg.WIN_FEATURES), "every known feature, nothing else")

    def test_towers_and_barracks_count_for_the_side_that_gains_them(self):
        objectives = objectives_of(
            building(60, "npc_dota_goodguys_tower1_bot"),  # Radiant's tower falls: Dire gains it
            building(120, "npc_dota_badguys_tower1_top"),
            building(121, "npc_dota_badguys_tower2_mid"),
            building(180, "npc_dota_badguys_melee_rax_mid"),  # Dire's barracks: Radiant gains it
            building(240, "npc_dota_goodguys_range_rax_bot"),
            building(240, "npc_dota_goodguys_range_rax_top"),
            building(300, "npc_dota_badguys_fort"),  # the ancient is neither
            {"time": 30, "type": "CHAT_MESSAGE_ROSHAN_KILL", "team": 2})
        rows = rg.win_features([0] * 6, [0] * 6, objectives)
        self.assertEqual([row["tower_lead"] for row in rows], [0, -1, 0, 1, 1, 1],
                         "an objective counts from its own second (timeSeconds <= 60 m)")
        self.assertEqual([row["barracks_lead"] for row in rows], [0, 0, 0, 1, -1, -1])

    def test_aegis_window_is_open_at_300_seconds_and_closed_at_the_event(self):
        objectives = objectives_of(aegis(0, 130), aegis(300, 2))  # Dire at second 0, Radiant at second 300
        rows = rg.win_features([0] * 11, [0] * 11, objectives)
        self.assertEqual([row["aegis"] for row in rows], [-1, -1, -1, -1, -1, 1, 1, 1, 1, 1, 0],
                         "second 0 counts at minute 0 and is out at minute 5; second 300 counts at minute 5 "
                         "(60 m - 300 < t <= 60 m) and is out at minute 10")

    def test_the_latest_aegis_decides_and_a_null_side_gives_zero(self):
        objectives = objectives_of(aegis(100, 2), aegis(170), aegis(160, 130), aegis(400, 3), aegis(400, 131))
        rows = rg.win_features([0] * 8, [0] * 8, objectives)
        self.assertEqual([rows[m]["aegis"] for m in (1, 2, 3, 7)], [0, 1, 0, -1],
                         "minute 2: Radiant at 100; minute 3: the latest (170) has no side; minute 7: two in the "
                         "same second, the later one in seq order")


class WinProbabilityScoreTest(unittest.TestCase):
    def setUp(self):
        self.model = rg.win_model(MODEL)

    def test_hand_computed_value(self):
        features = {"gold_lead": 0.5, "xp_lead": 0.2, "minute": 1.0, "gold_lead_x_minute": 0.5,
                    "xp_lead_x_minute": 0.2, "tower_lead": 2, "barracks_lead": 1, "aegis": 1}
        # z = -0.2 + 0.5 + 0.1 + 0.1 + 0.1 + 0 + 0.6 + 0.4 + 0.6 = 2.2; 1 / (1 + e^-2.2) = 0.900249...
        self.assertEqual(rg.radiant_chance(self.model, features), Decimal("90.02"))

    def test_line_from_the_arrays_and_objectives(self):
        objectives = objectives_of(building(100, "npc_dota_badguys_tower1_top"),
                                   building(200, "npc_dota_badguys_tower1_bot"),
                                   building(500, "npc_dota_badguys_melee_rax_top"), aegis(590, 1))
        line = rg.expected_win_line(self.model, [0] * 10 + [5000], [0] * 10 + [2000, 9999], objectives)
        self.assertEqual(line["modelVersion"], "wp-test-1")
        self.assertEqual(len(line["radiant"]), 11)
        self.assertEqual(line["radiant"][0], Decimal("45.02"), "z = bias = -0.2: 45.0166...")
        self.assertEqual(line["radiant"][10], Decimal("90.02"), "the hand-computed minute above")

    def test_half_way_rounds_away_from_zero(self):
        self.assertEqual(rg.round_percent(50.125), Decimal("50.13"), "exactly half; round() would give 50.12")
        self.assertEqual(rg.round_percent(0.125), Decimal("0.13"))
        self.assertEqual(rg.round_percent(2.675), Decimal("2.68"),
                         "read from the shortest form 2.675 (BigDecimal.valueOf), not the binary 2.67499...")
        self.assertEqual(rg.round_percent(50.0), Decimal("50.00"))
        self.assertEqual(rg.round_percent(1e-05), Decimal("0.00"))

    def test_extreme_scores_do_not_overflow(self):
        low = rg.win_model({"modelVersion": "x", "bias": -1000, "features": []})
        high = rg.win_model({"modelVersion": "x", "bias": 1000, "features": []})
        self.assertEqual((rg.radiant_chance(low, {}), rg.radiant_chance(high, {})),
                         (Decimal("0.00"), Decimal("100.00")))

    def test_null_when_either_lead_array_is_empty(self):
        self.assertIsNone(rg.expected_win_line(self.model, [], [100, 200], []))
        self.assertIsNone(rg.expected_win_line(self.model, [100], [], []))
        self.assertIsNone(rg.expected_win_line(self.model, [], [], []))
        payloads = {1: payload(1, radiant_gold_adv=[0, 100, 200])}  # no XP lead in the payload
        page = page_of(payloads, 1)[1]
        self.assertEqual(page["timeline"]["radiantXpAdv"], [])
        ctx = context(manifest(series("s1", [1])), payloads, self.model)
        page = rg.expected_page(ctx, ctx.games[1], payloads[1])
        self.assertEqual(page["timeline"]["winProbability"], rg.WinLine(None))

    def test_model_file_reading(self):
        self.assertEqual([name for name, _ in self.model.features], [f["name"] for f in MODEL["features"]],
                         "the file's order")
        self.assertEqual(self.model.bias, -0.2)
        for broken, message in (({**MODEL, "features": [{"name": "net_worth_lead", "weight": 1.0}]}, "net_worth_lead"),
                                ({**MODEL, "features": [{"name": "aegis", "weight": True}]}, "weight"),
                                ({**MODEL, "bias": None}, "bias"), ({**MODEL, "modelVersion": ""}, "modelVersion")):
            with self.assertRaisesRegex(ValueError, message):
                rg.win_model(broken)
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "wp-test-1.json"
            path.write_text(json.dumps(MODEL), encoding="utf-8")
            self.assertEqual(rg.load_win_model(path), self.model)


class WinProbabilityComparisonTest(unittest.TestCase):
    def setUp(self):
        self.payloads = {1: payload(1, radiant_gold_adv=[0, 300, 900, -400, 1200], radiant_xp_adv=[0, 100, 200, 300],
                                    objectives=[building(100, "npc_dota_badguys_tower1_top")]),
                         2: payload(2, version=None, start=1_000_100)}
        self.ctx = context(manifest(series("s1", [1, 2])), self.payloads, rg.win_model(MODEL))
        self.page = rg.expected_page(self.ctx, self.ctx.games[1], self.payloads[1])

    def compared(self, actual, page=None):
        checker = rg.Checker()
        checker.compare("game 1", "", page or self.page, actual)
        found = {area: [m["field"] for m in tally.mismatches] for area, tally in checker.tallies.items()
                 if tally.mismatches}
        return checker, found

    def test_tolerance_and_exact_count(self):
        tally = rg.WinTally()
        for actual in (Decimal("50.62"), Decimal("50.620"), Decimal("50.63"), Decimal("50.61"), 50.625,
                       Decimal("50.64"), Decimal("50.6"), True, None, "50.62", Decimal("NaN")):
            tally.value("t", "v", Decimal("50.62"), actual)
        self.assertEqual((tally.values, tally.within, tally.exact, len(tally.mismatches)), (11, 5, 2, 6),
                         "a difference of exactly 0.01 is within; a boolean, a string or NaN never is")
        self.assertEqual(tally.summary(), "5/11 within 0.01, 2 exact")

    def test_a_matching_line_is_compared_once_in_its_own_area(self):
        line = self.page["timeline"]["winProbability"]
        self.assertEqual((line.line["modelVersion"], len(line.line["radiant"])), ("wp-test-1", 4))
        checker, found = self.compared(jsonify(self.page))
        self.assertEqual(found, {})
        tally = checker.tallies["win probability"]
        self.assertEqual((tally.values, tally.within, tally.exact, tally.compared), (4, 4, 4, 4 + 3),
                         "the minute values, the field set, the model version and the length")

    def test_values_within_and_beyond_the_tolerance(self):
        actual = jsonify(self.page)
        radiant = actual["timeline"]["winProbability"]["radiant"]
        radiant[1] += Decimal("0.01")
        radiant[2] -= Decimal("0.02")
        checker, found = self.compared(actual)
        self.assertEqual(found, {"win probability": ["timeline.winProbability.radiant[2]"]})
        tally = checker.tallies["win probability"]
        self.assertEqual((tally.values, tally.within, tally.exact), (4, 3, 2))

    def test_model_version_and_length_must_be_exact(self):
        actual = jsonify(self.page)
        actual["timeline"]["winProbability"]["modelVersion"] = "wp-2026-1"
        actual["timeline"]["winProbability"]["radiant"].append(Decimal("50.00"))
        _, found = self.compared(actual)
        self.assertEqual(found, {"win probability": ["timeline.winProbability.modelVersion",
                                                     "timeline.winProbability.radiant length"]})

    def test_an_api_without_the_key_is_one_clear_mismatch(self):
        actual = jsonify(self.page)
        del actual["timeline"]["winProbability"]
        checker, found = self.compared(actual)
        self.assertEqual(found, {"win probability": ["timeline.winProbability"]},
                         "not also a timeline field-set mismatch")
        mismatch = checker.tallies["win probability"].mismatches[0]
        self.assertIn("no winProbability key", mismatch["actual"])
        self.assertEqual(checker.tallies["win probability"].absent, 1)

    def test_null_line_against_an_object_and_a_partial_page(self):
        actual = jsonify(self.page)
        page = copy.deepcopy(self.page)
        page["timeline"]["winProbability"] = rg.WinLine(None)
        _, found = self.compared(actual, page)
        self.assertEqual(found, {"win probability": ["timeline.winProbability"]})
        actual["timeline"]["winProbability"] = None
        self.assertEqual(self.compared(actual, page)[1], {})

        partial = rg.expected_page(self.ctx, self.ctx.games[2], self.payloads[2])
        self.assertIsNone(partial["timeline"])
        checker, found = self.compared(jsonify(partial), partial)
        self.assertEqual((found, checker.tallies["win probability"].compared), ({}, 0), "no line to check")

    def test_without_a_model_the_line_is_not_checked(self):
        ctx = context(manifest(series("s1", [1, 2])), self.payloads)
        page = rg.expected_page(ctx, ctx.games[1], self.payloads[1])
        checker, found = self.compared(jsonify(page), page)
        self.assertEqual(found, {})
        self.assertEqual(checker.not_checked[rg.NO_MODEL], 1)


if __name__ == "__main__":
    unittest.main()

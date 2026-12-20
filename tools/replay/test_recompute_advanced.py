"""Unit tests for recompute_advanced.py: python -I -m unittest discover -s tools/replay -p "test_*.py"."""

from __future__ import annotations

import sys
import unittest
from collections import Counter
from decimal import Decimal
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import recompute_advanced as ra  # noqa: E402


def player(slot, role, net, hits=0, roaming=False, **extra):
    return {"player_slot": slot, "lane_role": role, "net_worth": net, "last_hits": hits, "is_roaming": roaming, **extra}


class ObjectiveRowsTest(unittest.TestCase):
    def test_buildings_credit_opponents_and_use_stored_key_limit(self):
        tower = "npc_dota_goodguys_tower" + "1" * 90
        rax = "npc_dota_badguys_melee_rax"
        entries = [
            {"time": 20, "type": "building_kill", "key": tower},
            {"time": 10, "type": "building_kill", "key": rax, "player_slot": 4},
        ]
        self.assertEqual(list(ra.objective_rows(entries)), [
            (20, "tower", "DIRE", None, tower[:80]),
            (10, "barracks", "RADIANT", 4, rax),
        ])

    def test_skip_invalid_events_and_keep_team_and_slot_objectives(self):
        entries = [
            None, {"time": True, "type": "CHAT_MESSAGE_AEGIS"}, {"time": 1, "type": []},
            {"time": 1, "type": "building_kill", "key": "tower"},
            {"time": 2, "type": "CHAT_MESSAGE_ROSHAN_KILL", "team": 2},
            {"time": 3, "type": "CHAT_MESSAGE_AEGIS", "player_slot": 128},
        ]
        self.assertEqual(list(ra.objective_rows(None)), [])
        self.assertEqual(list(ra.objective_rows(entries)), [
            (2, "roshan", "RADIANT", None, None),
            (3, "aegis", "DIRE", 128, None),
        ])


class TeamPositionsTest(unittest.TestCase):
    def test_standard_split_is_high(self):
        team = [player(0, 1, 20000), player(1, 1, 6000), player(2, 2, 17000), player(3, 3, 14000), player(4, 3, 8000)]
        self.assertEqual(ra.team_positions(team),
                         {0: (1, "high"), 1: (5, "high"), 2: (2, "high"), 3: (3, "high"), 4: (4, "high")})

    def test_tie_is_broken_by_last_hits_and_is_medium(self):
        team = [player(0, 1, 9000, 40), player(1, 1, 9000, 120), player(2, 2, 15000),
                player(3, 3, 12000), player(4, 3, 5000)]
        positions = ra.team_positions(team)
        self.assertEqual(positions[1], (1, "medium"))
        self.assertEqual(positions[0], (5, "medium"))

    def test_conflict_falls_back_to_farm_order(self):
        team = [player(0, 2, 18000), player(1, 2, 11000), player(2, 1, 20000), player(3, 3, 9000), player(4, 3, 4000)]
        positions = ra.team_positions(team)
        self.assertEqual(sorted(p for p, _ in positions.values()), [1, 2, 3, 4, 5])
        self.assertEqual(positions[1], (5, "low"))

    def test_missing_lane_role_gives_no_positions(self):
        team = [player(0, 1, 1), player(1, None, 1), player(2, 2, 1), player(3, 3, 1), player(4, 3, 1)]
        self.assertEqual(ra.team_positions(team), {})


class ExpectedGameTest(unittest.TestCase):
    def test_unparsed_game_expects_nulls(self):
        game = ra.expected_game({"players": [{"player_slot": 0, "obs_placed": 3}], "first_blood_time": 40})
        self.assertIsNone(game["parse_version"])
        self.assertIsNone(game["first_blood"])
        self.assertTrue(all(value is None for value in game["players"][0].values()))

    def test_out_of_range_values_are_expected_null(self):
        game = ra.expected_game({"version": 22, "players": [
            {"player_slot": 0, "teamfight_participation": 1.75, "stuns": -3.5, "lh_t": [0, 1]},
        ]})
        values = game["players"][0]
        self.assertIsNone(values["teamfight_participation"])
        self.assertIsNone(values["stun_seconds"])
        self.assertIsNone(values["last_hits_10"])

    def test_rounding_matches_numeric_columns(self):
        game = ra.expected_game({"version": 22, "players": [
            {"player_slot": 0, "teamfight_participation": 0.53333336, "stuns": 6.6326833},
        ]})
        self.assertEqual(game["players"][0]["teamfight_participation"], Decimal("0.5333"))
        self.assertEqual(game["players"][0]["stun_seconds"], Decimal("6.63"))


class TimelineTest(unittest.TestCase):
    PAYLOAD = {"version": 22, "patch": 60, "radiant_gold_adv": [0, 120.5], "radiant_xp_adv": [0, -40],
               "teamfights": [{"start": 300, "end": 290, "deaths": 3, "players": []},
                              {"start": 500, "end": 540, "deaths": 4,
                               "players": [{"gold_delta": 300, "xp_delta": 200}, {"gold_delta": -50, "xp_delta": "x"}]}],
               "players": [{"player_slot": 0, "hero_id": 1, "gold_t": [0, 500, -3], "xp_t": [0, 300],
                            "purchase_log": [{"time": 30, "key": "boots"}, {"time": -20, "key": "tango"}],
                            "ability_upgrades_arr": [5003, 0],
                            "kills_log": [{"time": 700, "key": "npc_dota_hero_axe"},
                                          {"time": 650, "key": "npc_dota_lone_druid_bear1"}]},
                           {"player_slot": 128, "hero_id": 2, "purchase_log": [{"time": 10, "key": "Bad Key"}],
                            "kills_log": [{"time": 650, "key": "npc_dota_hero_antimage"},
                                          {"time": 660, "key": "npc_dota_hero_lina"}]}]}

    def test_lists_are_valid_only_as_a_whole_and_bad_events_are_skipped(self):
        game = ra.expected_game(self.PAYLOAD, {"npc_dota_hero_antimage": 1, "npc_dota_hero_axe": 2,
                                               "npc_dota_hero_lina": 25})
        self.assertEqual(game["patch"], 60)
        self.assertIsNone(game["gold_adv"])
        self.assertEqual(game["xp_adv"], [0, -40])
        radiant = game["timelines"][0]
        self.assertIsNone(radiant["gold_t"])
        self.assertEqual(radiant["xp_t"], [0, 300])
        self.assertEqual((radiant["purchase_times"], radiant["purchase_item_keys"]), ([-20, 30], ["tango", "boots"]))
        self.assertIsNone(radiant["ability_upgrade_ids"])
        self.assertIsNone(game["timelines"][128]["purchase_item_keys"])
        self.assertEqual(game["kills"], [(650, 128, 0), (660, 128, None), (700, 0, 128)])
        self.assertEqual(game["teamfights"], [(500, 540, None, 4, 300, -50, None, None)])

    def test_unparsed_game_keeps_the_patch_and_expects_no_rows(self):
        payload = {**self.PAYLOAD}
        del payload["version"]
        game = ra.expected_game(payload, {})
        self.assertEqual(game["patch"], 60)
        self.assertEqual((game["timelines"], game["kills"], game["teamfights"]), ({}, [], []))
        self.assertIsNone(game["gold_adv"])


class CompareTest(unittest.TestCase):
    def test_a_changed_database_value_is_reported(self):
        expected = ra.expected_game({"version": 22, "first_blood_time": 79, "players": [
            {"player_slot": 0, "camps_stacked": 1, "gold_t": [0, 600]},
        ]})
        actual = {"parse_version": 22, "first_blood": 79, "normalizer": 3, "draft": [], "objectives": Counter(),
                  "patch": None, "gold_adv": None, "xp_adv": None, "kills": [], "teamfights": [],
                  "players": {0: {**expected["players"][0], "camps_stacked": 0}},
                  "timelines": {0: {**expected["timelines"][0], "gold_t": [0, 601]}}}
        mismatches, counts = [], Counter()
        ra.compare(1, expected, actual, mismatches, counts)
        self.assertEqual([m["value"] for m in mismatches], ["timeline 0 gold_t", "player 0 camps_stacked"])

    def test_a_missing_timeline_row_is_reported(self):
        expected = ra.expected_game({"version": 22, "players": [{"player_slot": 0}]})
        actual = {"parse_version": 22, "first_blood": None, "normalizer": 3, "draft": [], "objectives": Counter(),
                  "patch": None, "gold_adv": None, "xp_adv": None, "kills": [], "teamfights": [],
                  "players": {0: expected["players"][0]}, "timelines": {}}
        mismatches, counts = [], Counter()
        ra.compare(1, expected, actual, mismatches, counts)
        self.assertEqual([m["value"] for m in mismatches], ["timeline 0"])


if __name__ == "__main__":
    unittest.main()

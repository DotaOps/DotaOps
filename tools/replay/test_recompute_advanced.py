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


class CompareTest(unittest.TestCase):
    def test_a_changed_database_value_is_reported(self):
        expected = ra.expected_game({"version": 22, "first_blood_time": 79, "players": [
            {"player_slot": 0, "camps_stacked": 1},
        ]})
        actual = {"parse_version": 22, "first_blood": 79, "normalizer": 2, "draft": [], "objectives": Counter(),
                  "players": {0: {**expected["players"][0], "camps_stacked": 0}}}
        mismatches, counts = [], Counter()
        ra.compare(1, expected, actual, mismatches, counts)
        self.assertEqual([m["value"] for m in mismatches], ["player 0 camps_stacked"])


if __name__ == "__main__":
    unittest.main()

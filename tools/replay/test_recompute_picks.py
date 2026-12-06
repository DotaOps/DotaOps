"""Unit tests for recompute_picks.py: python -I -m unittest discover -s tools/replay -p "test_*.py"."""

from __future__ import annotations

import sys
import unittest
from collections import Counter, defaultdict
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import recompute_picks as rp  # noqa: E402
from recompute import Comparison  # noqa: E402

RADIANT, DIRE = 111, 222


def game(radiant_win=True, heroes=(1, 2, 3, 4, 5, 6, 7, 8, 9, 10), picks_bans=None):
    players = []
    for index, hero in enumerate(heroes):
        players.append({"player_slot": index if index < 5 else 128 + index - 5, "account_id": 1000 + index,
                        "hero_id": hero})
    payload = {"radiant_team_id": RADIANT, "dire_team_id": DIRE, "radiant_win": radiant_win, "players": players}
    if picks_bans is not None:
        payload["picks_bans"] = picks_bans
    return payload


def tallies():
    nested = lambda: defaultdict(lambda: defaultdict(lambda: [0, 0]))  # noqa: E731
    return nested(), nested(), Counter()


class ExpectedTest(unittest.TestCase):
    def test_picks_are_credited_to_the_side_and_the_winner(self):
        team_heroes, player_heroes, drafts = tallies()
        rp.add_game(game(radiant_win=True), team_heroes, player_heroes, drafts)
        rp.add_game(game(radiant_win=False), team_heroes, player_heroes, drafts)
        self.assertEqual(team_heroes[RADIANT][1], [2, 1])
        self.assertEqual(team_heroes[DIRE][6], [2, 1])
        self.assertNotIn(6, team_heroes[RADIANT])
        self.assertEqual(player_heroes[1000][1], [2, 1])
        self.assertEqual(drafts, Counter(), "an unparsed game has no draft")

    def test_draft_team_zero_is_radiant(self):
        team_heroes, player_heroes, drafts = tallies()
        rp.add_game(game(picks_bans=[
            {"is_pick": False, "hero_id": 50, "team": 0, "order": 0},
            {"is_pick": False, "hero_id": 51, "team": 1, "order": 1},
            {"is_pick": True, "hero_id": 1, "team": 0, "order": 2},
        ]), team_heroes, player_heroes, drafts)
        self.assertEqual(drafts, Counter({(RADIANT, 50, False): 1, (DIRE, 51, False): 1, (RADIANT, 1, True): 1}))

    def test_a_player_without_a_hero_is_not_a_pick(self):
        team_heroes, player_heroes, drafts = tallies()
        rp.add_game(game(heroes=(0, 2, 3, 4, 5, 6, 7, 8, 9, 10)), team_heroes, player_heroes, drafts)
        self.assertNotIn(0, team_heroes[RADIANT])
        self.assertNotIn(1000, player_heroes)


class CompareTest(unittest.TestCase):
    def test_matching_rows_pass(self):
        result = Comparison()
        rp.compare_heroes(result, "t", {1: [3, 2]}, [{"dotaHeroId": 1, "gamesPlayed": 3, "wins": 2}])
        self.assertEqual((result.compared, result.mismatches), (2, []))

    def test_changed_extra_and_missing_heroes_are_reported(self):
        result = Comparison()
        rp.compare_heroes(result, "t", {1: [3, 2], 2: [1, 0]}, [
            {"dotaHeroId": 1, "gamesPlayed": 3, "wins": 1},
            {"dotaHeroId": 9, "gamesPlayed": 1, "wins": 1},
        ])
        fields = [mismatch["field"] for mismatch in result.mismatches]
        self.assertEqual(fields, ["wins", "hero metrics", "hero 9 is not in the payloads"])

    def test_draft_counts_are_compared_per_team_hero_and_kind(self):
        result = Comparison()
        expected = Counter({(RADIANT, 50, False): 2, (DIRE, 1, True): 1})
        actual = Counter({(RADIANT, 50, False): 1, (DIRE, 1, True): 1, (DIRE, 7, False): 1})
        rp.compare_drafts(result, "draft", expected, actual, {RADIANT: "A", DIRE: "B"})
        self.assertEqual(result.compared, 3)
        self.assertEqual([m["field"] for m in result.mismatches], ["bans", "ban is not in the payloads"])


if __name__ == "__main__":
    unittest.main()

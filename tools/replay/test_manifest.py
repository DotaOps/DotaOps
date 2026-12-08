"""Unit tests for manifest.py's series merging: python -I -m unittest discover -s tools/replay -p "test_*.py".

Hand-built series in the manifest's shape; no network, no database, no cache.
"""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import manifest  # noqa: E402

SPIRIT, YANDEX, LIQUID = 7119388, 9823272, 2163


def game(match_id: int, start: str, radiant: int, dire: int, radiant_win: bool, duration: int = 2400) -> dict:
    return {"match_id": match_id, "game_number": 0, "start_time": f"2026-10-11T{start}:00+00:00", "duration": duration,
            "radiant_team_id": radiant, "dire_team_id": dire, "radiant_win": radiant_win}


def series(key: str, best_of: int, games: list[dict]) -> dict:
    wins = {SPIRIT: 0, YANDEX: 0}
    for item in games:
        wins[manifest.game_winner(item)] += 1
    decided = max(wins.values()) >= (best_of + 1) // 2
    return {
        "key": key, "series_id": int(key[1:]), "best_of": best_of, "team_ids": [SPIRIT, YANDEX],
        "score": {str(team): count for team, count in wins.items()},
        "winner_team_id": max(wins, key=wins.get) if decided else None, "draw": False, "incomplete": not decided,
        "starts_at": games[0]["start_time"], "games": games,
    }


def grand_final_parts() -> list[dict]:
    """BLAST SLAM VIII's grand final as OpenDota lists it: 1-2 under one series id, then 0-1 under another."""
    return [
        series("s1153411", 5, [game(1, "14:02", SPIRIT, YANDEX, True), game(2, "15:19", SPIRIT, YANDEX, False),
                               game(3, "17:00", SPIRIT, YANDEX, False)]),
        series("s1153562", 5, [game(4, "18:32", YANDEX, SPIRIT, True)]),
    ]


class MergeSplitSeriesTest(unittest.TestCase):

    def test_joins_a_grand_final_split_under_two_series_ids(self):
        problems = ["series s1153411 is incomplete: score [2, 1] does not decide a Bo5",
                    "series s1153562 is incomplete: score [1, 0] does not decide a Bo5", "unrelated"]
        merged = manifest.merge_split_series(grand_final_parts(), problems)

        self.assertEqual([s["key"] for s in merged], ["s1153411"])
        final = merged[0]
        self.assertEqual(final["score"], {str(SPIRIT): 1, str(YANDEX): 3})
        self.assertEqual(final["winner_team_id"], YANDEX)
        self.assertFalse(final["incomplete"])
        self.assertEqual([g["game_number"] for g in final["games"]], [1, 2, 3, 4])
        self.assertEqual(final["merged_series"], ["s1153562"])
        self.assertEqual(problems[0], "unrelated")
        self.assertIn("continues series s1153411", problems[1])
        self.assertEqual(len(problems), 2)

    def test_leaves_parts_that_do_not_make_one_series(self):
        parts = grand_final_parts()
        parts[1]["games"].append(game(5, "19:40", YANDEX, SPIRIT, True))  # a game after Yandex already had three
        parts[1] = series("s1153562", 5, parts[1]["games"])
        parts[1]["incomplete"] = True
        self.assertEqual(len(manifest.merge_split_series(parts, [])), 2)

    def test_leaves_parts_too_far_apart(self):
        parts = grand_final_parts()
        parts[1] = series("s1153562", 5, [game(4, "23:59", YANDEX, SPIRIT, True)])
        self.assertEqual(len(manifest.merge_split_series(parts, [])), 2)

    def test_leaves_a_decided_series_alone(self):
        parts = [series("s1", 3, [game(1, "10:00", SPIRIT, YANDEX, True), game(2, "11:00", SPIRIT, YANDEX, True)]),
                 series("s2", 3, [game(3, "12:00", SPIRIT, YANDEX, True)])]
        self.assertEqual(len(manifest.merge_split_series(parts, [])), 2)

    def test_needs_the_same_best_of(self):
        parts = grand_final_parts()
        parts[1]["best_of"] = 3
        self.assertEqual(len(manifest.merge_split_series(parts, [])), 2)


if __name__ == "__main__":
    unittest.main()

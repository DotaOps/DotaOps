"""Unit tests for bracket.py: python -I -m unittest discover -s tools/replay -p "test_*.py".

Hand-built series modelled on real 2026 playoffs; no network, no database, no cache.
"""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import bracket  # noqa: E402

TEAMS = {name: number for number, name in enumerate(
    ["Spirit", "IronWing", "BetBoom", "Vision", "Liquid", "Yandex", "Falcons", "Nigma",
     "VP", "Vici", "Xtreme", "PlayTime", "Navi", "Aurora"], start=1)}


def series(day: int, hour: int, a: str, b: str, winner: str | None) -> dict:
    return {
        "key": f"s{day:02d}{hour:02d}",
        "team_ids": [TEAMS[a], TEAMS[b]],
        "winner_team_id": TEAMS[winner] if winner else None,
        "starts_at": f"2026-08-{day:02d}T{hour:02d}:00:00+00:00",
    }


def by_teams(series_list: list[dict]) -> dict[frozenset, dict]:
    """Each pair of teams' first series."""
    names = {number: name for name, number in TEAMS.items()}
    pairs: dict[frozenset, dict] = {}
    for s in series_list:
        pairs.setdefault(frozenset(names[team] for team in s["team_ids"]), s)
    return pairs


def the_international() -> list[dict]:
    """TI 2026 playoffs: eight teams in the upper bracket; the lower-bracket semifinal is listed at 1-0 only."""
    return [
        series(20, 2, "Spirit", "IronWing", "Spirit"),
        series(20, 5, "BetBoom", "Vision", "Vision"),
        series(20, 10, "Liquid", "Yandex", "Yandex"),
        series(20, 13, "Falcons", "Nigma", "Nigma"),
        series(21, 2, "BetBoom", "IronWing", "BetBoom"),
        series(21, 6, "Liquid", "Falcons", "Liquid"),
        series(21, 10, "Spirit", "Vision", "Vision"),
        series(21, 14, "Yandex", "Nigma", "Yandex"),
        series(22, 2, "Liquid", "Spirit", "Spirit"),
        series(22, 5, "BetBoom", "Nigma", "BetBoom"),
        series(22, 8, "Vision", "Yandex", "Vision"),
        series(22, 13, "Spirit", "BetBoom", None),
        series(23, 2, "Spirit", "Yandex", "Spirit"),
        series(23, 6, "Spirit", "Vision", "Spirit"),
    ]


class DoubleEliminationTest(unittest.TestCase):

    def test_the_international_matches_the_real_bracket(self):
        stage = the_international()
        problems = bracket.derive(stage, "double_elimination")
        found = {pair: (s["bracket_section"], s["round_number"], s["round_name"]) for pair, s in by_teams(stage).items()}

        self.assertEqual(found[frozenset({"Spirit", "IronWing"})], ("upper", 1, "Upper bracket quarterfinals"))
        self.assertEqual(found[frozenset({"Spirit", "Vision"})][0], "upper")  # the semifinal, not the grand final
        self.assertEqual(found[frozenset({"BetBoom", "IronWing"})], ("lower", 1, "Lower bracket round 1"))
        self.assertEqual(found[frozenset({"BetBoom", "Nigma"})], ("lower", 2, "Lower bracket quarterfinals"))
        self.assertEqual(found[frozenset({"Spirit", "BetBoom"})], ("lower", 3, "Lower bracket semifinals"))
        self.assertEqual(found[frozenset({"Vision", "Yandex"})], ("upper", 3, "Upper bracket final"))
        self.assertEqual(found[frozenset({"Spirit", "Yandex"})], ("lower", 4, "Lower bracket final"))
        self.assertEqual([s["bracket_section"] for s in stage].count("grand_final"), 1)
        self.assertEqual(stage[-1]["round_name"], "Grand final")
        self.assertEqual(len(problems), 1)
        self.assertIn("plays on", problems[0])

    def test_slots_record_the_series_each_team_came_from(self):
        stage = the_international()
        bracket.derive(stage, "double_elimination")
        pairs = by_teams(stage)
        lower_final = pairs[frozenset({"Spirit", "Yandex"})]
        upper_final = pairs[frozenset({"Vision", "Yandex"})]
        lower_semifinal = pairs[frozenset({"Spirit", "BetBoom"})]

        self.assertEqual(lower_final["sources"][str(TEAMS["Yandex"])], {"type": "loser", "series": upper_final["key"]})
        # The 1-0 semifinal has no winner, but Spirit plays on, so it is the winner of it.
        self.assertEqual(lower_final["sources"][str(TEAMS["Spirit"])], {"type": "winner", "series": lower_semifinal["key"]})
        self.assertEqual(pairs[frozenset({"Spirit", "IronWing"})]["sources"], {})

    def test_teams_starting_in_the_lower_bracket(self):
        # 1win Essence II: four teams start in the upper-bracket semifinals, four in the lower bracket's first round.
        stage = [
            series(3, 9, "Liquid", "IronWing", "IronWing"),
            series(3, 12, "Navi", "VP", "Navi"),
            series(3, 15, "BetBoom", "Falcons", "Falcons"),
            series(3, 18, "Vision", "Vici", "Vision"),
            series(4, 9, "Navi", "BetBoom", "BetBoom"),
            series(4, 13, "Vici", "IronWing", "IronWing"),
            series(4, 15, "Vision", "Falcons", "Falcons"),
            series(5, 9, "BetBoom", "IronWing", "IronWing"),
            series(5, 13, "Vision", "IronWing", "Vision"),
            series(5, 17, "Vision", "Falcons", "Vision"),
        ]
        bracket.derive(stage, "double_elimination")
        names = [(s["bracket_section"], s["round_name"]) for s in stage]

        self.assertEqual(names, [
            ("lower", "Lower bracket round 1"),
            ("lower", "Lower bracket round 1"),
            ("upper", "Upper bracket semifinals"),
            ("upper", "Upper bracket semifinals"),
            ("lower", "Lower bracket quarterfinals"),
            ("lower", "Lower bracket quarterfinals"),
            ("upper", "Upper bracket final"),
            ("lower", "Lower bracket semifinals"),
            ("lower", "Lower bracket final"),
            ("grand_final", "Grand final"),
        ])

    def test_an_undecided_grand_final_records_no_source_after_it(self):
        stage = [
            series(8, 9, "Spirit", "Yandex", "Yandex"),
            series(8, 12, "Spirit", "Liquid", "Spirit"),
            series(9, 9, "Spirit", "Yandex", None),
            series(9, 12, "Spirit", "Yandex", None),
        ]
        problems = bracket.derive(stage, "double_elimination")

        self.assertEqual([s["bracket_section"] for s in stage[2:]], ["grand_final", "grand_final"])
        self.assertEqual(stage[3]["sources"], {})
        self.assertTrue(any("after the grand final" in problem for problem in problems))


class SingleEliminationTest(unittest.TestCase):

    def test_rounds_and_the_third_place_match(self):
        # EWC 2026: quarterfinals, semifinals, a third-place match and the final.
        stage = [
            series(16, 11, "Spirit", "Yandex", "Yandex"),
            series(16, 14, "Vision", "Aurora", "Vision"),
            series(17, 11, "Vici", "Falcons", "Vici"),
            series(17, 14, "BetBoom", "Nigma", "BetBoom"),
            series(18, 11, "Vici", "BetBoom", "BetBoom"),
            series(18, 14, "Yandex", "Vision", "Vision"),
            series(19, 10, "Vici", "Yandex", "Yandex"),
            series(19, 13, "BetBoom", "Vision", "Vision"),
        ]
        bracket.derive(stage, "single_elimination")

        self.assertEqual([s["round_name"] for s in stage], [
            "Quarterfinals", "Quarterfinals", "Quarterfinals", "Quarterfinals",
            "Semifinals", "Semifinals", "Third-place match", "Final"])
        self.assertEqual([s["bracket_section"] for s in stage].count(None), 7)
        self.assertEqual(stage[6]["sources"][str(TEAMS["Vici"])]["type"], "loser")


class RoundNamesTest(unittest.TestCase):

    def test_names_count_from_the_last_round(self):
        self.assertEqual(bracket.round_names("lower", 5), {
            1: "Lower bracket round 1", 2: "Lower bracket round 2", 3: "Lower bracket quarterfinals",
            4: "Lower bracket semifinals", 5: "Lower bracket final"})
        self.assertEqual(bracket.round_names(None, 2), {1: "Semifinals", 2: "Final"})

    def test_rejects_an_unknown_format(self):
        with self.assertRaises(ValueError):
            bracket.derive([], "swiss")


if __name__ == "__main__":
    unittest.main()

"""Unit tests for stages.py and the stage handling in manifest.py: python -I -m unittest discover -s tools/replay -p
"test_*.py".

Hand-built series modelled on real 2026 group stages; no network, no database, no cache.
"""

from __future__ import annotations

import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import bracket  # noqa: E402
import manifest  # noqa: E402
import stages  # noqa: E402

NAMES = ["Spirit", "Yandex", "Liquid", "Aurora", "Pari", "Gl", "Lgd", "Og", "Xtreme", "Navi", "Falcons", "Vici",
         "BetBoom", "Tundra", "Nigma", "Vp"]
TEAMS = {name: number for number, name in enumerate(NAMES, start=1)}
NAME_OF = {number: name for name, number in TEAMS.items()}


def series(day: int, hour: int, a: str, b: str, winner: str | None, score: tuple[int, int] = (2, 0)) -> dict:
    """A series on 2026-09-<day>; ``score`` is (winner's games, loser's games), or each team's games for a draw."""
    team_a, team_b = TEAMS[a], TEAMS[b]
    if winner is None:
        games = {str(team_a): score[0], str(team_b): score[1]}
    else:
        loser = team_b if TEAMS[winner] == team_a else team_a
        games = {str(TEAMS[winner]): score[0], str(loser): score[1]}
    return {
        "key": f"s{day:02d}{hour:02d}{TEAMS[a]:02d}",
        "team_ids": [team_a, team_b],
        "score": games,
        "winner_team_id": TEAMS[winner] if winner else None,
        "draw": winner is None and score[0] == score[1],
        "starts_at": f"2026-09-{day:02d}T{hour:02d}:00:00+00:00",
        "round_number": day,
        "round_name": f"Group stage, day {day}",
    }


def names(series_list: list[dict]) -> list[tuple[str, str, str]]:
    return [(NAME_OF[s["team_ids"][0]], NAME_OF[s["team_ids"][1]], s["round_name"]) for s in series_list]


def gsl_group(day: int, first: str, second: str, third: str, fourth: str) -> list[dict]:
    """A GSL group that ends with ``first`` to ``fourth`` in that order (BLAST SLAM VIII's group A shape)."""
    return [
        series(day, 10, first, fourth, first),
        series(day, 11, second, third, second),
        series(day, 14, first, second, first),
        series(day, 15, third, fourth, third),
        series(day + 1, 10, second, third, second),
    ]


class RoundRobinTest(unittest.TestCase):

    def test_groups_are_the_teams_that_only_play_each_other(self):
        stage = [
            series(1, 9, "Spirit", "Yandex", "Spirit"),
            series(1, 10, "Liquid", "Aurora", "Aurora"),
            series(1, 13, "Yandex", "Pari", "Pari"),
            series(2, 9, "Aurora", "Gl", None, (1, 1)),
            series(2, 10, "Pari", "Spirit", "Spirit"),
            series(2, 11, "Gl", "Liquid", "Gl"),
        ]

        groups, problems = stages.derive(stage, {"name": "Group stage", "groups": "round_robin"}, [])

        self.assertEqual(problems, [])
        self.assertEqual([(g["name"], [NAME_OF[t] for t in g["team_ids"]]) for g in groups],
                         [("Group A", ["Spirit", "Yandex", "Pari"]), ("Group B", ["Liquid", "Aurora", "Gl"])])
        self.assertEqual([g["sort_order"] for g in groups], [1, 2])
        self.assertEqual({s["group"] for s in stage[:1] + stage[2:3] + stage[4:5]}, {"Group A"})
        self.assertEqual(stage[3]["round_name"], "Group B, day 2")

    def test_the_season_can_name_the_groups(self):
        stage = [series(1, 9, "Spirit", "Yandex", "Spirit"), series(1, 10, "Liquid", "Aurora", "Aurora")]
        definition = {"name": "Group stage", "groups": "round_robin", "group_names": {"Group B": TEAMS["Yandex"]}}

        groups, _ = stages.derive(stage, definition, [])

        self.assertEqual([g["name"] for g in groups], ["Group B", "Group A"])

    def test_one_group_takes_the_stage_name(self):
        stage = [series(1, 9, "Spirit", "Yandex", "Spirit"), series(1, 10, "Yandex", "Liquid", "Liquid")]

        groups, _ = stages.derive(stage, {"name": "Group stage", "groups": "round_robin"}, [])

        self.assertEqual([g["name"] for g in groups], ["Group stage"])

    def test_a_group_from_one_earlier_group_is_its_tiebreaker(self):
        earlier = [{"name": "Group B", "team_ids": [TEAMS[n] for n in ("Liquid", "Aurora", "Gl", "Pari", "Og")]}]
        stage = [
            series(6, 9, "Liquid", "Aurora", "Liquid", (1, 0)),
            series(6, 11, "Aurora", "Gl", "Gl", (1, 0)),
            series(6, 13, "Gl", "Liquid", "Liquid", (1, 0)),
        ]

        groups, _ = stages.derive(stage, {"name": "Tiebreakers", "groups": "round_robin"}, earlier, 3)

        # Not a group of its own: a team is in one group per tournament, so only the round name says whose it is.
        self.assertEqual(groups, [])
        self.assertEqual([s["round_name"] for s in stage], ["Group B tiebreaker, day 6"] * 3)
        self.assertNotIn("group", stage[0])

    def test_rejects_an_unknown_format(self):
        with self.assertRaises(ValueError):
            stages.derive([], {"name": "Group stage", "groups": "league"}, [])


class GslTest(unittest.TestCase):

    def test_names_each_match_of_a_gsl_group(self):
        stage = gsl_group(1, "Spirit", "Lgd", "Og", "Navi")

        groups, problems = stages.derive(stage, {"name": "Group stage", "groups": "gsl"}, [])

        self.assertEqual(problems, [])
        self.assertEqual(groups[0]["format"], "gsl")
        self.assertEqual(names(stage), [
            ("Spirit", "Navi", "Group stage, opening match"),
            ("Lgd", "Og", "Group stage, opening match"),
            ("Spirit", "Lgd", "Group stage, winners' match"),
            ("Og", "Navi", "Group stage, elimination match"),
            ("Lgd", "Og", "Group stage, decider match"),
        ])
        self.assertEqual([s["bracket_section"] for s in stage], ["upper", "upper", "upper", "lower", "lower"])
        self.assertEqual(stage[4]["sources"], {
            str(TEAMS["Lgd"]): {"type": "loser", "series": stage[2]["key"]},
            str(TEAMS["Og"]): {"type": "winner", "series": stage[3]["key"]},
        })

    def test_four_groups_get_letters(self):
        stage = (gsl_group(1, "Spirit", "Lgd", "Og", "Navi")
                 + gsl_group(1, "Pari", "Gl", "Xtreme", "Vici")
                 + gsl_group(3, "Aurora", "Liquid", "Yandex", "Falcons")
                 + gsl_group(3, "Tundra", "Nigma", "Vp", "BetBoom"))
        stage.sort(key=lambda s: (s["starts_at"], s["key"]))

        groups, problems = stages.derive(stage, {"name": "Group stage", "groups": "gsl"}, [])

        self.assertEqual(problems, [])
        self.assertEqual([g["name"] for g in groups], ["Group A", "Group B", "Group C", "Group D"])
        self.assertEqual(stage[-1]["round_name"].split(", ")[1], "decider match")

    def test_reports_a_group_that_is_not_four_teams(self):
        stage = [series(1, 10, "Spirit", "Navi", "Spirit"), series(1, 12, "Navi", "Og", "Og")]

        _, problems = stages.derive(stage, {"name": "Group stage", "groups": "gsl"}, [])

        self.assertIn("Group stage: a GSL group has 4 teams, this one has 3", problems)


class SwissTest(unittest.TestCase):

    def test_rounds_and_pools_follow_each_team_s_record(self):
        stage = [
            series(13, 3, "Spirit", "Yandex", "Spirit"),
            series(13, 4, "Liquid", "Aurora", "Aurora"),
            series(13, 9, "Spirit", "Aurora", "Aurora"),
            series(13, 10, "Yandex", "Liquid", "Yandex"),
            series(14, 3, "Aurora", "Pari", "Aurora"),
        ]

        _, problems = stages.derive(stage, {"name": "Group stage", "groups": "swiss"}, [])

        self.assertEqual([s["round_name"] for s in stage],
                         ["Round 1 (0-0)", "Round 1 (0-0)", "Round 2 (1-0)", "Round 2 (0-1)", "Round 3"])
        self.assertEqual([s["round_number"] for s in stage], [1, 1, 2, 2, 3])
        self.assertEqual(problems, [f"Group stage: series {stage[4]['key']} is between teams with 2 and 0 earlier "
                                    f"series (one missing from the data); placed in round 3"])

    def test_an_undecided_series_counts_by_its_score(self):
        stage = [
            series(13, 3, "Spirit", "Yandex", None, (1, 0)),
            series(13, 4, "Liquid", "Aurora", "Aurora"),
            series(13, 9, "Spirit", "Aurora", "Aurora"),
        ]

        stages.derive(stage, {"name": "Group stage", "groups": "swiss"}, [])

        self.assertEqual(stage[2]["round_name"], "Round 2 (1-0)")


class KnockoutStageTest(unittest.TestCase):

    def test_separate_small_brackets_have_no_final(self):
        stage = [
            series(30, 11, "Og", "Spirit", "Spirit"),
            series(30, 12, "Aurora", "Gl", "Aurora"),
            series(30, 15, "Spirit", "Yandex", "Yandex"),
            series(30, 16, "Liquid", "Aurora", "Aurora"),
        ]

        bracket.derive(stage, "single_elimination")

        self.assertEqual([s["round_name"] for s in stage], ["Round 1", "Round 1", "Round 2", "Round 2"])

    def test_one_round_of_seeding_and_elimination_matches(self):
        stage = [series(3, 12, "Gl", "Lgd", "Lgd"), series(3, 13, "Aurora", "Pari", "Pari")]
        bracket.derive(stage, "single_elimination")

        bracket.name_single_round(stage, lambda team: team == TEAMS["Aurora"])

        self.assertEqual([s["round_name"] for s in stage], ["Elimination match", "Seeding match"])

    def test_a_real_bracket_keeps_its_round_names(self):
        stage = [
            series(8, 9, "Spirit", "Og", "Spirit"),
            series(8, 12, "Pari", "Gl", "Pari"),
            series(9, 9, "Spirit", "Pari", "Spirit"),
        ]
        bracket.derive(stage, "single_elimination")

        bracket.name_single_round(stage, lambda team: True)

        self.assertEqual([s["round_name"] for s in stage], ["Semifinals", "Semifinals", "Final"])


class AssignRoundsTest(unittest.TestCase):

    def test_assigns_stages_groups_and_brackets_for_an_event(self):
        event_stages = [
            {"name": "Group stage", "from": "2026-09-01", "to": "2026-09-02", "groups": "gsl"},
            {"name": "Seeding and last chance", "from": "2026-09-03", "to": "2026-09-03",
             "bracket": "single_elimination"},
            {"name": "Playoffs", "from": "2026-09-08", "to": "2026-09-09", "bracket": "double_elimination"},
        ]
        series_list = gsl_group(1, "Spirit", "Lgd", "Og", "Navi") + [
            series(3, 12, "Lgd", "Spirit", "Spirit"),
            series(8, 12, "Lgd", "Spirit", "Lgd"),
        ]
        for s in series_list:
            s.pop("round_number")
            s.pop("round_name")

        problems, groups = manifest.assign_rounds(series_list, event_stages)

        self.assertEqual(problems, [])
        self.assertEqual([(g["name"], g["stage"], g["format"]) for g in groups],
                         [("Group stage", "Group stage", "gsl")])
        self.assertEqual([s.get("group") for s in series_list], ["Group stage"] * 5 + [None, None])
        self.assertEqual(series_list[5]["stage"], "Seeding and last chance")

    def test_rejects_a_stage_with_both_formats(self):
        event_stages = [{"name": "Group stage", "from": "2026-09-01", "to": "2026-09-02", "groups": "gsl",
                         "bracket": "single_elimination"}]

        series_list = [series(1, 10, "Spirit", "Navi", "Spirit")]

        with self.assertRaises(ValueError):
            manifest.assign_rounds(series_list, event_stages)


if __name__ == "__main__":
    unittest.main()

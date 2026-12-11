"""Derives the groups of a group stage from its results (plan section 4, "Manifest builder").

OpenDota's league listing has no groups either. A stage whose season entry names a group format gets them back from
the results alone:

- a group is a set of teams that only play each other in the stage (a connected part of who-played-whom);
- groups are named "Group A", "Group B", ... in the order of their first series, unless the season names them
  (``group_names``: group name to one of its teams); a stage with one group takes the stage's name;
- a group whose teams all come from one group of an earlier stage is that group's tiebreaker ("Group B tiebreaker").
  A tiebreaker is not a group of its own: the database keeps a team in one group per tournament, so its series only
  carry the name in their round ("Group B tiebreaker, day 6") and are shown as matches.

Formats (``"groups": ...`` on the stage):

- ``round_robin``: rounds are the stage's match days ("Group A, day 2");
- ``gsl``: a group of four plays a small double-elimination bracket (``bracket.py``): the opening matches and the
  winners' match in its upper bracket, the elimination match and the decider match in its lower bracket;
- ``swiss``: one pool of teams; a series' round is one more than the series either team played before it, and a
  round between two teams with the same record names that record ("Round 3 (1-1)").

Every series of a group (not of a tiebreaker) gets ``group``; the stage's groups (name, format, teams) are returned
for the event.
"""

from __future__ import annotations

import string

import bracket

FORMATS = ("round_robin", "gsl", "swiss")
TIEBREAKER = " tiebreaker"

GSL_ROUNDS = {
    ("upper", 1): "opening match",
    ("upper", 2): "winners' match",
    ("lower", 1): "elimination match",
    ("lower", 2): "decider match",
}


def derive(series_list: list[dict], stage: dict, earlier_groups: list[dict], first_sort_order: int = 1
           ) -> tuple[list[dict], list[str]]:
    """Sets ``group``, ``round_number`` and ``round_name`` (for GSL also ``bracket_section`` and ``sources``) on each
    series of one stage. ``series_list`` is the stage's series ordered by start, with ``round_number`` already set to
    the stage's match day. Returns the stage's groups and the problems found."""
    group_format = stage["groups"]
    if group_format not in FORMATS:
        raise ValueError(f"unknown group format {group_format!r}; expected one of {', '.join(FORMATS)}")

    problems: list[str] = []
    parts = connected_parts(series_list)
    names = group_names(parts, stage, earlier_groups, problems)
    groups = []
    for part, name in zip(parts, names):
        in_group = [series for series in series_list if series["team_ids"] and series["team_ids"][0] in part]
        if name.endswith(TIEBREAKER):
            name_by_day(in_group, name)
            continue
        for series in in_group:
            series["group"] = name
        problems += [f"{name}: {problem}" for problem in group_rounds(in_group, name, group_format, len(part))]
        groups.append({
            "name": name,
            "stage": stage["name"],
            "format": group_format,
            "sort_order": first_sort_order + len(groups),
            "team_ids": sorted(part),
        })
    return groups, problems


def group_rounds(in_group: list[dict], name: str, group_format: str, teams: int) -> list[str]:
    """Names the rounds of one group's series by its format. Returns the problems found."""
    if group_format == "round_robin":
        name_by_day(in_group, name)
        return []
    if group_format == "gsl":
        return gsl_rounds(in_group, name, teams)
    return swiss_rounds(in_group)


def name_by_day(in_group: list[dict], name: str) -> None:
    """Names each series' round after the group and the stage's match day ("Group A, day 2")."""
    for series in in_group:
        series["round_name"] = f"{name}, day {series['round_number']}"


def connected_parts(series_list: list[dict]) -> list[set[int]]:
    """The sets of teams that only play each other, in the order of their first series."""
    parent: dict[int, int] = {}

    def root(team: int) -> int:
        while parent.setdefault(team, team) != team:
            parent[team] = parent[parent[team]]
            team = parent[team]
        return team

    order: list[int] = []
    for series in series_list:
        for team in series["team_ids"]:
            if team not in parent:
                order.append(team)
            root(team)
        if len(series["team_ids"]) == 2:
            parent[root(series["team_ids"][0])] = root(series["team_ids"][1])

    parts: dict[int, set[int]] = {}
    first_seen: dict[int, int] = {}
    for position, team in enumerate(order):
        top = root(team)
        parts.setdefault(top, set()).add(team)
        first_seen.setdefault(top, position)
    return [parts[top] for top in sorted(parts, key=lambda top: first_seen[top])]


def group_names(parts: list[set[int]], stage: dict, earlier_groups: list[dict], problems: list[str]) -> list[str]:
    """A name per group: the season's, a tiebreaker's, the stage's when it has one group, else Group A, B, ..."""
    named = {int(team): name for name, team in stage.get("group_names", {}).items()}
    names: list[str] = []
    letters = iter(string.ascii_uppercase)
    for part in parts:
        given = [name for team, name in named.items() if team in part]
        if len(given) > 1:
            problems.append(f"{stage['name']}: the season names one group {' and '.join(given)}; using {given[0]}")
        origin = [group["name"] for group in earlier_groups if part <= set(group["team_ids"])]
        if given:
            names.append(given[0])
        elif origin and len(part) < len(next(g for g in earlier_groups if g["name"] == origin[0])["team_ids"]):
            names.append(f"{origin[0]}{TIEBREAKER}")
        elif len(parts) == 1:
            names.append(stage["name"])
        else:
            names.append(next_free(letters, set(named.values())))
    return names


def next_free(letters, taken: set[str]) -> str:
    for letter in letters:
        if f"Group {letter}" not in taken:
            return f"Group {letter}"
    raise ValueError("more than 26 groups in one stage")


def gsl_rounds(in_group: list[dict], name: str, teams: int) -> list[str]:
    """A GSL group as a small double-elimination bracket without a grand final."""
    problems = bracket.derive(in_group, "double_elimination")
    if teams != 4:
        problems.append(f"a GSL group has 4 teams, this one has {teams}")
    for series in in_group:
        place = GSL_ROUNDS.get((series.get("bracket_section"), series["round_number"]))
        if place is None:
            problems.append(f"series {series['key']} does not fit a GSL group; named by its bracket round")
            series["round_name"] = f"{name}, {series['round_name'][0].lower()}{series['round_name'][1:]}"
        else:
            series["round_name"] = f"{name}, {place}"
    return problems


def outcome(series: dict, team: int) -> str | None:
    """``win``, ``loss`` or None (a draw, or a series the data does not decide) for one team."""
    winner = series.get("winner_team_id")
    if winner is None:
        scores = {int(key): value for key, value in series["score"].items()}
        other = next(t for t in series["team_ids"] if t != team)
        if scores.get(team, 0) == scores.get(other, 0):
            return None
        winner = team if scores.get(team, 0) > scores.get(other, 0) else other
    return "win" if winner == team else "loss"


def swiss_rounds(in_group: list[dict]) -> list[str]:
    """Rounds of a Swiss pool: each team's next series is its next round; equal records name their pool."""
    problems: list[str] = []
    played: dict[int, int] = {}
    record: dict[int, list[int]] = {}
    for series in in_group:
        teams = series["team_ids"]
        if len(teams) != 2:
            continue
        before = [played.get(team, 0) for team in teams]
        if before[0] != before[1]:
            problems.append(f"series {series['key']} is between teams with {before[0]} and {before[1]} earlier "
                            f"series (one missing from the data); placed in round {max(before) + 1}")
        round_number = max(before) + 1
        records = [tuple(record.get(team, [0, 0])) for team in teams]
        series["round_number"] = round_number
        series["round_name"] = (f"Round {round_number} ({records[0][0]}-{records[0][1]})"
                                if records[0] == records[1] else f"Round {round_number}")
        for team in teams:
            played[team] = round_number
            result = outcome(series, team)
            wins_losses = record.setdefault(team, [0, 0])
            if result == "win":
                wins_losses[0] += 1
            elif result == "loss":
                wins_losses[1] += 1
    return problems

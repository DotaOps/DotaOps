"""Derives the bracket of a playoff stage from its results (plan section 4, "Manifest builder").

OpenDota's league listing has series and start times but no bracket: no upper or lower bracket, no round, no record
of which series fed which. A stage whose season entry names its format gets them back from the results alone.

Double elimination (``"bracket": "double_elimination"``):
- a series between a team still in the upper bracket and one in the lower bracket is the grand final;
- otherwise a series is in the bracket its teams are known to be in; a team's first series is in the upper bracket
  when its loser plays again in the stage (an upper-bracket loser drops down, a lower-bracket loser is out), which
  also places teams that start the playoffs in the lower bracket;
- a series' round is one more than the latest round either team played in that bracket, so a team that drops down
  joins the round after its new opponent's last one.

Single elimination (``"bracket": "single_elimination"``): every series is in the main bracket, rounds as above,
except that a series between two teams who both lost their previous series is the third-place match.

A series OpenDota lists incompletely has no winner; the team that plays on in the stage is the one that advanced.
Each team's slot records the series it came from (``winner`` or ``loser`` of it), or nothing for its first series
and after a series whose winner the data does not show.
"""

from __future__ import annotations

UPPER = "upper"
LOWER = "lower"
GRAND_FINAL = "grand_final"
THIRD_PLACE = "third_place"

FORMATS = ("double_elimination", "single_elimination")


def round_names(section: str, rounds: int, one_final: bool = True) -> dict[int, str]:
    """Names a bracket's rounds the way tournament pages do: the last three by their place, earlier ones by number.

    A section that ends in more than one series (a stage of separate small brackets, such as last-chance matches) has
    no final, so all of its rounds are named by number.
    """
    if section == GRAND_FINAL:
        return dict.fromkeys(range(1, rounds + 1), "Grand final")
    if section == THIRD_PLACE:
        return dict.fromkeys(range(1, rounds + 1), "Third-place match")

    prefix = {UPPER: "Upper bracket ", LOWER: "Lower bracket ", None: ""}[section]
    last = ["final", "semifinals", "quarterfinals"] if one_final else []
    names = {}
    for number in range(1, rounds + 1):
        from_end = rounds - number
        name = last[from_end] if from_end < len(last) else f"round {number}"
        names[number] = (prefix + name) if prefix else name.capitalize()
    return names


def derive(series_list: list[dict], bracket_format: str) -> list[str]:
    """Sets ``bracket_section``, ``round_number``, ``round_name`` and ``sources`` on each series of one stage.

    ``series_list`` holds the stage's series in any order; draws are left out of the bracket. Returns problems found.
    """
    if bracket_format not in FORMATS:
        raise ValueError(f"unknown bracket format {bracket_format!r}; expected one of {', '.join(FORMATS)}")

    problems: list[str] = []
    ordered = sorted(series_list, key=lambda s: (s["starts_at"], s["key"]))
    later = series_indexes(ordered)

    def plays_after(team: int, index: int) -> bool:
        return any(other > index for other in later.get(team, []))

    state: dict[int, str] = {}  # team -> UPPER, LOWER or "out"
    last_round: dict[tuple[int, str], int] = {}  # (team, section) -> latest round played
    # team -> (key of its latest series, whether it advanced from it, or None when the data does not say)
    previous: dict[int, tuple[str, bool | None]] = {}
    grand_final_seen = False

    for index, series in enumerate(ordered):
        teams = series["team_ids"]
        if len(teams) != 2:
            continue
        advancing = advancing_team(series, index, plays_after, problems)
        loser = other_team(teams, advancing)

        if bracket_format == "single_elimination":
            section = single_elimination_section(teams, previous)
        else:
            section = double_elimination_section(series, index, state, loser, plays_after, grand_final_seen, problems)
        grand_final_seen = grand_final_seen or section == GRAND_FINAL

        series["bracket_section"] = section
        series["round_number"] = next_round(teams, section, last_round)
        series["sources"] = slot_sources(teams, previous)

        record_outcome(series["key"], teams, advancing, previous)
        if bracket_format == "double_elimination":
            move_teams(advancing, loser, section, state)

    name_rounds(ordered)
    return problems


def series_indexes(ordered: list[dict]) -> dict[int, list[int]]:
    """Each team's series, as indexes in ``ordered``."""
    indexes: dict[int, list[int]] = {}
    for index, series in enumerate(ordered):
        for team in series["team_ids"]:
            indexes.setdefault(team, []).append(index)
    return indexes


def other_team(teams: list[int], advancing: int | None) -> int | None:
    """The team that did not advance, or None when the data does not say which one did."""
    if advancing is None:
        return None
    return next(team for team in teams if team != advancing)


def record_outcome(key: str, teams: list[int], advancing: int | None,
                   previous: dict[int, tuple[str, bool | None]]) -> None:
    """Remembers each team's latest series and whether it advanced from it (None when the data does not say)."""
    for team in teams:
        previous[team] = (key, None if advancing is None else team == advancing)


def move_teams(advancing: int | None, loser: int | None, section: str, state: dict[int, str]) -> None:
    """Double elimination: the winner stays in its bracket; an upper-bracket loser drops down, a lower one is out."""
    if loser is None or section == GRAND_FINAL:
        return
    state[advancing] = section
    state[loser] = LOWER if section == UPPER else "out"


def single_elimination_section(teams: list[int], previous: dict[int, tuple[str, bool | None]]) -> str | None:
    """The third-place match is the one between two teams who both lost their previous series."""
    lost_before = all(team in previous and previous[team][1] is False for team in teams)
    return THIRD_PLACE if lost_before else None


def next_round(teams: list[int], section: str | None, last_round: dict[tuple[int, str | None], int]) -> int:
    """One more than the latest round either team played in ``section``; records it for both teams."""
    if section in (GRAND_FINAL, THIRD_PLACE):
        return 1
    round_number = 1 + max(last_round.get((team, section), 0) for team in teams)
    for team in teams:
        last_round[(team, section)] = round_number
    return round_number


def slot_sources(teams: list[int], previous: dict[int, tuple[str, bool | None]]) -> dict[str, dict]:
    """Each team's slot source: the series it came from and whether it won or lost it, when the data says."""
    return {
        str(team): {"type": "winner" if previous[team][1] else "loser", "series": previous[team][0]}
        for team in teams
        if team in previous and previous[team][1] is not None
    }


def name_rounds(ordered: list[dict]) -> None:
    """Sets ``round_name`` on each placed series from the number of rounds in its bracket section."""
    placed = [series for series in ordered if "bracket_section" in series]
    rounds: dict[str | None, int] = {}
    for series in placed:
        section = series["bracket_section"]
        rounds[section] = max(rounds.get(section, 0), series["round_number"])
    finals = {section: sum(1 for series in placed
                           if series["bracket_section"] == section and series["round_number"] == count)
              for section, count in rounds.items()}
    names = {section: round_names(section, count, finals[section] == 1) for section, count in rounds.items()}
    for series in placed:
        series["round_name"] = names[series["bracket_section"]][series["round_number"]]


def name_single_round(series_list: list[dict], plays_later) -> None:
    """Names the series of a stage that is one round of separate series (such as seeding and last-chance matches):
    a series whose loser plays on in a later stage is a seeding match, one whose loser is out an elimination match.
    ``plays_later(team)`` says whether a team plays in a later stage of the event. Other stages are left alone."""
    placed = [series for series in series_list if "bracket_section" in series]
    if len(placed) < 2 or any(series["round_number"] != 1 or series.get("sources") for series in placed):
        return
    for series in placed:
        winner = series.get("winner_team_id")
        if winner is None:
            continue
        loser = other_team(series["team_ids"], winner)
        series["round_name"] = "Seeding match" if plays_later(loser) else "Elimination match"


def advancing_team(series: dict, index: int, plays_after, problems: list[str]) -> int | None:
    """The series winner, or for an incomplete series the only team that plays on in the stage."""
    if series.get("winner_team_id") is not None:
        return series["winner_team_id"]

    playing_on = [team for team in series["team_ids"] if plays_after(team, index)]
    if len(playing_on) == 1:
        problems.append(f"series {series['key']} has no winner; {playing_on[0]} plays on, so it advanced")
        return playing_on[0]

    problems.append(f"series {series['key']} has no winner and the stage does not show who advanced")
    return None


def double_elimination_section(series, index, state, loser, plays_after, grand_final_seen, problems) -> str:
    known = {state.get(team) for team in series["team_ids"]}
    if grand_final_seen:
        problems.append(f"series {series['key']} is played after the grand final; it is placed with the grand final")
        return GRAND_FINAL
    if known == {UPPER, LOWER}:
        return GRAND_FINAL
    if "out" in known:
        problems.append(f"series {series['key']} has a team that was already eliminated; placed in the lower bracket")
        return LOWER
    if UPPER in known:
        return UPPER
    if LOWER in known:
        return LOWER
    if loser is None:
        return UPPER
    return UPPER if plays_after(loser, index) else LOWER

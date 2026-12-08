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


def round_names(section: str, rounds: int) -> dict[int, str]:
    """Names a bracket's rounds the way tournament pages do: the last three by their place, earlier ones by number."""
    if section == GRAND_FINAL:
        return {number: "Grand final" for number in range(1, rounds + 1)}
    if section == THIRD_PLACE:
        return {number: "Third-place match" for number in range(1, rounds + 1)}

    prefix = {UPPER: "Upper bracket ", LOWER: "Lower bracket ", None: ""}[section]
    last = ["final", "semifinals", "quarterfinals"]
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
    later: dict[int, list[int]] = {}  # team -> indexes of its series in ``ordered``
    for index, series in enumerate(ordered):
        for team in series["team_ids"]:
            later.setdefault(team, []).append(index)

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
        loser = None if advancing is None else next(team for team in teams if team != advancing)

        if bracket_format == "single_elimination":
            lost_before = [team in previous and previous[team][1] is False for team in teams]
            section = THIRD_PLACE if all(lost_before) else None
        else:
            section = double_elimination_section(series, index, state, loser, plays_after, grand_final_seen, problems)
            grand_final_seen = grand_final_seen or section == GRAND_FINAL

        if section in (GRAND_FINAL, THIRD_PLACE):
            round_number = 1
        else:
            round_number = 1 + max(last_round.get((team, section), 0) for team in teams)
            for team in teams:
                last_round[(team, section)] = round_number

        series["bracket_section"] = section
        series["round_number"] = round_number
        series["sources"] = {
            str(team): {"type": "winner" if previous[team][1] else "loser", "series": previous[team][0]}
            for team in teams
            if team in previous and previous[team][1] is not None
        }

        for team in teams:
            previous[team] = (series["key"], None if advancing is None else team == advancing)
        if bracket_format == "double_elimination" and loser is not None and section != GRAND_FINAL:
            state[advancing] = section
            state[loser] = LOWER if section == UPPER else "out"

    rounds: dict[str | None, int] = {}
    for series in ordered:
        if "bracket_section" in series:
            section = series["bracket_section"]
            rounds[section] = max(rounds.get(section, 0), series["round_number"])
    names = {section: round_names(section, count) for section, count in rounds.items()}
    for series in ordered:
        if "bracket_section" in series:
            series["round_name"] = names[series["bracket_section"]][series["round_number"]]
    return problems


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

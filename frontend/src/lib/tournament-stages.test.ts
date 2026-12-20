import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  bracketParts,
  bracketTabStages,
  defaultStage,
  matchRoundLabel,
  playoffTeamIds,
  roundNameInGroup,
  scheduleSections,
  stageLabel,
  swissRounds,
  swissStandings,
  tournamentStages
} from "./tournament-stages.ts";
import type { BracketMatch, BracketSlot } from "./tournament-bracket-data";
import type { GroupFormat, PublicTournamentGroup } from "./tournament-group-data";

function group(groupId: string, groupName: string, format: GroupFormat, displayOrder: number, stageName = "Group stage"): PublicTournamentGroup {
  return { displayOrder, format, groupId, groupName, stageName, teams: [], tournamentId: "t" };
}

function stageMatch(stageName: string | null, scheduledAt: string | null, groupId: string | null = null) {
  return { groupId, scheduledAt, stageName };
}

function slot(slotNumber: number, team: string): BracketSlot {
  return {
    isBye: false,
    label: team,
    logoUrl: null,
    seedNumber: null,
    slotNumber,
    sourceMatchId: null,
    sourceType: "manual",
    state: "team",
    teamId: team,
    teamName: team,
    teamSlug: null
  };
}

function series(id: string, roundNumber: number, teamA: string, teamB: string, winner: string | null, score: [number, number] = [2, 0]): BracketMatch {
  return {
    bestOf: 3,
    bracketPosition: null,
    bracketSection: null,
    groupId: "swiss",
    matchCode: id,
    matchId: id,
    roundName: `Round ${roundNumber}`,
    roundNumber,
    scheduledAt: `2026-08-1${roundNumber}T0${id.length}:00:00Z`,
    scoreA: score[0],
    scoreB: score[1],
    slots: [slot(1, teamA), slot(2, teamB)],
    stageName: "Group stage",
    status: "finished",
    winnerTeamId: winner,
    winnerTeamName: winner
  };
}

describe("tournamentStages", () => {
  it("draws each knockout group and the playoffs as separate brackets", () => {
    const groups = [group("a", "Alpha", "knockout", 1), group("b", "Beta", "knockout", 2)];
    const stages = bracketTabStages(tournamentStages([
      stageMatch("G1 · Alpha", null, "A"), stageMatch("G2 · Beta", null, "b"), stageMatch("Playoffs", null)
    ], groups));
    assert.deepEqual(stages.map(({ name, kind }) => [name, kind]), [
      ["G1 · Alpha", "bracket"], ["G2 · Beta", "bracket"], ["Playoffs", "bracket"]
    ]);
    assert.equal(defaultStage(stages)?.name, "Playoffs");
  });

  it("orders stages by their first match and tells group stages from brackets", () => {
    const groups = [group("b", "Group B", "gsl", 2), group("a", "Group A", "gsl", 1)];
    const stages = tournamentStages(
      [
        stageMatch("Playoffs", "2026-10-08T10:00:00Z"),
        stageMatch("Group stage", "2026-09-29T10:00:00Z", "A"),
        stageMatch("Seeding and last chance", "2026-10-03T12:00:00Z"),
        stageMatch("Group stage", "2026-09-30T10:00:00Z", "b")
      ],
      groups
    );

    assert.deepEqual(stages.map((stage) => [stage.name, stage.kind]), [
      ["Group stage", "groups"],
      ["Seeding and last chance", "bracket"],
      ["Playoffs", "bracket"]
    ]);
    assert.deepEqual(stages[0].groups.map((item) => item.groupName), ["Group A", "Group B"], "ids match ignoring case");
    assert.equal(defaultStage(stages)?.name, "Playoffs");
  });

  it("opens on the last stage when there are no playoffs", () => {
    const stages = tournamentStages([stageMatch("Group stage", "2026-01-01T00:00:00Z", "a"), stageMatch("Final", "2026-01-02T00:00:00Z")], [
      group("a", "Group A", "round_robin", 1)
    ]);

    assert.equal(defaultStage(stages)?.name, "Final");
    assert.equal(defaultStage([]), null);
  });

  it("names the database's default stage", () => {
    assert.equal(stageLabel("main"), "Main stage");
    assert.equal(stageLabel("Playoffs"), "Playoffs");
  });
});

describe("bracketTabStages", () => {
  it("leaves out matches entered without a stage", () => {
    const stages = tournamentStages([stageMatch(null, "2026-01-01T00:00:00Z"), stageMatch("Playoffs", "2026-01-02T00:00:00Z")], []);

    assert.deepEqual(bracketTabStages(stages).map((stage) => stage.name), ["Playoffs"]);
    assert.deepEqual(bracketTabStages(tournamentStages([stageMatch("main", null)], [])), []);
  });

  it("has nothing to draw for round-robin groups alone, which the standings show", () => {
    const roundRobin = tournamentStages([stageMatch("Group stage", null, "a")], [group("a", "Group A", "round_robin", 1)]);
    const swiss = tournamentStages([stageMatch("Group stage", null, "a")], [group("a", "Group stage", "swiss", 1)]);

    assert.deepEqual(bracketTabStages(roundRobin), []);
    assert.equal(bracketTabStages(swiss).length, 1);
  });
});

describe("round labels", () => {
  it("names the group once in the matches list", () => {
    assert.equal(matchRoundLabel({ groupName: "Group A", roundName: "Group A, decider match", roundNumber: 2 }), "Group A, decider match");
    assert.equal(matchRoundLabel({ groupName: "Group stage", roundName: "Round 3 (1-1)", roundNumber: 3 }), "Group stage · Round 3 (1-1)");
    assert.equal(matchRoundLabel({ groupName: null, roundName: null, roundNumber: 0 }), "Round 1");
    assert.equal(matchRoundLabel({ groupName: "Group A", roundName: "Group A · Round 1", roundNumber: 1 }), "Group A · Round 1");
  });

  it("drops the group from a round inside the group's own box", () => {
    assert.equal(roundNameInGroup("Group A, winners' match", "Group A"), "Winners' match");
    assert.equal(roundNameInGroup("Group A · Round 2", "Group A"), "Round 2");
    assert.equal(roundNameInGroup("Upper bracket final", "Group A"), "Upper bracket final");
    assert.equal(roundNameInGroup(null, "Group A"), null);
  });
});

describe("bracketParts", () => {
  function single(id: string, roundName: string, roundNumber = 1, scheduledAt = `2026-10-0${id.length}T10:00:00Z`): BracketMatch {
    return { ...series(id, roundNumber, "A", "B", "A"), groupId: null, roundName, scheduledAt, stageName: "Seeding and last chance" };
  }

  it("draws side-by-side seeding and elimination matches as one column each", () => {
    const parts = bracketParts([
      single("a", "Elimination match", 1, "2026-10-03T12:00:00Z"),
      single("bb", "Seeding match", 1, "2026-10-03T09:00:00Z"),
      single("ccc", "Elimination match", 1, "2026-10-03T15:00:00Z"),
      single("dddd", "Seeding match", 1, "2026-10-03T10:00:00Z")
    ]);

    assert.deepEqual(
      parts.map((part) => [part.roundName, part.matches.map((match) => match.matchId)]),
      [["Seeding match", ["bb", "dddd"]], ["Elimination match", ["a", "ccc"]]]
    );
  });

  it("keeps a bracket of several rounds, or one round with one name, whole", () => {
    const rounds = [single("a", "Round 1"), single("bb", "Round 1"), single("ccc", "Final", 2)];

    assert.deepEqual(bracketParts(rounds).map((part) => [part.roundName, part.matches.length]), [[null, 3]]);
    assert.equal(bracketParts([single("a", "Elimination match"), single("bb", "Elimination match")]).length, 1);
  });
});

describe("swissRounds", () => {
  it("splits each round into pools by the record before it, best first", () => {
    const rounds = swissRounds([
      series("a", 1, "Spirit", "Yandex", "Spirit"),
      series("bb", 1, "Liquid", "Aurora", "Aurora"),
      series("ccc", 2, "Yandex", "Liquid", "Liquid"),
      series("dddd", 2, "Spirit", "Aurora", null, [1, 0]),
      series("eeeee", 3, "Spirit", "Liquid", "Liquid")
    ]);

    assert.deepEqual(
      rounds.map((round) => [round.roundNumber, round.pools.map((pool) => [pool.record, pool.matches.map((match) => match.matchId)])]),
      [
        [1, [[{ losses: 0, wins: 0 }, ["a", "bb"]]]],
        [2, [[{ losses: 0, wins: 1 }, ["dddd"]], [{ losses: 1, wins: 0 }, ["ccc"]]]],
        // Spirit is 2-0 (the 1-0 series counts by its score), Liquid 1-1: a pairing the data cannot explain.
        [3, [[null, ["eeeee"]]]]
      ]
    );
  });

  it("ranks a Swiss table by record, so an unbeaten team leads one with a loss", () => {
    const rows = [
      { matchLosses: 1, matchWins: 4, rank: 1, team: "Nigma" },
      { matchLosses: 0, matchWins: 4, rank: 2, team: "Vision" },
      { matchLosses: 1, matchWins: 4, rank: 3, team: "Liquid" },
      { matchLosses: 4, matchWins: 0, rank: 4, team: "Huligani" }
    ];

    assert.deepEqual(
      swissStandings(rows).map((row) => [row.rank, row.team]),
      [[1, "Vision"], [2, "Nigma"], [3, "Liquid"], [4, "Huligani"]]
    );
    assert.equal(rows[0].rank, 1, "the input is left alone");
  });

  it("leaves a draw out of both records", () => {
    const rounds = swissRounds([series("a", 1, "Spirit", "Yandex", null, [1, 1]), series("bb", 2, "Spirit", "Yandex", "Spirit")]);

    assert.deepEqual(rounds[1].pools[0].record, { losses: 0, wins: 0 });
  });
});

describe("played tournament formats", () => {
  it("uses the actual playoff field, even when six teams qualify per group or a team skips a round", () => {
    const match = (stage: string, a: string, b: string | null, group: string | null = null) => ({
      ...stageMatch(stage, null, group), teamA: { id: a }, teamB: { id: b }
    });
    const field = playoffTeamIds([
      match("Group stage", "out", "a", "group-a"),
      match("Tiebreakers", "other", "b"),
      match("Playoffs", "in-group", "out", "group-b"),
      match("Playoffs", "A", "B"),
      match("Playoffs", "C", "D"),
      match("Playoffs", "E", null),
      match("Playoffs", "F", "a")
    ]);
    assert.deepEqual([...field], ["a", "b", "c", "d", "e", "f"]);
    assert.equal(playoffTeamIds([match("Group stage", "a", "b")]).size, 0);
  });

  it("keeps all stages separate and limits the whole schedule, putting live matches first", () => {
    const matches = ["Group stage", "Playoffs", "Tiebreakers", "Playoffs"].map((stage, index) => ({
      ...stageMatch(stage, null), index, status: index === 3 ? "live" : "finished"
    }));
    const sections = scheduleSections(matches, 3);
    assert.deepEqual(sections.map((part) => part.stage), ["Playoffs", "Group stage"]);
    assert.deepEqual(sections.flatMap((part) => part.rows.map((match) => match.index)), [3, 1, 0]);
    assert.deepEqual(scheduleSections(matches, 4).flatMap((part) => part.rows).map((match) => match.index).sort((a, b) => a - b),
      [0, 1, 2, 3]);
  });
});

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { BAND_GAP_ROWS, layoutBracket } from "./bracket-layout.ts";
import type { BracketMatch, BracketSection, BracketSlot } from "./tournament-bracket-data";

type Source = { from: string; type: "winner" | "loser" } | null;

function slot(slotNumber: number, team: string, source: Source): BracketSlot {
  return {
    isBye: false,
    label: team,
    logoUrl: null,
    seedNumber: null,
    slotNumber,
    sourceMatchId: source?.from ?? null,
    sourceType: source?.type ?? "manual",
    state: "team",
    teamId: team,
    teamName: team,
    teamSlug: null
  };
}

function match(
  id: string,
  section: BracketSection | null,
  roundNumber: number,
  roundName: string,
  [teamA, sourceA]: [string, Source],
  [teamB, sourceB]: [string, Source]
): BracketMatch {
  return {
    bestOf: 3,
    bracketPosition: null,
    bracketSection: section,
    groupId: null,
    matchCode: id,
    matchId: id,
    roundName,
    roundNumber,
    scheduledAt: null,
    scoreA: 2,
    scoreB: 0,
    slots: [slot(1, teamA, sourceA), slot(2, teamB, sourceB)],
    stageName: "Playoffs",
    status: "finished",
    winnerTeamId: teamA,
    winnerTeamName: teamA
  };
}

const W = (from: string): Source => ({ from, type: "winner" });
const L = (from: string): Source => ({ from, type: "loser" });

/** The International 2026 playoffs: eight teams in the upper bracket, lower bracket in four rounds. */
const theInternational: BracketMatch[] = [
  match("uq1", "upper", 1, "Upper bracket quarterfinals", ["Spirit", null], ["Iron Wing", null]),
  match("uq2", "upper", 1, "Upper bracket quarterfinals", ["Vision", null], ["BetBoom", null]),
  match("uq3", "upper", 1, "Upper bracket quarterfinals", ["Yandex", null], ["Liquid", null]),
  match("uq4", "upper", 1, "Upper bracket quarterfinals", ["Nigma", null], ["Falcons", null]),
  match("lr1", "lower", 1, "Lower bracket round 1", ["BetBoom", L("uq2")], ["Iron Wing", L("uq1")]),
  match("lr2", "lower", 1, "Lower bracket round 1", ["Liquid", L("uq3")], ["Falcons", L("uq4")]),
  match("us1", "upper", 2, "Upper bracket semifinals", ["Spirit", W("uq1")], ["Vision", W("uq2")]),
  match("us2", "upper", 2, "Upper bracket semifinals", ["Yandex", W("uq3")], ["Nigma", W("uq4")]),
  match("lq1", "lower", 2, "Lower bracket quarterfinals", ["Liquid", W("lr2")], ["Spirit", L("us1")]),
  match("lq2", "lower", 2, "Lower bracket quarterfinals", ["BetBoom", W("lr1")], ["Nigma", L("us2")]),
  match("uf", "upper", 3, "Upper bracket final", ["Vision", W("us1")], ["Yandex", W("us2")]),
  match("ls", "lower", 3, "Lower bracket semifinals", ["Spirit", W("lq1")], ["BetBoom", W("lq2")]),
  match("lf", "lower", 4, "Lower bracket final", ["Spirit", W("ls")], ["Yandex", L("uf")]),
  match("gf", "grand_final", 1, "Grand final", ["Spirit", W("lf")], ["Vision", W("uf")])
];

function nodesById(matches: BracketMatch[]) {
  const layout = layoutBracket(matches);
  return { layout, node: (id: string) => layout.nodes.find((candidate) => candidate.match.matchId === id)! };
}

describe("layoutBracket", () => {
  it("lines the upper-bracket final up with the lower-bracket final and puts the grand final after both", () => {
    const { layout, node } = nodesById(theInternational);

    assert.deepEqual(
      ["uq1", "us1", "uf", "lr1", "lq1", "ls", "lf", "gf"].map((id) => node(id).column),
      [0, 1, 3, 0, 1, 2, 3, 4]
    );
    assert.equal(layout.columns, 5);
    assert.equal(node("gf").band, "finals");
  });

  it("places each match level with the matches whose winners it takes", () => {
    const { node } = nodesById(theInternational);

    assert.equal(node("us1").row, (node("uq1").row + node("uq2").row) / 2);
    assert.equal(node("uf").row, (node("us1").row + node("us2").row) / 2);
    assert.equal(node("gf").row, (node("uf").row + node("lf").row) / 2);
    assert.ok(node("lr1").row >= 4 + BAND_GAP_ROWS, "the lower bracket starts under the upper one");
  });

  it("draws winners moving on, not the drops to the lower bracket", () => {
    const { layout } = nodesById(theInternational);
    const edges = layout.edges.map((edge) => `${edge.from}>${edge.to}:${edge.slotIndex}`);

    assert.ok(edges.includes("uq1>us1:0"));
    assert.ok(edges.includes("lr2>lq1:0"));
    assert.ok(edges.includes("uf>gf:1"));
    assert.ok(edges.includes("lf>gf:0"));
    assert.ok(!edges.some((edge) => edge.startsWith("us1>lq1")), "a loser's drop is not drawn");
    assert.equal(edges.length, 13, "6 in the upper bracket, 5 in the lower, 2 into the grand final");
  });

  it("names each band's columns after its rounds", () => {
    const { layout } = nodesById(theInternational);
    const labels = layout.headers.map((header) => header.label);

    assert.deepEqual(
      labels.toSorted((left, right) => left.localeCompare(right)),
      [
        "Grand final",
        "Lower bracket final",
        "Lower bracket quarterfinals",
        "Lower bracket round 1",
        "Lower bracket semifinals",
        "Upper bracket final",
        "Upper bracket quarterfinals",
        "Upper bracket semifinals"
      ]
    );
  });

  it("keeps a single-elimination bracket in one band with the third-place match under the final", () => {
    const { layout, node } = nodesById([
      match("s1", null, 1, "Semifinals", ["A", null], ["B", null]),
      match("s2", null, 1, "Semifinals", ["C", null], ["D", null]),
      match("f", null, 2, "Final", ["A", W("s1")], ["C", W("s2")]),
      match("t", "third_place", 1, "Third-place match", ["B", L("s1")], ["D", L("s2")])
    ]);

    assert.equal(node("f").column, 1);
    assert.equal(node("f").row, 0.5);
    assert.equal(node("t").column, 1);
    assert.ok(node("t").row > node("s2").row);
    assert.equal(layout.edges.length, 2);
  });

  it("stacks matches without sources by their order instead of overlapping them", () => {
    const { node } = nodesById([
      match("a", null, 1, "Round 1", ["A", null], ["B", null]),
      match("b", null, 1, "Round 1", ["C", null], ["D", null]),
      match("c", null, 2, "Round 2", ["A", null], ["C", null]),
      match("d", null, 2, "Round 2", ["B", null], ["D", null])
    ]);

    assert.notEqual(node("c").row, node("d").row);
    assert.notEqual(node("a").row, node("b").row);
  });
});

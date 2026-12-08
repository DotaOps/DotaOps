import type { BracketMatch, BracketSection } from "@/lib/tournament-bracket-data";

/**
 * Places a playoff stage's matches the way bracket pages draw them: the upper (or only) bracket on top, the lower
 * bracket under it, the grand final to the right of both, and a third-place match under the final it belongs to.
 *
 * Positions come from the bracket itself, not from dates: a match sits level with the matches whose winners it takes
 * (from its slots' winner sources), and an upper-bracket round shares a column with the lower-bracket round its losers
 * drop into, so the upper-bracket final lines up with the lower-bracket final.
 */

export type BracketBand = "upper" | "lower" | "finals";

export interface BracketNode {
  band: BracketBand;
  /** 0-based column from the left. */
  column: number;
  match: BracketMatch;
  /** The match's top, in rows from the top of the whole bracket (a row is one match and the gap under it). */
  row: number;
}

export interface BracketEdge {
  from: string;
  /** Which slot of the target the winner fills: 0 for the top one, 1 for the bottom one. */
  slotIndex: number;
  to: string;
}

export interface BracketHeader {
  column: number;
  label: string;
  /** The header sits just above this row: the top of its band, or of the third-place match. */
  row: number;
}

export interface BracketLayout {
  columns: number;
  edges: BracketEdge[];
  headers: BracketHeader[];
  nodes: BracketNode[];
  /** The rows the bracket spans, including the gap between the bands. */
  rows: number;
}

/** Rows left between the upper and the lower bracket, for the lower bracket's headers. */
export const BAND_GAP_ROWS = 0.5;

function bandOf(section: BracketSection | null): BracketBand {
  if (section === "lower") {
    return "lower";
  }

  return section === "grand_final" || section === "third_place" ? "finals" : "upper";
}

function byPosition(left: BracketMatch, right: BracketMatch) {
  return (
    left.roundNumber - right.roundNumber ||
    (left.bracketPosition ?? 9999) - (right.bracketPosition ?? 9999) ||
    (left.scheduledAt ?? "").localeCompare(right.scheduledAt ?? "") ||
    left.matchId.localeCompare(right.matchId)
  );
}

function roundsOf(matches: BracketMatch[]) {
  return [...new Set(matches.map((match) => match.roundNumber))].sort((left, right) => left - right);
}

/** Each match's winner sources inside the stage, by slot. */
function winnerFeeders(matches: BracketMatch[]) {
  const ids = new Set(matches.map((match) => match.matchId));
  const feeders = new Map<string, { slotIndex: number; sourceId: string }[]>();

  for (const match of matches) {
    feeders.set(
      match.matchId,
      match.slots
        .slice(0, 2)
        .map((slot, slotIndex) => ({ slot, slotIndex }))
        .filter(({ slot }) => slot.sourceType === "winner" && slot.sourceMatchId !== null && ids.has(slot.sourceMatchId))
        .map(({ slot, slotIndex }) => ({ slotIndex, sourceId: slot.sourceMatchId as string }))
    );
  }

  return feeders;
}

/**
 * Rows for one band: a match takes the average row of the same-band matches whose winners it takes, and a match fed
 * by none takes the next free row. Matches are visited from the band's last round back through its feeders, top slot
 * first, so connector lines do not cross.
 */
function bandRows(matches: BracketMatch[], feeders: Map<string, { slotIndex: number; sourceId: string }[]>) {
  const inBand = new Map(matches.map((match) => [match.matchId, match]));
  const consumed = new Set<string>();
  for (const match of matches) {
    for (const feeder of feeders.get(match.matchId) ?? []) {
      if (inBand.has(feeder.sourceId)) {
        consumed.add(feeder.sourceId);
      }
    }
  }

  const rows = new Map<string, number>();
  let nextRow = 0;

  const place = (match: BracketMatch): number => {
    const known = rows.get(match.matchId);
    if (known !== undefined) {
      return known;
    }

    rows.set(match.matchId, Number.NaN); // guards against a cycle in bad data
    const sameBand = (feeders.get(match.matchId) ?? [])
      .filter((feeder) => inBand.has(feeder.sourceId))
      .sort((left, right) => left.slotIndex - right.slotIndex)
      .map((feeder) => place(inBand.get(feeder.sourceId) as BracketMatch))
      .filter((row) => Number.isFinite(row));
    const row = sameBand.length > 0 ? sameBand.reduce((sum, value) => sum + value, 0) / sameBand.length : nextRow++;
    rows.set(match.matchId, row);
    return row;
  };

  const ordered = [...matches].sort(byPosition);
  const roots = ordered.filter((match) => !consumed.has(match.matchId));
  // The last round's matches first, so the tree hangs from the final; earlier roots (dead ends in bad data) follow.
  for (const root of [...roots].sort((left, right) => right.roundNumber - left.roundNumber || byPosition(left, right))) {
    place(root);
  }
  for (const match of ordered) {
    place(match);
  }

  return rows;
}

/** Pushes matches of one column apart so that no two overlap. */
function separate(nodes: BracketNode[]) {
  const byColumn = new Map<string, BracketNode[]>();
  for (const node of nodes) {
    const key = `${node.band}:${node.column}`;
    byColumn.set(key, [...(byColumn.get(key) ?? []), node]);
  }

  for (const column of byColumn.values()) {
    column.sort((left, right) => left.row - right.row);
    for (let index = 1; index < column.length; index++) {
      column[index].row = Math.max(column[index].row, column[index - 1].row + 1);
    }
  }
}

export function layoutBracket(matches: BracketMatch[]): BracketLayout {
  const feeders = winnerFeeders(matches);
  const upper = matches.filter((match) => bandOf(match.bracketSection) === "upper");
  const lower = matches.filter((match) => bandOf(match.bracketSection) === "lower");
  const finals = matches.filter((match) => bandOf(match.bracketSection) === "finals");

  // Columns. The lower bracket takes one column per round; an upper-bracket round takes the column of the
  // lower-bracket round its losers drop into, and always comes after the previous upper-bracket round.
  const lowerRounds = roundsOf(lower);
  const lowerColumn = new Map(lowerRounds.map((round, index) => [round, index]));
  const dropsInto = new Map<string, number>();
  for (const match of lower) {
    match.slots.forEach((slot) => {
      if (slot.sourceType === "loser" && slot.sourceMatchId) {
        dropsInto.set(slot.sourceMatchId, lowerColumn.get(match.roundNumber) ?? 0);
      }
    });
  }

  const upperColumn = new Map<number, number>();
  let previous = -1;
  for (const round of roundsOf(upper)) {
    const drops = upper
      .filter((match) => match.roundNumber === round)
      .map((match) => dropsInto.get(match.matchId))
      .filter((column): column is number => column !== undefined);
    const column = Math.max(previous + 1, drops.length > 0 ? Math.min(...drops) : previous + 1);
    upperColumn.set(round, column);
    previous = column;
  }

  const lastColumn = Math.max(-1, ...upperColumn.values(), ...lowerColumn.values());

  // Rows.
  const upperRows = bandRows(upper, feeders);
  const lowerRows = bandRows(lower, feeders);
  const nodes: BracketNode[] = [
    ...upper.map((match) => ({
      band: "upper" as const,
      column: upperColumn.get(match.roundNumber) ?? 0,
      match,
      row: upperRows.get(match.matchId) ?? 0
    })),
    ...lower.map((match) => ({
      band: "lower" as const,
      column: lowerColumn.get(match.roundNumber) ?? 0,
      match,
      row: lowerRows.get(match.matchId) ?? 0
    }))
  ];
  separate(nodes);

  const upperHeight = Math.max(0, ...nodes.filter((node) => node.band === "upper").map((node) => node.row + 1));
  const lowerTop = upper.length > 0 && lower.length > 0 ? upperHeight + BAND_GAP_ROWS : 0;
  for (const node of nodes) {
    if (node.band === "lower") {
      node.row += lowerTop;
    }
  }

  const nodeById = new Map(nodes.map((node) => [node.match.matchId, node]));
  const grandFinals = finals.filter((match) => match.bracketSection === "grand_final").sort(byPosition);
  const thirdPlace = finals.filter((match) => match.bracketSection === "third_place").sort(byPosition);
  const grandFinalColumn = lastColumn + 1;

  grandFinals.forEach((match, index) => {
    const fedRows = (feeders.get(match.matchId) ?? [])
      .map((feeder) => nodeById.get(feeder.sourceId)?.row)
      .filter((row): row is number => row !== undefined);
    const row = fedRows.length > 0 ? fedRows.reduce((sum, value) => sum + value, 0) / fedRows.length : 0;
    const node: BracketNode = { band: "finals", column: grandFinalColumn, match, row: row + index };
    nodes.push(node);
    nodeById.set(match.matchId, node);
  });

  // A third-place match goes under the last match of the main bracket.
  const finalNode = nodes
    .filter((node) => node.band === "upper")
    .sort((left, right) => right.column - left.column || left.row - right.row)[0];
  const allRows = () => Math.max(0, ...nodes.map((node) => node.row + 1));
  thirdPlace.forEach((match, index) => {
    const node: BracketNode = {
      band: "finals",
      column: finalNode?.column ?? 0,
      match,
      row: allRows() + BAND_GAP_ROWS + index
    };
    nodes.push(node);
  });

  // Connectors: a winner moving on within its band or into the grand final. Drops to the lower bracket and the
  // third-place match are left out, as bracket pages do.
  const edges: BracketEdge[] = [];
  for (const node of nodes) {
    if (node.match.bracketSection === "third_place") {
      continue;
    }
    for (const feeder of feeders.get(node.match.matchId) ?? []) {
      const source = nodeById.get(feeder.sourceId);
      if (source && source.column < node.column) {
        edges.push({ from: feeder.sourceId, slotIndex: feeder.slotIndex, to: node.match.matchId });
      }
    }
  }

  // Headers: each band's round names over its columns; the grand final's over the upper bracket's, and the
  // third-place match's right above it.
  const headers: BracketHeader[] = [];
  const addHeader = (column: number, label: string, row: number) => {
    if (!headers.some((header) => header.column === column && header.row === row)) {
      headers.push({ column, label, row });
    }
  };
  for (const node of [...nodes].sort((left, right) => byPosition(left.match, right.match))) {
    const label = node.match.roundName ?? `Round ${node.match.roundNumber}`;
    if (node.band === "upper") {
      addHeader(node.column, label, 0);
    } else if (node.band === "lower") {
      addHeader(node.column, label, lowerTop);
    } else if (node.match.bracketSection === "third_place") {
      addHeader(node.column, label, node.row);
    } else {
      addHeader(node.column, label, 0);
    }
  }

  return {
    columns: Math.max(0, ...nodes.map((node) => node.column + 1)),
    edges,
    headers,
    nodes,
    rows: allRows()
  };
}

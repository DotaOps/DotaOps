import type { GameItemRef, GamePlayer, GameSide, PublicGame } from "./public-game-data";

/**
 * The scoreboard of the public game page: the players of each side, the side totals and the item slots. Pure, so it is
 * unit-tested directly.
 */

export const TOTAL_KEYS = [
  "kills",
  "deaths",
  "assists",
  "lastHits",
  "denies",
  "gpm",
  "xpm",
  "netWorth",
  "heroDamage",
  "towerDamage",
  "healing"
] as const;

export type TotalKey = (typeof TOTAL_KEYS)[number];

export type SideTotals = Record<TotalKey, number | null>;

/** The players of a side, by slot. */
export function playersOfSide(players: readonly GamePlayer[], side: GameSide) {
  return players.filter((player) => player.side === side).sort((a, b) => a.slot - b.slot);
}

/**
 * The sum of each value over the side's players. A sum is `null` when the side has no players or any player's value is
 * missing: a sum of the known values would read as the whole side's total, and missing is never zero.
 */
export function sideTotals(players: readonly GamePlayer[]): SideTotals {
  const totals = {} as SideTotals;

  for (const key of TOTAL_KEYS) {
    let sum: number | null = players.length > 0 ? 0 : null;

    for (const player of players) {
      const value = player[key];
      sum = sum === null || value === null ? null : sum + value;
    }

    totals[key] = sum;
  }

  return totals;
}

export interface ItemSlot {
  item: GameItemRef | null;
  kind: "main" | "backpack" | "neutral";
  /** A stable key for the slot (an item can appear twice). */
  slotKey: string;
}

/**
 * The ten inventory slots of a player in Dota's order: six main slots, three backpack slots and the neutral slot.
 * `null` when the player row has no items at all (then the page shows a dash, not ten empty slots).
 */
export function itemSlots(items: GamePlayer["items"]): ItemSlot[] | null {
  if (!items) {
    return null;
  }

  return [
    ...Array.from({ length: 6 }, (_, index) => ({
      item: items.main[index] ?? null,
      kind: "main" as const,
      slotKey: `main-${index}`
    })),
    ...Array.from({ length: 3 }, (_, index) => ({
      item: items.backpack[index] ?? null,
      kind: "backpack" as const,
      slotKey: `backpack-${index}`
    })),
    { item: items.neutral, kind: "neutral" as const, slotKey: "neutral" }
  ];
}

/** Whether a side won: from the game's winner, else from the players' own outcome. `null` when unknown. */
export function sideWon(game: Pick<PublicGame, "players" | "winnerSide">, side: GameSide) {
  if (game.winnerSide) {
    return game.winnerSide === side;
  }

  const outcomes = playersOfSide(game.players, side)
    .map((player) => player.won)
    .filter((won): won is boolean => won !== null);

  return outcomes.length > 0 && outcomes.every((won) => won === outcomes[0]) ? outcomes[0] : null;
}

/** The player on a slot, if the game has it. */
export function playerBySlot(players: readonly GamePlayer[], slot: number | null) {
  return slot === null ? null : (players.find((player) => player.slot === slot) ?? null);
}

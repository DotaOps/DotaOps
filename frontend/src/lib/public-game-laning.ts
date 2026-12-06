import type { GameLane, GameLaneName, GameLaning, GameObjective, GamePlayer, PublicGame } from "./public-game-data";
import { sideLabel } from "./public-game-format.ts";

/**
 * The laning section of the public game page: lane cards, the players outside the lanes, and first blood. Pure, so it
 * is unit-tested directly.
 */

const LANE_NAMES: Record<GameLaneName, string> = {
  BOT: "Bottom lane",
  MID: "Middle lane",
  TOP: "Top lane"
};

export function laneTitle(lane: GameLaneName) {
  return LANE_NAMES[lane];
}

export interface LaneVerdictView {
  /** "Radiant won", "Dire won", "Even" or "No verdict". */
  label: string;
  /** Why there is no verdict; `null` when there is one. */
  reason: string | null;
  tone: "radiant" | "dire" | "even" | "none";
}

/**
 * The verdict of a lane as the card shows it. The API decides the verdict (metric dictionary); without one, the reason
 * follows the API's rule: a side is missing, the sides are uneven, or the gold at minute 10 is missing.
 */
export function laneVerdictView(lane: GameLane): LaneVerdictView {
  switch (lane.verdict) {
    case "RADIANT":
      return { label: "Radiant won", reason: null, tone: "radiant" };
    case "DIRE":
      return { label: "Dire won", reason: null, tone: "dire" };
    case "EVEN":
      return { label: "Even", reason: null, tone: "even" };
  }

  let reason: string;

  if (lane.radiantSlots.length === 0 || lane.direSlots.length === 0) {
    reason = `Only ${lane.radiantSlots.length === 0 ? "Dire" : "Radiant"} played this lane.`;
  } else if (lane.radiantSlots.length !== lane.direSlots.length) {
    reason = `Uneven lane: ${lane.radiantSlots.length} against ${lane.direSlots.length}.`;
  } else if (lane.goldDiff10 === null) {
    reason = "Gold at minute 10 is missing.";
  } else {
    reason = "No verdict for this lane.";
  }

  return { label: "No verdict", reason, tone: "none" };
}

export interface LaneCardView {
  dire: GamePlayer[];
  lane: GameLane;
  radiant: GamePlayer[];
  title: string;
  verdict: LaneVerdictView;
}

function playersOn(players: readonly GamePlayer[], slots: readonly number[]) {
  return slots.flatMap((slot) => players.find((player) => player.slot === slot) ?? []);
}

/** One card per lane in the API's order (top, mid, bot), with the players on each side. */
export function laneCards(laning: GameLaning, players: readonly GamePlayer[]): LaneCardView[] {
  return laning.lanes.map((lane) => ({
    dire: playersOn(players, lane.direSlots),
    lane,
    radiant: playersOn(players, lane.radiantSlots),
    title: laneTitle(lane.lane),
    verdict: laneVerdictView(lane)
  }));
}

/** Junglers, roamers and players without a lane, Radiant first. */
export function unlanedPlayers(laning: GameLaning, players: readonly GamePlayer[]) {
  const list = playersOn(players, laning.unlaned);
  return {
    dire: list.filter((player) => player.side === "DIRE"),
    radiant: list.filter((player) => player.side === "RADIANT")
  };
}

/** The lane a player is in (`null` for junglers and roamers), from the lane cards. */
export function laneOfPlayer(laning: GameLaning, slot: number): GameLaneName | null {
  return (
    laning.lanes.find((lane) => lane.radiantSlots.includes(slot) || lane.direSlots.includes(slot))?.lane ?? null
  );
}

export interface FirstBloodView {
  /** The player who drew first blood, when known. */
  player: GamePlayer | null;
  seconds: number | null;
  sideText: string | null;
}

/**
 * First blood: the time from the game, the player from the `first_blood` objective, else from the player who has
 * `firstbloodClaimed`.
 */
export function firstBlood(
  game: Pick<PublicGame, "firstBloodSeconds" | "players">,
  objectives: readonly GameObjective[]
): FirstBloodView {
  const objective = objectives.find((entry) => entry.objective === "first_blood") ?? null;
  const fromObjective =
    objective?.playerSlot != null ? (game.players.find((player) => player.slot === objective.playerSlot) ?? null) : null;
  const player = fromObjective ?? game.players.find((entry) => entry.vision?.firstbloodClaimed === true) ?? null;
  const side = player?.side ?? objective?.side ?? null;

  return {
    player,
    seconds: game.firstBloodSeconds ?? (objective ? objective.timeSeconds : null),
    sideText: side ? sideLabel(side) : null
  };
}

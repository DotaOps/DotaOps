import type { TeamMemberRole } from "./team-data";

export const playingPositions: TeamMemberRole[] = ["carry", "mid", "offlane", "support", "hard_support"];

export function playingPosition(role?: TeamMemberRole | null) {
  if (role === "roamer") return "support";
  return role && playingPositions.includes(role) ? role : null;
}

export function positionWarning(players: readonly { role?: TeamMemberRole | null }[]) {
  const positions = players.map((player) => playingPosition(player.role));
  if (positions.includes(null)) {
    return "Choose a playing position for every player, including players without an account. Coaches and substitutes need a playing position to enter.";
  }
  if (new Set(positions).size !== positions.length) {
    return "Each player must have a different position. Choose from Carry, Mid, Offlane, Soft support and Hard support. Roamer counts as Soft support.";
  }
  return null;
}

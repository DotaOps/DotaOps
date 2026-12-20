import type { TeamMemberRole } from "./team-data";

/**
 * Players on a team's roster who have no DotaOps account: a name, an optional nickname and an optional note
 * (`team_manual_players`, V26). Only the captain or an admin may add, edit or remove them (`TeamRosterService`).
 * The limits mirror the backend's request validation and the table's check constraints.
 */

export const MANUAL_PLAYER_NAME_MAX = 80;
export const MANUAL_PLAYER_NICKNAME_MAX = 80;
export const MANUAL_PLAYER_NOTE_MAX = 500;

export type ManualPlayerInput = {
  displayName: string;
  nickname: string;
  note: string;
  role?: TeamMemberRole;
};

export type ManualPlayerErrors = Partial<Record<keyof ManualPlayerInput, string>>;

/** The fields sent to the backend; an empty optional field is `null`, which clears it. */
export type ManualPlayerPayload = {
  displayName?: string;
  nickname?: string | null;
  note?: string | null;
  role?: TeamMemberRole;
};

type ManualPlayerSource = { displayName: string; nickname: string | null; note: string | null; role?: TeamMemberRole | null };

export const EMPTY_MANUAL_PLAYER: ManualPlayerInput = { displayName: "", nickname: "", note: "" };

export function manualPlayerInputFrom(player: ManualPlayerSource): ManualPlayerInput {
  return { displayName: player.displayName, nickname: player.nickname ?? "", note: player.note ?? "", ...(player.role && { role: player.role }) };
}

export function validateManualPlayer(input: ManualPlayerInput): ManualPlayerErrors {
  const errors: ManualPlayerErrors = {};
  const name = input.displayName.trim();

  if (!name) {
    errors.displayName = "Enter the player's name.";
  } else if (name.length > MANUAL_PLAYER_NAME_MAX) {
    errors.displayName = `The name can be at most ${MANUAL_PLAYER_NAME_MAX} characters.`;
  }
  if (input.nickname.trim().length > MANUAL_PLAYER_NICKNAME_MAX) {
    errors.nickname = `The nickname can be at most ${MANUAL_PLAYER_NICKNAME_MAX} characters.`;
  }
  if (input.note.trim().length > MANUAL_PLAYER_NOTE_MAX) {
    errors.note = `The note can be at most ${MANUAL_PLAYER_NOTE_MAX} characters.`;
  }

  return errors;
}

/** The body of a create request. */
export function manualPlayerCreatePayload(input: ManualPlayerInput): ManualPlayerPayload {
  return {
    displayName: input.displayName.trim(),
    nickname: optional(input.nickname),
    ...(input.role && { role: input.role }),
    note: optional(input.note)
  };
}

/** Only the fields that differ from `player`; empty when nothing changed. */
export function manualPlayerPatch(player: ManualPlayerSource, input: ManualPlayerInput): ManualPlayerPayload {
  const patch: ManualPlayerPayload = {};
  const displayName = input.displayName.trim();
  const nickname = optional(input.nickname);
  const note = optional(input.note);

  if (displayName !== player.displayName) patch.displayName = displayName;
  if (nickname !== (player.nickname ?? null)) patch.nickname = nickname;
  if (note !== (player.note ?? null)) patch.note = note;

  if (input.role && input.role !== player.role) patch.role = input.role;
  return patch;
}

function optional(value: string) {
  return value.trim() || null;
}

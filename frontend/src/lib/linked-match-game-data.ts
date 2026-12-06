import {
  ApiRequestError,
  deleteApiAuthenticated,
  getApiAuthenticated,
  postApiAuthenticated,
  putApiAuthenticated
} from "@/lib/api";
import type { MatchImportStatus } from "@/lib/match-import-data";

/**
 * OpenDota games linked to a tournament series (#157): `/api/organizer/matches/{matchId}/games`.
 * Imports run in the backend worker; this client only links, picks sides and unlinks. Retry goes through
 * `retryMatchImportJob` in match-import-data, like standalone imports.
 */

/** `match_imports.error_code` values; unknown codes from a newer backend map to `null` text-wise. */
export type MatchImportErrorCode =
  | "MATCH_NOT_FOUND"
  | "RATE_LIMITED"
  | "PROVIDER_UNAVAILABLE"
  | "PROVIDER_TIMEOUT"
  | "INVALID_PROVIDER_RESPONSE"
  | "SIDE_RESOLUTION_FAILED"
  | "SIDE_CONFLICT"
  | "PROCESSING_ABANDONED";

/** How the worker decided which team played Radiant. */
export type LinkedGameSideSource = "opendota_team" | "roster" | "organizer";

export interface LinkedGameImport {
  attemptCount: number;
  errorCode: MatchImportErrorCode | null;
  id: string;
  /** When a queued import is due; in the future while it waits out a retry backoff. */
  nextAttemptAt: string | null;
  status: MatchImportStatus;
  updatedAt: string | null;
}

export interface LinkedMatchGame {
  direTeamId: string | null;
  dotaMatchId: string | null;
  durationSeconds: number | null;
  gameId: string;
  gameNumber: number;
  matchId: string;
  matchImport: LinkedGameImport | null;
  radiantTeamId: string | null;
  sideSource: LinkedGameSideSource | null;
  startedAt: string | null;
  status: string;
  winnerTeamId: string | null;
}

export interface LinkMatchGameInput {
  dotaMatchId: string;
  /** Omit for the next free game of the series. */
  gameNumber?: number;
  /** Omit to let the worker decide the sides. */
  radiantTeamId?: string;
}

const errorCodes: readonly MatchImportErrorCode[] = [
  "MATCH_NOT_FOUND",
  "RATE_LIMITED",
  "PROVIDER_UNAVAILABLE",
  "PROVIDER_TIMEOUT",
  "INVALID_PROVIDER_RESPONSE",
  "SIDE_RESOLUTION_FAILED",
  "SIDE_CONFLICT",
  "PROCESSING_ABANDONED"
];

const sideSources: readonly LinkedGameSideSource[] = ["opendota_team", "roster", "organizer"];

/** Matches the backend: 1–18 digits, surrounding spaces allowed, and not zero. */
export const DOTA_MATCH_ID_MAX_DIGITS = 18;

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function text(value: unknown, fallback = "") {
  return typeof value === "string" ? value : fallback;
}

function nullableText(value: unknown) {
  return typeof value === "string" && value.trim() ? value : null;
}

function nullableNumber(value: unknown) {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function importStatus(value: unknown): MatchImportStatus {
  const normalized = text(value).toLowerCase();

  return normalized === "queued" || normalized === "processing" || normalized === "ready" || normalized === "error"
    ? normalized
    : "error";
}

/** A known import error code, or null for none or one this frontend doesn't know. */
export function importErrorCode(value: unknown): MatchImportErrorCode | null {
  const normalized = text(value).toUpperCase();
  return errorCodes.find((code) => code === normalized) ?? null;
}

function sideSource(value: unknown): LinkedGameSideSource | null {
  const normalized = text(value).toLowerCase();
  return sideSources.find((source) => source === normalized) ?? null;
}

function mapImport(value: unknown): LinkedGameImport | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    attemptCount: nullableNumber(value.attemptCount) ?? 0,
    errorCode: importErrorCode(value.errorCode),
    id: text(value.id),
    nextAttemptAt: nullableText(value.nextAttemptAt),
    status: importStatus(value.status),
    updatedAt: nullableText(value.updatedAt)
  };
}

/** Maps one response row. The backend's `errorMessage` is deliberately dropped: the UI shows its own text per code. */
export function mapLinkedMatchGame(value: unknown): LinkedMatchGame | null {
  if (!isRecord(value) || typeof value.gameNumber !== "number") {
    return null;
  }

  return {
    direTeamId: nullableText(value.direTeamId),
    dotaMatchId: nullableText(value.dotaMatchId),
    durationSeconds: nullableNumber(value.durationSeconds),
    gameId: text(value.gameId),
    gameNumber: value.gameNumber,
    matchId: text(value.matchId),
    matchImport: mapImport(value.matchImport),
    radiantTeamId: nullableText(value.radiantTeamId),
    sideSource: sideSource(value.sideSource),
    startedAt: nullableText(value.startedAt),
    status: text(value.status, "scheduled").toLowerCase(),
    winnerTeamId: nullableText(value.winnerTeamId)
  };
}

function mapGames(value: unknown) {
  return (Array.isArray(value) ? value : [])
    .map(mapLinkedMatchGame)
    .filter((game): game is LinkedMatchGame => game !== null)
    .sort((left, right) => left.gameNumber - right.gameNumber);
}

function mapOne(value: unknown) {
  const game = mapLinkedMatchGame(value);

  if (!game) {
    throw new Error("The server sent an unexpected response.");
  }

  return game;
}

function gamesPath(matchId: string) {
  return `/organizer/matches/${encodeURIComponent(matchId)}/games`;
}

export async function listLinkedMatchGames(matchId: string) {
  return mapGames(await getApiAuthenticated<unknown>(gamesPath(matchId)));
}

export async function linkMatchGame(matchId: string, input: LinkMatchGameInput) {
  return mapOne(
    await postApiAuthenticated<unknown>(gamesPath(matchId), {
      dotaMatchId: input.dotaMatchId.trim(),
      gameNumber: input.gameNumber ?? null,
      radiantTeamId: input.radiantTeamId ?? null
    })
  );
}

/** Links games in playing order; they become the next free games of the series. */
export async function linkMatchSeries(matchId: string, dotaMatchIds: string[]) {
  return mapGames(
    await postApiAuthenticated<unknown>(`${gamesPath(matchId)}/series`, {
      dotaMatchIds: dotaMatchIds.map((id) => id.trim())
    })
  );
}

/** Records which team played Radiant; the backend queues the import again. */
export async function pickLinkedGameSides(matchId: string, gameNumber: number, radiantTeamId: string) {
  return mapOne(
    await putApiAuthenticated<unknown>(`${gamesPath(matchId)}/${gameNumber}/sides`, { radiantTeamId })
  );
}

/** Removes the game and its imported player rows. */
export async function unlinkMatchGame(matchId: string, gameNumber: number) {
  await deleteApiAuthenticated<unknown>(`${gamesPath(matchId)}/${gameNumber}`);
}

/* ---------- Pure helpers for the organizer UI ---------- */

/** Validation message for a Dota match id, or null when it's valid (or still empty). */
export function dotaMatchIdProblem(value: string) {
  const trimmed = value.trim();

  if (!trimmed) return null;
  if (!/^[0-9]+$/.test(trimmed)) return "Match IDs are digits only.";
  if (trimmed.length > DOTA_MATCH_ID_MAX_DIGITS || /^0+$/.test(trimmed)) return "That isn't a valid match ID.";
  return null;
}

/** Splits pasted ids (lines, commas or spaces) in playing order and checks them against the games left. */
export function parseSeriesMatchIds(value: string, freeGames: number): { error: string | null; ids: string[] } {
  const ids = value.split(/[\s,;]+/).map((item) => item.trim()).filter(Boolean);

  if (ids.length === 0) {
    return { error: null, ids };
  }

  const invalid = ids.find((id) => dotaMatchIdProblem(id) !== null);

  if (invalid) {
    return { error: `"${invalid.length > 24 ? `${invalid.slice(0, 24)}…` : invalid}" isn't a valid match ID.`, ids };
  }

  const duplicate = ids.find((id, index) => ids.indexOf(id) !== index);

  if (duplicate) {
    return { error: `Match ${duplicate} is listed twice.`, ids };
  }

  if (ids.length > freeGames) {
    return {
      error: freeGames === 0
        ? "Every game of this series is already linked."
        : `Only ${freeGames} ${freeGames === 1 ? "game is" : "games are"} left to link in this series.`,
      ids
    };
  }

  return { error: null, ids };
}

/** Game numbers 1..bestOf that have no OpenDota game linked yet. */
export function freeGameNumbers(games: LinkedMatchGame[], bestOf: number) {
  const taken = new Set(games.filter((game) => game.dotaMatchId).map((game) => game.gameNumber));
  return Array.from({ length: Math.max(bestOf, 0) }, (_, index) => index + 1).filter((number) => !taken.has(number));
}

/**
 * Game numbers a series link would get. The backend numbers them after the highest existing game and doesn't fill
 * gaps, so a gap left by an unlinked game is only reachable through a single link with an explicit number.
 */
export function seriesGameNumbers(games: LinkedMatchGame[], bestOf: number) {
  const highest = games.reduce((max, game) => Math.max(max, game.gameNumber), 0);
  return Array.from({ length: Math.max(bestOf - highest, 0) }, (_, index) => highest + index + 1);
}

export function isImportActive(game: LinkedMatchGame) {
  return game.matchImport?.status === "queued" || game.matchImport?.status === "processing";
}

/** The organizer can settle the sides: resolution failed, or the OpenDota teams contradicted the pick. */
export function needsSidePick(game: LinkedMatchGame) {
  return (
    game.matchImport?.status === "error" &&
    (game.matchImport.errorCode === "SIDE_RESOLUTION_FAILED" || game.matchImport.errorCode === "SIDE_CONFLICT")
  );
}

const errorText: Record<MatchImportErrorCode, string> = {
  INVALID_PROVIDER_RESPONSE: "OpenDota sent data for this game that couldn't be read. Retry later, or unlink it if it keeps failing.",
  MATCH_NOT_FOUND: "OpenDota has no game with this match ID. Check the ID; if the game just ended, retry in a few minutes.",
  PROCESSING_ABANDONED: "The import kept stalling and was stopped. Retry it.",
  PROVIDER_TIMEOUT: "OpenDota took too long to answer. Retry later.",
  PROVIDER_UNAVAILABLE: "OpenDota is temporarily unavailable. Retry later.",
  RATE_LIMITED: "OpenDota is limiting requests right now. Retry in a few minutes.",
  SIDE_CONFLICT:
    "The teams in this OpenDota game don't fit this series or the sides that were picked. Check the match ID, or pick the other side.",
  SIDE_RESOLUTION_FAILED: "DotaOps couldn't tell which team played Radiant. Pick the sides to finish the import."
};

/** User-facing text for a failed import; never the raw code or provider message. */
export function importErrorText(code: MatchImportErrorCode | null) {
  return code ? errorText[code] : "The import failed. Retry it, or unlink the game.";
}

const waitingText: Partial<Record<MatchImportErrorCode, string>> = {
  PROVIDER_TIMEOUT: "OpenDota was slow to answer",
  PROVIDER_UNAVAILABLE: "OpenDota was unavailable",
  RATE_LIMITED: "OpenDota is limiting requests"
};

/** Why a queued import is waiting, when it's in a retry backoff after a temporary provider failure. */
export function importWaitingText(matchImport: LinkedGameImport | null, now = Date.now()) {
  if (!matchImport || matchImport.status !== "queued" || !matchImport.errorCode) {
    return null;
  }

  const reason = waitingText[matchImport.errorCode] ?? "The last attempt failed";
  const due = matchImport.nextAttemptAt ? new Date(matchImport.nextAttemptAt).getTime() : NaN;

  return Number.isFinite(due) && due > now ? `${reason}; trying again automatically.` : `${reason}; trying again now.`;
}

export function sideSourceText(source: LinkedGameSideSource | null) {
  switch (source) {
    case "opendota_team":
      return "from OpenDota team IDs";
    case "roster":
      return "from the registered rosters";
    case "organizer":
      return "picked by an organizer";
    default:
      return null;
  }
}

/** Turns a failed link/pick/unlink call into one sentence for the organizer. */
export function linkedGameActionError(error: unknown, fallback: string) {
  if (error instanceof ApiRequestError) {
    switch (error.status) {
      case 400:
        // Our own checks run first; a 400 that slips through is about the id or the game number.
        return error.errors.some((item) => item.field?.toLowerCase().includes("dotamatchid"))
          ? "That isn't a valid match ID."
          : error.message || fallback;
      case 401:
        return "Your session expired. Sign in again.";
      case 403:
        return "Only the tournament's owner, its organizers or an admin can link games.";
      case 404:
        return "That game or match no longer exists. Reload the matches.";
      case 409:
        // Conflict messages are written for people ("Game 2 of this series is already linked.").
        return error.message || "Someone changed this series at the same time. Reload and try again.";
      case 429:
        return "You're linking games too quickly. Wait a moment and try again.";
      default:
        return error.status >= 500 ? "The server couldn't finish that. Try again in a moment." : error.message || fallback;
    }
  }

  return fallback;
}

export function formatDuration(seconds: number | null) {
  if (seconds === null || seconds <= 0) {
    return null;
  }

  const minutes = Math.floor(seconds / 60);
  return `${minutes}:${String(seconds % 60).padStart(2, "0")}`;
}

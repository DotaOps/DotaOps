import { getApiAuthenticated, postApiAuthenticated } from "@/lib/api";
import { importErrorCode, type MatchImportErrorCode } from "@/lib/linked-match-game-data";
import type { MatchImportStatus } from "@/lib/match-import-data";

/**
 * The worker fetches full details for recent games. History imports personal stats directly.
 */

/**
 * How much of a stored game is available: `full` = parsed (advanced metrics), `basic` = stored without a parse,
 * `waiting_for_parse` = the worker is waiting for OpenDota; null while nothing is stored yet.
 */
export type OwnImportDetail = "full" | "basic" | "waiting_for_parse";

export interface OwnMatchImport {
  completedAt: string | null;
  createdAt: string | null;
  detail: OwnImportDetail | null;
  dotaMatchId: string;
  errorCode: MatchImportErrorCode | null;
  gameStartedAt: string | null;
  id: string;
  status: MatchImportStatus;
}

export interface RecentMatchImportResult {
  alreadyImported: number;
  found: number;
  queued: number;
  requeued: number;
}

export interface MatchHistoryResult {
  imported: number;
  skipped: number;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function text(value: unknown) {
  return typeof value === "string" ? value : "";
}

function nullableText(value: unknown) {
  return typeof value === "string" && value.trim() ? value : null;
}

function count(value: unknown) {
  return typeof value === "number" && Number.isFinite(value) && value >= 0 ? value : 0;
}

function importStatus(value: unknown): MatchImportStatus {
  const normalized = text(value).toLowerCase();

  return normalized === "queued" || normalized === "processing" || normalized === "ready" || normalized === "error"
    ? normalized
    : "error";
}

function detail(value: unknown): OwnImportDetail | null {
  const normalized = text(value).toLowerCase();

  return normalized === "full" || normalized === "basic" || normalized === "waiting_for_parse" ? normalized : null;
}

export function mapOwnMatchImport(value: unknown): OwnMatchImport | null {
  if (!isRecord(value) || !nullableText(value.id) || !nullableText(value.dotaMatchId)) {
    return null;
  }

  return {
    completedAt: nullableText(value.completedAt),
    createdAt: nullableText(value.createdAt),
    detail: detail(value.detail),
    dotaMatchId: text(value.dotaMatchId),
    errorCode: importErrorCode(value.errorCode),
    gameStartedAt: nullableText(value.gameStartedAt),
    id: text(value.id),
    status: importStatus(value.status)
  };
}

export function mapRecentMatchImportResult(value: unknown): RecentMatchImportResult {
  const record = isRecord(value) ? value : {};

  return {
    alreadyImported: count(record.alreadyImported),
    found: count(record.found),
    queued: count(record.queued),
    requeued: count(record.requeued)
  };
}

export async function listOwnMatchImports() {
  const payload = await getApiAuthenticated<unknown>("/me/match-imports");

  return (Array.isArray(payload) ? payload : [])
    .map(mapOwnMatchImport)
    .filter((row): row is OwnMatchImport => row !== null);
}

export async function importRecentMatches() {
  return mapRecentMatchImportResult(await postApiAuthenticated<unknown>("/me/match-imports/recent", {}));
}

export async function importMatchHistory(): Promise<MatchHistoryResult> {
  const result = await postApiAuthenticated<unknown>("/me/match-imports/history", {});
  if (!isRecord(result) || typeof result.imported !== "number" || typeof result.skipped !== "number") {
    throw new Error("Invalid match history response.");
  }
  return { imported: count(result.imported), skipped: count(result.skipped) };
}

/** True while any import still has work to do, so the list is worth refreshing. */
export function hasPendingImports(rows: readonly OwnMatchImport[]) {
  return rows.some((row) => row.status === "queued" || row.status === "processing");
}

"use client";

import { useCallback, useEffect, useState } from "react";

import { SectionHeader } from "@/components/section-header";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import { ApiRequestError } from "@/lib/api";
import type { MatchImportErrorCode } from "@/lib/linked-match-game-data";
import type { MatchImportStatus } from "@/lib/match-import-data";
import {
  hasPendingImports,
  importRecentMatches,
  listOwnMatchImports,
  type OwnImportDetail,
  type OwnMatchImport,
  type RecentMatchImportResult
} from "@/lib/own-match-import-data";

const statusText: Record<MatchImportStatus, string> = {
  error: "Failed",
  processing: "Importing…",
  queued: "Queued",
  ready: "Imported"
};

const statusPill: Record<MatchImportStatus, string> = {
  error: "ui-pill ui-pill-accent",
  processing: "ui-pill ui-pill-warn",
  queued: "ui-pill ui-pill-warn",
  ready: "ui-pill ui-pill-ok"
};

const detailText: Record<OwnImportDetail, string> = {
  basic: "Basic stats only. OpenDota has no parsed replay for this game.",
  full: "Full stats, including laning, vision and fights.",
  waiting_for_parse: "Waiting for OpenDota to parse the replay."
};

const errorText: Partial<Record<MatchImportErrorCode, string>> = {
  INVALID_PROVIDER_RESPONSE: "OpenDota sent data DotaOps couldn't read.",
  MATCH_NOT_FOUND: "OpenDota doesn't have this game.",
  PROCESSING_ABANDONED: "The import kept stalling and was stopped.",
  PROVIDER_TIMEOUT: "OpenDota was too slow to answer.",
  PROVIDER_UNAVAILABLE: "OpenDota was unavailable.",
  RATE_LIMITED: "OpenDota was limiting requests."
};

function formatWhen(value: string | null) {
  if (!value) {
    return null;
  }

  return new Intl.DateTimeFormat("en", {
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    month: "short"
  }).format(new Date(value));
}

function actionError(error: unknown) {
  if (error instanceof ApiRequestError) {
    switch (error.status) {
      case 401:
        return "Your session expired. Sign in again.";
      case 403:
        return "Only player accounts can import their own matches.";
      case 409:
        // "Link your Steam account to import your matches." and similar are written for people.
        return error.message || "Link your Steam account to import your matches.";
      case 429:
        return error.message || "You imported your matches a moment ago. Try again in a few minutes.";
      case 503:
        return "OpenDota is temporarily unavailable. Try again later.";
      default:
        return "The import couldn't be started. Try again in a moment.";
    }
  }

  return "The import couldn't be started. Try again in a moment.";
}

function resultText(result: RecentMatchImportResult) {
  if (result.found === 0) {
    return null;
  }

  const parts = [`Found ${result.found} recent ${result.found === 1 ? "game" : "games"}.`];
  const started = result.queued + result.requeued;
  parts.push(started > 0 ? `${started} queued for import.` : "Nothing new to import.");
  if (result.alreadyImported > 0) {
    parts.push(`${result.alreadyImported} already imported.`);
  }

  return parts.join(" ");
}

function rowNote(row: OwnMatchImport) {
  if (row.status === "error") {
    return (row.errorCode && errorText[row.errorCode]) ?? "The import failed.";
  }

  return row.detail ? detailText[row.detail] : null;
}

/**
 * "Import my recent matches" (plan section 3.2): queues the player's last 50 public games and follows them while
 * the backend worker imports them.
 */
export function OwnMatchImportsPanel() {
  const [rows, setRows] = useState<OwnMatchImport[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [startError, setStartError] = useState<string | null>(null);
  const [result, setResult] = useState<RecentMatchImportResult | null>(null);
  const [busy, setBusy] = useState(false);

  const load = useCallback(async () => {
    try {
      setRows(await listOwnMatchImports());
      setLoadError(null);
    } catch {
      setLoadError("Your imports couldn't be loaded.");
    }
  }, []);

  useEffect(() => {
    Promise.resolve().then(load).catch(() => undefined);
  }, [load]);

  const pending = rows !== null && hasPendingImports(rows);

  useTournamentLiveRefresh({
    enabled: pending,
    hiddenIntervalMs: 60_000,
    intervalMs: 5_000,
    label: "own match imports",
    onRefresh: async () => {
      setRows(await listOwnMatchImports());
    }
  });

  async function start() {
    setBusy(true);
    setStartError(null);
    setResult(null);

    try {
      setResult(await importRecentMatches());
    } catch (caught) {
      setStartError(actionError(caught));
    } finally {
      await load();
      setBusy(false);
    }
  }

  const summary = result ? resultText(result) : null;
  const imported = rows?.filter((row) => row.status === "ready").length ?? 0;

  return (
    <section className="analytics-terminal-panel analytics-data-panel ops-panel own-imports">
      <SectionHeader
        eyebrow="Your matches"
        title="Import my recent matches"
        description="DotaOps fetches your last 50 public games from OpenDota. Recent games get full stats when OpenDota can parse their replay."
      />

      <div className="own-imports-actions">
        <button className="ui-button ui-button-primary" disabled={busy} onClick={() => void start()} type="button">
          {busy ? "Starting…" : "Import my recent matches"}
        </button>
        {rows !== null && rows.length > 0 ? (
          <span className="ui-muted">
            {imported} of {rows.length} imported{pending ? " · updating" : ""}
          </span>
        ) : null}
      </div>

      {startError ? <p className="ui-alert ui-alert-error" role="alert">{startError}</p> : null}
      {summary ? <p className="ui-alert ui-alert-success" role="status">{summary}</p> : null}
      {result && result.found === 0 ? (
        <div className="ui-alert" role="status">
          <strong>OpenDota shows no public games for your account.</strong>
          <p>
            In Dota 2, open Settings, then Options, then Social, and turn on <em>Expose Public Match Data</em>. Play a
            game, wait a few minutes, and try again.
          </p>
        </div>
      ) : null}

      {loadError ? (
        <p className="ui-alert ui-alert-error" role="alert">
          {loadError}{" "}
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => void load()} type="button">
            Try again
          </button>
        </p>
      ) : null}

      {rows === null && !loadError ? <span aria-hidden="true" className="ui-bone own-imports-bone" /> : null}

      {rows !== null && rows.length === 0 && !result ? (
        <p className="ui-muted">No imported matches yet. Import your recent games to fill your personal analytics.</p>
      ) : null}

      {rows !== null && rows.length > 0 ? (
        <ul className="own-imports-list">
          {rows.map((row) => (
            <li className="own-imports-row" key={row.id}>
              <span className="own-imports-id">Match {row.dotaMatchId}</span>
              <span className="ui-muted">{formatWhen(row.gameStartedAt ?? row.createdAt)}</span>
              <span className={statusPill[row.status]}>{statusText[row.status]}</span>
              <span className="own-imports-note ui-muted">{rowNote(row)}</span>
            </li>
          ))}
        </ul>
      ) : null}
    </section>
  );
}

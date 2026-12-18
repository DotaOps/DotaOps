"use client";

import { useState } from "react";

import type { OwnMatchImports } from "@/hooks/use-own-match-imports";
import type { MatchImportErrorCode } from "@/lib/linked-match-game-data";
import type { MatchImportStatus } from "@/lib/match-import-data";
import type { OwnImportDetail, OwnMatchImport, RecentMatchImportResult } from "@/lib/own-match-import-data";

const COLLAPSED_ROWS = 5;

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

export function rowNote(row: OwnMatchImport) {
  if (row.status === "error") {
    return (row.errorCode && errorText[row.errorCode]) ?? "The import failed.";
  }

  return row.detail ? detailText[row.detail] : null;
}

export function OwnImportButtons({ imports }: Readonly<{ imports: OwnMatchImports }>) {
  return (
    <>
      <button
        className="ui-button ui-button-ghost"
        disabled={imports.busy !== null}
        onClick={() => void imports.start("recent")}
        type="button"
      >
        {imports.busy === "recent" ? "Starting…" : "Import my recent matches"}
      </button>
      <button
        className="ui-button ui-button-primary"
        disabled={imports.busy !== null}
        onClick={() => void imports.start("history")}
        type="button"
      >
        {imports.busy === "history" ? "Importing history…" : "Import full history"}
      </button>
    </>
  );
}

/** Import feedback stays visible when changing analytics tabs. */
export function OwnImportNotices({ imports }: Readonly<{ imports: OwnMatchImports }>) {
  const summary = imports.result ? resultText(imports.result) : null;
  const { history } = imports;
  const noHistory = history?.imported === 0 && history.skipped === 0;

  return (
    <>
      {imports.startError ? <p className="ui-alert ui-alert-error" role="alert">{imports.startError}</p> : null}
      {summary ? <output className="ui-alert ui-alert-success">{summary}</output> : null}
      {history && !noHistory ? (
        <output className={history.imported ? "ui-alert ui-alert-success" : "ui-alert"}>
          Synced personal stats for {history.imported.toLocaleString("en")} {history.imported === 1 ? "game" : "games"}.
          {history.skipped > 0 ? ` Skipped ${history.skipped.toLocaleString("en")} incomplete records.` : ""}
        </output>
      ) : null}
      {noHistory || imports.result?.found === 0 ? (
        <output className="ui-alert">
          <strong>OpenDota shows no public games for your account.</strong>
          <br />
          In Dota 2, open Settings, then Options, then Social, and turn on <em>Expose Public Match Data</em>. Play a
          game, wait a few minutes, and try again.
        </output>
      ) : null}
    </>
  );
}

/** Pending and failed requests outside the current page. Completed games already have history rows. */
export function ImportActivity({ imports, visibleIds }: Readonly<{ imports: OwnMatchImports; visibleIds: Set<string> }>) {
  const rows = imports.rows?.filter((row) => row.status !== "ready" && !visibleIds.has(row.dotaMatchId));
  return (
    <>
      {imports.loadError ? (
        <p className="ui-alert ui-alert-error" role="alert">
          {imports.loadError}{" "}
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => void imports.reload()} type="button">
            Try again
          </button>
        </p>
      ) : null}
      {rows && rows.length > 0 ? <OwnImportList rows={rows} /> : null}
    </>
  );
}

function OwnImportList({ rows }: Readonly<{ rows: OwnMatchImport[] }>) {
  const [showAll, setShowAll] = useState(false);
  const visible = showAll ? rows : rows.slice(0, COLLAPSED_ROWS);

  return (
    <>
      <ul className="ui-card ui-card-flush an-imports-list">
        {visible.map((row) => (
          <li className="an-imports-row" key={row.id}>
            <span className="an-imports-id">Match {row.dotaMatchId}</span>
            <span className="ui-muted">{formatWhen(row.gameStartedAt ?? row.createdAt)}</span>
            <span className={statusPill[row.status]}>{statusText[row.status]}</span>
            <span className="an-imports-note ui-muted">{rowNote(row)}</span>
          </li>
        ))}
      </ul>
      {rows.length > COLLAPSED_ROWS ? (
        <button className="ui-button ui-button-quiet ui-button-sm an-imports-more" onClick={() => setShowAll((value) => !value)} type="button">
          {showAll ? "Show fewer" : `Show all ${rows.length}`}
        </button>
      ) : null}
    </>
  );
}

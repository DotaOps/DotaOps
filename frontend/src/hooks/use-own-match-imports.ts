"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import { ApiRequestError } from "@/lib/api";
import {
  hasPendingImports,
  importRecentMatches,
  listOwnMatchImports,
  type OwnMatchImport,
  type RecentMatchImportResult
} from "@/lib/own-match-import-data";

export interface OwnMatchImports {
  busy: boolean;
  loadError: string | null;
  pending: boolean;
  reload: () => Promise<void>;
  result: RecentMatchImportResult | null;
  /** Null until the first list arrives. */
  rows: OwnMatchImport[] | null;
  start: () => Promise<void>;
  startError: string | null;
}

function startErrorMessage(error: unknown) {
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

/**
 * "Import my recent matches" (plan section 3.2): the player's own imports, the action that queues the last 50 public
 * games, and a short poll only while an import is still running. `onImportsSettled` runs when the last running import
 * finishes, so the analytics can reload.
 */
export function useOwnMatchImports({
  enabled,
  onImportsSettled
}: {
  enabled: boolean;
  onImportsSettled: () => void;
}): OwnMatchImports {
  const [rows, setRows] = useState<OwnMatchImport[] | null>(null);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [startError, setStartError] = useState<string | null>(null);
  const [result, setResult] = useState<RecentMatchImportResult | null>(null);
  const [busy, setBusy] = useState(false);
  const settledRef = useRef(onImportsSettled);

  useEffect(() => {
    settledRef.current = onImportsSettled;
  });

  const reload = useCallback(async () => {
    try {
      setRows(await listOwnMatchImports());
      setLoadError(null);
    } catch {
      setLoadError("Your imports couldn't be loaded.");
    }
  }, []);

  useEffect(() => {
    if (enabled) {
      Promise.resolve().then(reload).catch(() => undefined);
    }
  }, [enabled, reload]);

  const pending = rows !== null && hasPendingImports(rows);

  useTournamentLiveRefresh({
    enabled: enabled && pending,
    hiddenIntervalMs: 60_000,
    intervalMs: 5_000,
    label: "own match imports",
    onRefresh: async () => {
      const next = await listOwnMatchImports();
      setRows(next);

      if (!hasPendingImports(next)) {
        settledRef.current();
      }
    }
  });

  const start = useCallback(async () => {
    setBusy(true);
    setStartError(null);
    setResult(null);

    try {
      setResult(await importRecentMatches());
    } catch (caught) {
      setStartError(startErrorMessage(caught));
    } finally {
      await reload();
      setBusy(false);
    }
  }, [reload]);

  return { busy, loadError, pending, reload, result, rows, start, startError };
}

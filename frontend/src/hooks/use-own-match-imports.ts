"use client";

import { useCallback, useEffect, useRef, useState } from "react";

import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import { ApiRequestError } from "@/lib/api";
import {
  hasPendingImports,
  importMatchHistory,
  importRecentMatches,
  listOwnMatchImports,
  type MatchHistoryResult,
  type OwnMatchImport,
  type RecentMatchImportResult
} from "@/lib/own-match-import-data";

export interface OwnMatchImports {
  busy: "history" | "recent" | null;
  history: MatchHistoryResult | null;
  loadError: string | null;
  pending: boolean;
  reload: () => Promise<void>;
  result: RecentMatchImportResult | null;
  /** Null until the first list arrives. */
  rows: OwnMatchImport[] | null;
  start: (mode: "history" | "recent") => Promise<void>;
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
 * History is available as soon as the request returns. Only recent match details need polling.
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
  const [history, setHistory] = useState<MatchHistoryResult | null>(null);
  const [busy, setBusy] = useState<OwnMatchImports["busy"]>(null);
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

  const start = useCallback(async (mode: "history" | "recent") => {
    setBusy(mode);
    setStartError(null);
    setResult(null);
    setHistory(null);

    try {
      if (mode === "history") {
        const stats = await importMatchHistory();
        setHistory(stats);
        if (stats.imported > 0) {
          settledRef.current();
        }
      } else {
        setResult(await importRecentMatches());
        await reload();
      }
    } catch (caught) {
      setStartError(startErrorMessage(caught));
    } finally {
      setBusy(null);
    }
  }, [reload]);

  return { busy, history, loadError, pending, reload, result, rows, start, startError };
}

"use client";

import { useCallback, useEffect, useRef, useState } from "react";

/**
 * One analytics request with its own lifecycle (#162).
 *
 * - Each request is bound to a stable `key` (the filters) and a generation id. A newer key or a retry aborts the
 *   previous request, and a response from an older generation, or one that arrives after an abort, never touches
 *   state.
 * - `enabled: false` sends nothing (a closed tab or panel) and aborts a request in flight.
 * - A settled result is reused while the key stays the same, so closing and reopening a tab does not refetch.
 *   `reload()` fetches again.
 * - No polling.
 */

export type AnalyticsResourceStatus = "idle" | "loading" | "success" | "error";

export interface AnalyticsResource<T> {
  /** Last data for the current key; kept while a reload of the same key is in flight. */
  data: T | null;
  error: string | null;
  reload: () => void;
  status: AnalyticsResourceStatus;
}

interface SettledResult<T> {
  data: T | null;
  error: string | null;
  key: string;
  status: "success" | "error";
  token: number;
}

export interface AnalyticsResourceOptions<T> {
  enabled: boolean;
  /** Data the server already loaded for `key`; used as the first settled result, so no request is sent for it. */
  initial?: { data: T; key: string } | null;
  /** Turns a failure into the sentence the panel shows. */
  errorMessage: (error: unknown) => string;
  key: string;
  load: (signal: AbortSignal) => Promise<T>;
}

function isAbortError(error: unknown) {
  return error instanceof DOMException && error.name === "AbortError";
}

function initialResult<T>(initial: AnalyticsResourceOptions<T>["initial"]): SettledResult<T> | null {
  return initial ? { data: initial.data, error: null, key: initial.key, status: "success", token: 0 } : null;
}

export function useAnalyticsResource<T>({
  enabled,
  errorMessage,
  initial,
  key,
  load
}: AnalyticsResourceOptions<T>): AnalyticsResource<T> {
  const [settled, setSettled] = useState<SettledResult<T> | null>(() => initialResult(initial));
  const [token, setToken] = useState(0);
  const generationRef = useRef(0);
  const settledRef = useRef<SettledResult<T> | null>(settled);
  const loadRef = useRef(load);
  const errorMessageRef = useRef(errorMessage);

  useEffect(() => {
    loadRef.current = load;
    errorMessageRef.current = errorMessage;
  });

  useEffect(() => {
    if (!enabled) {
      return;
    }

    const last = settledRef.current;
    if (last && last.key === key && last.token === token) {
      return;
    }

    generationRef.current += 1;
    const generation = generationRef.current;
    const controller = new AbortController();
    const isCurrent = () => !controller.signal.aborted && generation === generationRef.current;

    function settle(result: SettledResult<T>) {
      settledRef.current = result;
      setSettled(result);
    }

    loadRef.current(controller.signal).then(
      (data) => {
        if (isCurrent()) {
          settle({ data, error: null, key, status: "success", token });
        }
      },
      (error: unknown) => {
        if (isCurrent() && !isAbortError(error)) {
          settle({ data: null, error: errorMessageRef.current(error), key, status: "error", token });
        }
      }
    );

    return () => {
      controller.abort();
    };
  }, [enabled, key, token]);

  const reload = useCallback(() => {
    setToken((current) => current + 1);
  }, []);

  if (settled && settled.key === key && settled.token === token) {
    return { data: settled.data, error: settled.error, reload, status: settled.status };
  }

  if (!enabled) {
    return { data: null, error: null, reload, status: "idle" };
  }

  // A request for this key and token is in flight. Keep the last good data of the same key during a reload.
  return {
    data: settled && settled.key === key ? settled.data : null,
    error: null,
    reload,
    status: "loading"
  };
}

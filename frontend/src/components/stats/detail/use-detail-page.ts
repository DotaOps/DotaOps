"use client";

import { usePathname, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";

import {
  detailErrorMessage,
  detailFiltersErrorMessage,
  isDetailNotFound
} from "@/components/stats/detail/detail-errors";
import { useAnalyticsResource, type AnalyticsResource } from "@/hooks/use-analytics-resource";
import {
  detailScopeOf,
  detailUrlQuery,
  parseDetailUrl,
  type DetailKind,
  type DetailScope,
  type DetailUrlState
} from "@/lib/public-detail-scope";
import { getPublicStatsFilters, type StatsFilterOptions } from "@/lib/public-stats-data";

/** The same key as /stats, so both pages share the idea of one filter list. */
const FILTERS_KEY = "public-stats-filters";

export interface DetailUrl {
  navigate: (next: DetailUrlState) => void;
  /** The link had a time range that ended before it started; it was dropped. Shown until the scope changes. */
  rangeDropped: boolean;
  scope: DetailScope;
  state: DetailUrlState;
}

/**
 * The scope and games page of the URL. Changes rewrite the URL in place (no new history entry, no server render), and
 * a hand-written or old link is rewritten to the canonical form.
 */
export function useDetailUrl(): DetailUrl {
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const searchKey = searchParams.toString();
  const state = useMemo(() => parseDetailUrl(new URLSearchParams(searchKey)), [searchKey]);
  const canonicalQuery = detailUrlQuery(state);
  const [rangeDropped, setRangeDropped] = useState(state.rangeDropped);

  const navigate = useCallback(
    (next: DetailUrlState) => {
      const query = detailUrlQuery(next);
      setRangeDropped(false);
      window.history.replaceState(null, "", `${pathname}${query ? `?${query}` : ""}`);
    },
    [pathname]
  );

  useEffect(() => {
    if (canonicalQuery !== searchKey) {
      window.history.replaceState(null, "", `${pathname}${canonicalQuery ? `?${canonicalQuery}` : ""}`);
    }
  }, [canonicalQuery, pathname, searchKey]);

  const scope = useMemo(() => detailScopeOf(state), [state]);

  return { navigate, rangeDropped, scope, state };
}

export interface DetailResource<T> extends AnalyticsResource<T | null> {
  /** The last loaded page, kept while the next scope loads or after it fails, for the header and the busy view. */
  last: T | null;
  /** The API answered 404 or 400: the entity has no public page. */
  missing: boolean;
}

/** The detail of one entity for the scope in `key`; a 404 is an answer (`missing`), not an error. */
export function useDetailResource<T>({
  initial,
  key,
  kind,
  load
}: Readonly<{
  initial: { data: T; key: string } | null;
  key: string;
  kind: DetailKind;
  load: (signal: AbortSignal) => Promise<T>;
}>): DetailResource<T> {
  const resource = useAnalyticsResource<T | null>({
    enabled: true,
    errorMessage: detailErrorMessage(kind),
    initial,
    key,
    load: (signal) =>
      load(signal).catch((error: unknown) => {
        if (isDetailNotFound(error)) {
          return null;
        }

        throw error;
      })
  });

  const [last, setLast] = useState<T | null>(resource.data);
  if (resource.data && resource.data !== last) {
    setLast(resource.data);
  }

  return { ...resource, last, missing: resource.status === "success" && resource.data === null };
}

/** The tournament and patch lists of the scope bar (the /stats filter lists). */
export function useDetailFilters(initial: StatsFilterOptions | null) {
  return useAnalyticsResource<StatsFilterOptions>({
    enabled: true,
    errorMessage: detailFiltersErrorMessage,
    initial: initial ? { data: initial, key: FILTERS_KEY } : null,
    key: FILTERS_KEY,
    load: (signal) => getPublicStatsFilters(signal)
  });
}

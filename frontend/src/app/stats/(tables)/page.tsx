import { Suspense } from "react";

import { PublicStatsPage } from "@/components/stats/public-stats-page";
import { StatsLoadingSkeleton } from "@/components/stats/stats-loading-skeleton";
import { getPublicStatsFilters, getPublicStatsTab } from "@/lib/public-stats-data";
import {
  isValidStatsRange,
  parseStatsUrl,
  statsApiPath,
  type StatsSearchParamReader
} from "@/lib/public-stats-url-state";

type SearchParams = Record<string, string | string[] | undefined>;

interface StatsRouteProps {
  searchParams?: Promise<SearchParams>;
}

/**
 * Public stats tables and games list, no login needed. The server loads the filter lists and the first page of the
 * URL's tab (a table, or the games on the Matches tab) so a shared link renders with its data; a part that fails here
 * (backend down, rate limit) is loaded again in the browser, which also shows the error.
 */
export default async function StatsRoute({ searchParams }: Readonly<StatsRouteProps>) {
  const state = parseStatsUrl(readerOf((await searchParams) ?? {}));
  const [filters, table] = await Promise.all([
    getPublicStatsFilters().catch(() => null),
    isValidStatsRange(state) ? getPublicStatsTab(state).catch(() => null) : Promise.resolve(null)
  ]);

  return (
    <Suspense fallback={<StatsLoadingSkeleton />}>
      <PublicStatsPage
        initial={{
          filters,
          table: table ? { data: table, key: statsApiPath(state) } : null
        }}
      />
    </Suspense>
  );
}

function readerOf(params: SearchParams): StatsSearchParamReader {
  return {
    get: (name) => {
      const value = params[name];
      if (typeof value === "string") return value;
      return Array.isArray(value) ? (value[0] ?? null) : null;
    }
  };
}

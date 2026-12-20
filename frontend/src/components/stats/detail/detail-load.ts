import { isDetailNotFound } from "@/components/stats/detail/detail-errors";
import type { PublicGamesPage } from "@/lib/public-games-model";
import { getPublicGamesPage } from "@/lib/public-games-data";
import {
  DETAIL_GAMES_PAGE_SIZE,
  detailGamesApiPath,
  parseDetailUrl,
  type DetailGamesFilter,
  type DetailUrlState
} from "@/lib/public-detail-scope";
import { getPublicStatsFilters, type StatsFilterOptions } from "@/lib/public-stats-data";

/**
 * Server-side loading of the hero, player and team pages (the route files). A part that fails here for another reason
 * than a missing entity (backend unreachable from the server, rate limit) is loaded again in the browser, which also
 * shows the error.
 */

export type DetailSearchParams = Record<string, string | string[] | undefined>;

export type LoadedDetail<T> = { data: T; status: "found" } | { status: "failed" } | { status: "missing" };

/** What the server already loaded for the URL; a `null` part is loaded in the browser. */
export interface DetailInitial<T> {
  detail: { data: T; key: string } | null;
  filters: StatsFilterOptions | null;
  games: { data: PublicGamesPage; key: string } | null;
}

export const MISSING_DETAIL: LoadedDetail<never> = { status: "missing" };

/** The URL state from the route's `searchParams` (a repeated parameter counts with its first value). */
export function detailStateOf(params: DetailSearchParams): DetailUrlState {
  return parseDetailUrl({
    get: (name) => {
      const value = params[name];
      if (typeof value === "string") return value;
      return Array.isArray(value) ? (value[0] ?? null) : null;
    }
  });
}

export async function loadDetail<T>(load: () => Promise<T>): Promise<LoadedDetail<T>> {
  try {
    return { data: await load(), status: "found" };
  } catch (error) {
    return isDetailNotFound(error) ? MISSING_DETAIL : { status: "failed" };
  }
}

/** The tournament and patch lists of the scope bar; `null` when they fail (the browser tries again). */
export async function loadDetailFilters(): Promise<StatsFilterOptions | null> {
  return getPublicStatsFilters().catch(() => null);
}

/** The URL's page of the entity's games; `null` without an entity id or when it fails. */
export async function loadDetailGames(
  filter: DetailGamesFilter | null,
  state: DetailUrlState
): Promise<DetailInitial<unknown>["games"]> {
  if (!filter) {
    return null;
  }

  const key = detailGamesApiPath(filter, state, state.page);

  try {
    return { data: await getPublicGamesPage(key, DETAIL_GAMES_PAGE_SIZE), key };
  } catch {
    return null;
  }
}

/**
 * URL state of /analitika: tab, filters and the selected hero. Pure, so the server page and the client shell read
 * the URL the same way.
 *
 * The hero in the URL (`selectedHeroId`) only picks which hero's detail is open. It never filters the data: the
 * analytics have no hero filter in the UI (22. Uskladi analytics filtre, URL in authorization). Old links carry it
 * as `heroId` and are read the same way.
 *
 * Time filters live in the URL either as a preset (`range=30d|90d`) or as UTC instants (`from=…Z&to=…Z`). Old links
 * carry local times (`from=2026-11-01T00:00`); only the browser knows the viewer's time zone, so the server skips
 * them and the client converts them and rewrites the URL.
 */

export type PlayerAnalyticsTab = "me" | "heroes" | "team" | "compare";
export type StaffAnalyticsTab = "overview" | "drilldown" | "compare" | "public";
export type AnalyticsRange = "all" | "30d" | "90d" | "custom";

export interface AnalyticsUrlFilters {
  /** UTC instant, only with `range: "custom"`. */
  from: string | null;
  range: AnalyticsRange;
  teamId: string | null;
  /** UTC instant, only with `range: "custom"`. */
  to: string | null;
  tournamentId: string | null;
}

export interface ParsedAnalyticsUrl {
  filters: AnalyticsUrlFilters;
  /** The URL had local times; the server can't resolve them. */
  hasLocalTimes: boolean;
  rawTab: string | null;
  /** The hero whose detail is open; not a data filter. */
  selectedHeroId: string | null;
}

/** The filters as the analytics endpoints take them. */
export interface ResolvedAnalyticsFilters {
  from?: string;
  teamId?: string;
  to?: string;
  tournamentId?: string;
}

export interface SearchParamReader {
  get: (name: string) => string | null;
}

export const DEFAULT_ANALYTICS_FILTERS: AnalyticsUrlFilters = {
  from: null,
  range: "all",
  teamId: null,
  to: null,
  tournamentId: null
};

const DAY_MS = 86_400_000;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const INSTANT_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d{1,9})?)?(Z|[+-]\d{2}:\d{2})$/;
const LOCAL_TIME_PATTERN = /^\d{4}-\d{2}-\d{2}(T\d{2}:\d{2}(:\d{2})?)?$/;

function uuidOrNull(value: string | null) {
  const clean = value?.trim() ?? "";
  return UUID_PATTERN.test(clean) ? clean.toLowerCase() : null;
}

function instantOrNull(value: string) {
  if (!INSTANT_PATTERN.test(value)) {
    return null;
  }

  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime()) ? null : parsed.toISOString();
}

type TimeParam = { instant: string | null; local: boolean };

function readTime(value: string | null, convertLocalTimes: boolean): TimeParam {
  const clean = value?.trim() ?? "";

  if (!clean) {
    return { instant: null, local: false };
  }

  const instant = instantOrNull(clean);
  if (instant) {
    return { instant, local: false };
  }

  if (!LOCAL_TIME_PATTERN.test(clean)) {
    return { instant: null, local: false };
  }

  if (!convertLocalTimes) {
    return { instant: null, local: true };
  }

  const parsed = new Date(clean.length === 10 ? `${clean}T00:00` : clean);
  return { instant: Number.isNaN(parsed.getTime()) ? null : parsed.toISOString(), local: true };
}

/**
 * Reads the URL. `convertLocalTimes` is true only in the browser, where a local time from an old link can be turned
 * into a UTC instant.
 */
export function parseAnalyticsUrl(params: SearchParamReader, convertLocalTimes: boolean): ParsedAnalyticsUrl {
  const from = readTime(params.get("from"), convertLocalTimes);
  const to = readTime(params.get("to"), convertLocalTimes);
  const rangeParam = params.get("range")?.trim().toLowerCase();
  let range: AnalyticsRange = rangeParam === "30d" || rangeParam === "90d" ? rangeParam : "all";

  if (from.instant || to.instant) {
    range = "custom";
  }

  return {
    filters: {
      from: range === "custom" ? from.instant : null,
      range,
      teamId: uuidOrNull(params.get("teamId")),
      to: range === "custom" ? to.instant : null,
      tournamentId: uuidOrNull(params.get("tournamentId"))
    },
    hasLocalTimes: from.local || to.local,
    rawTab: (params.get("tab") ?? params.get("analyticsTab"))?.trim().toLowerCase() || null,
    selectedHeroId: uuidOrNull(params.get("selectedHeroId") ?? params.get("heroId"))
  };
}

/** Old player tabs map onto the new ones: overview → me, personal → heroes, public and filters → me. */
export function playerTabFrom(rawTab: string | null, selectedHeroId: string | null): PlayerAnalyticsTab {
  switch (rawTab) {
    case "me":
    case "heroes":
    case "team":
    case "compare":
      return rawTab;
    case "personal":
      return "heroes";
    case null:
      return selectedHeroId ? "heroes" : "me";
    default:
      return "me";
  }
}

export function staffTabFrom(rawTab: string | null): StaffAnalyticsTab {
  switch (rawTab) {
    case "overview":
    case "drilldown":
    case "compare":
    case "public":
      return rawTab;
    default:
      return "overview";
  }
}

/** The canonical query string for a view. The default tab and empty filters are left out. */
export function analyticsUrlQuery({
  defaultTab,
  filters,
  selectedHeroId,
  tab
}: {
  defaultTab: string;
  filters: AnalyticsUrlFilters;
  selectedHeroId: string | null;
  tab: string;
}) {
  const params = new URLSearchParams();

  // A link with a hero but no tab opens Heroes (playerTabFrom), so the default tab is written out when a hero is set.
  if (tab !== defaultTab || selectedHeroId) {
    params.set("tab", tab);
  }
  if (filters.range === "30d" || filters.range === "90d") {
    params.set("range", filters.range);
  }
  if (filters.range === "custom") {
    if (filters.from) {
      params.set("from", filters.from);
    }
    if (filters.to) {
      params.set("to", filters.to);
    }
  }
  if (filters.teamId) {
    params.set("teamId", filters.teamId);
  }
  if (filters.tournamentId) {
    params.set("tournamentId", filters.tournamentId);
  }
  if (selectedHeroId) {
    params.set("selectedHeroId", selectedHeroId);
  }

  return params.toString();
}

/** Stable key for request caching: equal filters give an equal key. A rolling range keeps its name, not its instant. */
export function analyticsFiltersKey(filters: AnalyticsUrlFilters) {
  return [filters.range, filters.from ?? "", filters.to ?? "", filters.teamId ?? "", filters.tournamentId ?? ""].join("|");
}

/** Turns the URL filters into endpoint filters. A preset becomes an instant relative to `now`. */
export function resolveAnalyticsFilters(
  filters: AnalyticsUrlFilters,
  now: number,
  options: { includeTeamAndTournament: boolean }
): ResolvedAnalyticsFilters {
  const resolved: ResolvedAnalyticsFilters = {};

  switch (filters.range) {
    case "30d":
      resolved.from = new Date(now - 30 * DAY_MS).toISOString();
      break;
    case "90d":
      resolved.from = new Date(now - 90 * DAY_MS).toISOString();
      break;
    case "custom":
      if (filters.from) {
        resolved.from = filters.from;
      }
      if (filters.to) {
        resolved.to = filters.to;
      }
      break;
    case "all":
      break;
  }

  if (options.includeTeamAndTournament) {
    if (filters.teamId) {
      resolved.teamId = filters.teamId;
    }
    if (filters.tournamentId) {
      resolved.tournamentId = filters.tournamentId;
    }
  }

  return resolved;
}

/**
 * Rechecks the picks that depend on what the viewer may choose. A team or tournament that is not among the options
 * (a link from someone else, a team the viewer left) is dropped instead of turning into a 403. A list that could not
 * be loaded (`null`) checks nothing.
 */
export function recheckFilters(
  filters: AnalyticsUrlFilters,
  options: { teamIds: readonly string[] | null; tournamentIds: readonly string[] | null }
): AnalyticsUrlFilters {
  const teamId = filters.teamId && options.teamIds && !options.teamIds.includes(filters.teamId) ? null : filters.teamId;
  const tournamentId =
    filters.tournamentId && options.tournamentIds && !options.tournamentIds.includes(filters.tournamentId)
      ? null
      : filters.tournamentId;

  return teamId === filters.teamId && tournamentId === filters.tournamentId ? filters : { ...filters, teamId, tournamentId };
}

/**
 * The selected hero after the data filters changed: kept while the hero still has games in the new scope, cleared
 * otherwise. `heroIds` is the hero list loaded for the current filters, or `null` while it is not loaded.
 */
export function recheckSelectedHero(selectedHeroId: string | null, heroIds: readonly (string | null)[] | null) {
  if (!selectedHeroId || !heroIds) {
    return selectedHeroId;
  }

  return heroIds.includes(selectedHeroId) ? selectedHeroId : null;
}

export function hasActiveFilters(filters: AnalyticsUrlFilters) {
  return filters.range !== "all" || Boolean(filters.teamId || filters.tournamentId);
}

/**
 * Writes the analytics query into the address bar. The browser history API keeps `useSearchParams` in step without a
 * server round trip, so switching a tab or filter doesn't render the page on the server again (as on the organizer
 * page).
 */
export function replaceAnalyticsUrl(pathname: string, query: string) {
  window.history.replaceState(null, "", `${pathname}${query ? `?${query}` : ""}`);
}

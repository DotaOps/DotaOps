import { getApiAuthenticated } from "@/lib/api";
import { heroAnalyticsApiPath } from "@/lib/hero-analytics-model";
import { mapHeroAnalytics, mapHeroCatalog } from "@/lib/hero-analytics-parse";

/**
 * Hero Analytics V2 (`GET /api/me/analytics/heroes/v2`, docs/reference/hero-analytics-v2.md): the hero table, the selected
 * hero's detail, its recent form, the comparison with the player's own baseline and the mastery verdict, in one
 * answer. Every metric carries its sample. A `null` number means no data, never zero.
 */

export type HeroAnalyticsState = "EMPTY" | "INSUFFICIENT_DATA" | "PARTIAL" | "OK";
/** `INACTIVE`: no longer a current hero. `UNKNOWN`: not in the catalog. */
export type HeroCatalogStatus = "ACTIVE" | "INACTIVE" | "UNKNOWN";
export type HeroMasteryVerdictV2 = "STRONG" | "STABLE" | "NEEDS_WORK" | "INSUFFICIENT_DATA";
export type HeroDirection = "BETTER" | "WORSE" | "SIMILAR";
export type HeroGameContext = "application" | "standalone";

/** The filters the endpoint takes (the analytics URL's filters, resolved). There is no hero filter in the UI. */
export interface HeroAnalyticsFilters {
  from?: string;
  teamId?: string;
  to?: string;
  tournamentId?: string;
}

export interface HeroAnalyticsScope {
  from: string | null;
  heroFilterId: string | null;
  selectedHeroId: string | null;
  teamId: string | null;
  to: string | null;
  tournamentId: string | null;
}

export interface HeroAnalyticsWindow {
  firstPlayedAt: string | null;
  from: string | null;
  lastPlayedAt: string | null;
  to: string | null;
}

export interface HeroAnalyticsCoverage {
  applicationLinkedGames: number;
  failedImports: number;
  games: number;
  missingPlayedAtGames: number;
  parsedGames: number;
  pendingImports: number;
  standaloneGames: number;
  unknownHeroGames: number;
  unknownOutcomeGames: number;
}

/** One number and its sample: the games with a value, their share of the sample, their window, and whether enough. */
export interface HeroMetric {
  coveragePct: number | null;
  firstPlayedAt: string | null;
  games: number;
  key: string;
  lastPlayedAt: string | null;
  sufficient: boolean;
  value: number | null;
}

export interface HeroRef {
  dotaHeroId: number | null;
  iconUrl: string | null;
  id: string | null;
  name: string | null;
  slug: string | null;
  status: HeroCatalogStatus;
}

export interface HeroAnalyticsRow {
  firstPlayedAt: string | null;
  games: number;
  hero: HeroRef;
  lastPlayedAt: string | null;
  losses: number;
  metrics: HeroMetric[];
  sufficient: boolean;
  usagePct: number | null;
  wins: number;
}

export interface HeroUnknownReference {
  dotaHeroId: number | null;
  games: number;
}

export interface HeroComparison {
  baseline: HeroMetric;
  delta: number | null;
  /** Null unless both samples are sufficient. */
  direction: HeroDirection | null;
  hero: HeroMetric;
  higherIsBetter: boolean;
  key: string;
}

export interface HeroFormWindow {
  avgDeaths: number | null;
  avgGpm: number | null;
  avgHeroDamage: number | null;
  avgXpm: number | null;
  firstPlayedAt: string | null;
  games: number;
  kda: number | null;
  lastPlayedAt: string | null;
  losses: number;
  /** Newest first. */
  results: ("W" | "L")[];
  winRate: number | null;
  wins: number;
}

export interface HeroFormChange {
  current: number | null;
  delta: number | null;
  direction: HeroDirection | null;
  key: string;
  previous: number | null;
}

export interface HeroRecentGame {
  assists: number | null;
  context: HeroGameContext | null;
  deaths: number | null;
  dotaMatchId: string | null;
  durationSeconds: number | null;
  experiencePerMinute: number | null;
  goldPerMinute: number | null;
  heroDamage: number | null;
  kda: number | null;
  kills: number | null;
  matchGameId: string | null;
  parsed: boolean;
  playedAt: string | null;
  tournamentName: string | null;
  won: boolean | null;
}

export interface HeroRecentForm {
  comparable: boolean;
  changes: HeroFormChange[];
  current: HeroFormWindow | null;
  /** Newest first. */
  games: HeroRecentGame[];
  previous: HeroFormWindow | null;
  windowSize: number;
}

export interface HeroMasteryV2 {
  basis: string[];
  better: number;
  reason: string | null;
  verdict: HeroMasteryVerdictV2;
  worse: number;
}

export interface HeroSelected {
  firstPlayedAt: string | null;
  games: number;
  hero: HeroRef;
  lastPlayedAt: string | null;
  losses: number;
  /** Null when the hero has no games: there is nothing to judge. */
  mastery: HeroMasteryV2 | null;
  metrics: HeroComparison[];
  /** A hero filter on another hero leaves this one without games. */
  outsideHeroFilter: boolean;
  recentForm: HeroRecentForm;
  state: HeroAnalyticsState;
  usagePct: number | null;
  wins: number;
}

export interface HeroAnalytics {
  asOf: string | null;
  baseline: { games: number; metrics: HeroMetric[] };
  coverage: HeroAnalyticsCoverage;
  heroes: HeroAnalyticsRow[];
  minimumSample: number;
  scope: HeroAnalyticsScope;
  selected: HeroSelected | null;
  state: HeroAnalyticsState;
  unknownHeroes: HeroUnknownReference[];
  window: HeroAnalyticsWindow;
}

/** One hero of the catalog (`GET /api/lookups/heroes`), for opening a hero the player has not played. */
export interface HeroCatalogEntry {
  dotaHeroId: number | null;
  iconUrl: string | null;
  id: string;
  name: string;
}

export async function getMyHeroAnalytics(
  filters: HeroAnalyticsFilters,
  selectedHeroId: string | null,
  signal?: AbortSignal
): Promise<HeroAnalytics> {
  return mapHeroAnalytics(
    await getApiAuthenticated<unknown>(heroAnalyticsApiPath(filters, selectedHeroId), undefined, { signal })
  );
}

/** Every current hero, by name. */
export async function getHeroCatalog(signal?: AbortSignal): Promise<HeroCatalogEntry[]> {
  return mapHeroCatalog(await getApiAuthenticated<unknown>("/lookups/heroes", undefined, { signal }));
}

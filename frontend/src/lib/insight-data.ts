import { getApiAuthenticated, getPagedApi } from "@/lib/api";
import {
  personalInsightsPath,
  seriesInsightsPath,
  teamInsightsPath,
  tournamentInsightsPath,
  type PersonalInsightFilters
} from "@/lib/insight-model";
import { mapInsightFeed } from "@/lib/insight-parse";
import type { TournamentAnalyticsFilters } from "@/lib/public-tournament-analytics-model";
import type { TeamAnalyticsFilters } from "@/lib/team-analytics-data";

/*
 * Insight feeds (35. Implementiraj confidence-aware Insight Feed, docs/reference/insights.md): descriptive comparisons that
 * passed the confidence method, the ones it held back and the rules that could not run. Personal and team feeds need a
 * login; tournament and series feeds are public.
 */

export type InsightScopeType = "PERSONAL" | "TEAM" | "TOURNAMENT" | "MATCH";
export type InsightLevel = "HIGH" | "MEDIUM";
export type InsightDirection = "HIGHER" | "LOWER";
export type InsightSubjectType = "SELF" | "TEAM" | "HERO" | "PLAYER" | "SIDE";
export type InsightLinkTarget =
  | "PERSONAL_OVERVIEW"
  | "PERSONAL_HERO"
  | "TEAM_ANALYTICS"
  | "TOURNAMENT_ANALYTICS"
  | "HERO_PAGE"
  | "SERIES";
export type InsightWithheldReason = "SAMPLE_TOO_SMALL" | "COVERAGE_TOO_LOW" | "DIFFERENCE_NOT_STABLE" | "LOW_CONFIDENCE";
export type InsightNotEvaluatedReason = "NOT_ENOUGH_GAMES" | "NO_ELIGIBLE_SUBJECT";

export interface InsightRule {
  id: string;
  version: number;
}

export interface InsightSubject {
  iconUrl: string | null;
  id: string | null;
  name: string | null;
  slug: string | null;
  type: InsightSubjectType | null;
}

export interface InsightMetric {
  key: string;
  label: string;
  /** `percent`, `ratio`, `per_minute` or `per_game`. */
  unit: string;
}

export interface InsightSample {
  baselineGames: number | null;
  full: number | null;
  games: number;
  minimum: number | null;
  /** Personal feed only: games without tournament context. */
  standaloneGames: number | null;
}

export interface InsightCoverage {
  gamesInScope: number;
  gamesWithValue: number;
  /** 0–1. */
  ratio: number | null;
}

export interface InsightConfidence {
  comparisons: number | null;
  completenessFactor: number | null;
  level: InsightLevel;
  requiredZ: number | null;
  sampleFactor: number | null;
  score: number | null;
  stabilityFactor: number | null;
  test: string | null;
  z: number | null;
}

export interface InsightLink {
  id: string | null;
  slug: string | null;
  target: InsightLinkTarget;
}

export interface InsightWindow {
  from: string | null;
  to: string | null;
}

export interface Insight {
  baseline: InsightWindow & { games: number | null; label: string | null; value: number | null };
  confidence: InsightConfidence;
  coverage: InsightCoverage;
  delta: number | null;
  direction: InsightDirection | null;
  id: string;
  link: InsightLink | null;
  metric: InsightMetric;
  rule: InsightRule;
  sample: InsightSample;
  statement: string;
  subject: InsightSubject;
  value: number | null;
  window: InsightWindow | null;
}

export interface WithheldInsight {
  coverage: InsightCoverage;
  id: string;
  metric: InsightMetric;
  reason: InsightWithheldReason;
  requiredZ: number | null;
  rule: InsightRule;
  sample: InsightSample;
  score: number | null;
  subject: InsightSubject;
  /** Absolute. */
  z: number | null;
}

export interface NotEvaluatedRule {
  detail: string;
  games: number;
  minimum: number;
  reason: InsightNotEvaluatedReason | null;
  rule: InsightRule;
}

export interface InsightPopulation {
  excludedGames: number;
  firstPlayedAt: string | null;
  games: number;
  lastPlayedAt: string | null;
  standaloneGames: number | null;
}

export interface InsightScope {
  access: string | null;
  id: string | null;
  linkage: string | null;
  name: string | null;
  slug: string | null;
  type: InsightScopeType | null;
}

export interface PersonalScore {
  games: number;
  wins: number;
}

export interface PersonalFormStats {
  record: PersonalScore;
  avgKda: number | null;
  avgDeaths: number | null;
  avgGpm: number | null;
  avgXpm: number | null;
}

export interface ProgressSample {
  games: number;
  value: number | null;
}

export interface ProgressPeriod extends PersonalScore {
  from: string;
  to: string;
  deathsPerTen: ProgressSample;
  takedownsPerTen: ProgressSample;
  lastHitsPerMinute: ProgressSample;
  gpm: ProgressSample;
  xpm: ProgressSample;
  kda: ProgressSample;
}

export interface PersonalProgress {
  groups: ProgressPeriod[];
  months: ProgressPeriod[];
}

export interface ProgressHero {
  id: string;
  name: string | null;
  iconUrl: string | null;
  record: PersonalScore;
  progress: PersonalProgress;
}

export interface PersonalHeroComparison {
  id: string;
  name: string | null;
  iconUrl: string | null;
  games: number;
  otherGames: number;
  winRate: number;
  otherWinRate: number;
  avgKda: number;
  otherAvgKda: number;
}

export interface PersonalInsightStats {
  datedGames: number;
  recentWins: boolean[];
  recent: PersonalFormStats | null;
  previous: PersonalFormStats | null;
  currentStreak: number;
  longestWinStreak: number;
  heroesPlayed: number;
  heroComparisons: PersonalHeroComparison[];
  mostPlayed: ProgressHero[];
  progress: PersonalProgress;
  shortGames: PersonalScore | null;
  longGames: PersonalScore | null;
}

export interface InsightFeed {
  asOf: string | null;
  confidenceMethod: string | null;
  insights: Insight[];
  notEvaluated: NotEvaluatedRule[];
  personalStats: PersonalInsightStats | null;
  population: InsightPopulation;
  ruleSet: string | null;
  scope: InsightScope;
  withheld: WithheldInsight[];
}

/** The signed-in player's own feed; standalone games count unless a team or tournament is chosen. */
export async function getMyInsights(filters: PersonalInsightFilters, signal?: AbortSignal): Promise<InsightFeed> {
  return mapInsightFeed(await getApiAuthenticated<unknown>(personalInsightsPath(filters), undefined, { signal }));
}

/** A team's feed: members, or an admin inside one tournament (the Team Analytics rules). */
export async function getTeamInsights(
  teamId: string,
  filters: TeamAnalyticsFilters,
  signal?: AbortSignal
): Promise<InsightFeed> {
  return mapInsightFeed(await getApiAuthenticated<unknown>(teamInsightsPath(teamId, filters), undefined, { signal }));
}

/** A public tournament's feed under the Analytics tab's filters. */
export async function getTournamentInsights(
  tournamentId: string,
  filters: TournamentAnalyticsFilters,
  signal?: AbortSignal
): Promise<InsightFeed> {
  return mapInsightFeed(await getPagedApi<unknown>(tournamentInsightsPath(tournamentId, filters), { signal }));
}

/** A public series' feed. */
export async function getSeriesInsights(matchId: string, signal?: AbortSignal): Promise<InsightFeed> {
  return mapInsightFeed(await getPagedApi<unknown>(seriesInsightsPath(matchId), { signal }));
}

import { getApi, getApiAuthenticated, postApiAuthenticated } from "@/lib/api";

export interface AnalyticsFilters {
  from?: string;
  heroId?: string;
  limit?: number;
  profileId?: string;
  teamId?: string;
  to?: string;
  tournamentId?: string;
}

export interface PlayerAnalyticsMetric {
  assists: number;
  avgAssists: number;
  avgDeaths: number;
  avgGpm: number;
  avgHeroDamage: number;
  avgKills: number;
  avgXpm: number;
  deaths: number;
  displayName: string;
  gamesPlayed: number;
  kda: number;
  kills: number;
  losses: number;
  profileId: string;
  teamId: string | null;
  teamName: string | null;
  tournamentId: string | null;
  tournamentName: string | null;
  winRate: number;
  wins: number;
}

export interface TeamAnalyticsMetric {
  assists: number;
  avgAssists: number;
  avgDeaths: number;
  avgGpm: number;
  avgHeroDamage: number;
  avgKda: number;
  avgKills: number;
  avgXpm: number;
  deaths: number;
  gamesPlayed: number;
  kills: number;
  losses: number;
  teamId: string;
  teamName: string;
  tournamentId: string | null;
  tournamentName: string | null;
  winRate: number;
  wins: number;
}

export interface HeroAnalyticsMetric {
  assists: number;
  avgAssists: number;
  avgDeaths: number;
  avgGpm: number;
  avgHeroDamage: number;
  avgKills: number;
  avgXpm: number;
  dotaHeroId: number | null;
  gamesPlayed: number;
  heroId: string;
  iconUrl: string | null;
  imageUrl: string | null;
  kda: number;
  kills: number;
  localizedName: string;
  losses: number;
  name: string;
  tournamentId: string | null;
  tournamentName: string | null;
  winRate: number;
  wins: number;
}

export interface PickedHeroMetric {
  dotaHeroId: number | null;
  heroId: string;
  iconUrl: string | null;
  imageUrl: string | null;
  localizedName: string;
  picks: number;
}

export interface TournamentAnalyticsMetric {
  assists: number;
  avgDurationSeconds: number | null;
  avgKda: number;
  avgKillsPerGame: number;
  deaths: number;
  gamesPlayed: number;
  heroesPickedCount: number;
  kills: number;
  mostPickedHeroes: PickedHeroMetric[];
  playersCount: number;
  teamsCount: number;
  tournamentId: string;
  tournamentName: string;
}

export interface AnalyticsRefreshResult {
  completedAt: string | null;
  durationMs: number | null;
  message: string;
  reason: string;
  requestedAt: string | null;
  status: string;
}

export interface AnalyticsSnapshot {
  heroes: HeroAnalyticsMetric[];
  players: PlayerAnalyticsMetric[];
  teams: TeamAnalyticsMetric[];
  tournaments: TournamentAnalyticsMetric[];
}

export interface AnalyticsMatchHistory {
  dotaMatchId: string | null;
  matchGameId: string | null;
  matchId: string | null;
  playedAt: string | null;
  teamAId: string | null;
  teamAName: string | null;
  teamBId: string | null;
  teamBName: string | null;
  tournamentId: string | null;
  tournamentName: string | null;
  winnerTeamId: string | null;
}


export interface PlayerHeroPerformance {
  avgAssists: number;
  avgDeaths: number;
  avgDenies: number;
  avgGpm: number;
  avgHeroDamage: number;
  avgHeroHealing: number;
  avgKda: number;
  avgKills: number;
  avgLastHits: number;
  avgTowerDamage: number;
  avgXpm: number;
  bestDotaMatchId: string | null;
  bestKda: number;
  bestMatchGameId: string | null;
  bestMatchId: string | null;
  bestPlayedAt: string | null;
  dotaHeroId: number | null;
  heroId: string | null;
  heroName: string | null;
  iconUrl: string | null;
  losses: number;
  matches: number;
  recentDotaMatchId: string | null;
  recentMatchGameId: string | null;
  recentMatchId: string | null;
  recentPlayedAt: string | null;
  winRate: number;
  wins: number;
}

export type ContextWeightClassification = "NORMAL" | "ROUGH_GAME" | "STOMP_LOSS" | "LOW_CONFIDENCE";
export type ContextWeightReason =
  | "HIGH_DEATHS"
  | "LOW_KDA"
  | "LOW_OBJECTIVE_PRESSURE"
  | "TEAM_SCORE_DISADVANTAGE"
  | "STOMP_LOSS_CONTEXT"
  | "LOW_NET_WORTH_OR_LEVEL"
  | "SUPPORT_IMPACT_PROTECTED"
  | "INSUFFICIENT_BASELINE";



export type HeroMasteryVerdict = "STRONG" | "STABLE" | "NEEDS_WORK" | "INSUFFICIENT_DATA";
export type HeroMasteryComparisonDirection = "BETTER" | "WORSE" | "SIMILAR";
export type HeroMasteryNoteCategory =
  | "ECONOMY"
  | "FIGHTING"
  | "OBJECTIVE"
  | "SURVIVABILITY"
  | "CONTEXT"
  | "SAMPLE_SIZE";
export type HeroMasteryNoteSeverity = "INFO" | "LOW" | "MEDIUM" | "HIGH";

export interface HeroMasteryMetricComparison {
  delta: number;
  direction: HeroMasteryComparisonDirection;
  heroValue: number;
  interpretation: string;
  metric: string;
  overallValue: number;
}

export type HeroMasteryBaselineComparison = HeroMasteryMetricComparison;

export interface HeroMasteryTrendMetric {
  delta: number;
  direction: HeroMasteryComparisonDirection;
  interpretation: string;
  metric: string;
  previousValue: number;
  recentValue: number;
}

export interface HeroMasteryRecentTrend {
  interpretation: string;
  metrics: HeroMasteryTrendMetric[];
  previousWindowSize: number;
  recentWindowSize: number;
  sampleSize: number;
}

export interface HeroMasteryContextSummary {
  averageContextWeight: number;
  lowConfidenceCount: number;
  normalGameCount: number;
  note: string;
  roughGameCount: number;
  stompLossCount: number;
}

export interface HeroMasteryNote {
  baselineValue: number | null;
  category: HeroMasteryNoteCategory;
  currentValue: number | null;
  message: string;
  metricName: string | null;
  severity: HeroMasteryNoteSeverity;
}

export interface HeroMasteryRecentMatch {
  assists: number;
  contextClassification: ContextWeightClassification | null;
  contextMessage: string;
  contextReasons: ContextWeightReason[];
  contextWeight: number;
  deaths: number;
  denies: number | null;
  direScore: number | null;
  dotaMatchId: string | null;
  durationSeconds: number | null;
  goldPerMin: number | null;
  heroDamage: number | null;
  heroHealing: number | null;
  heroId: string | null;
  heroName: string | null;
  kda: number;
  kills: number;
  lastHits: number | null;
  level: number | null;
  matchGameId: string | null;
  matchId: string | null;
  netWorth: number | null;
  playedAt: string | null;
  radiantScore: number | null;
  teamSide: string | null;
  towerDamage: number | null;
  winnerSide: string | null;
  won: boolean | null;
  xpPerMin: number | null;
}

export interface HeroMasteryResponse {
  avgAssists: number;
  avgDeaths: number;
  avgDenies: number;
  avgGoldPerMin: number;
  avgHeroDamage: number;
  avgHeroHealing: number;
  avgKills: number;
  avgLastHits: number;
  avgLevel: number;
  avgNetWorth: number;
  avgTowerDamage: number;
  avgXpPerMin: number;
  comparisonToPlayerOverallBaseline: HeroMasteryMetricComparison[];
  contextSummary: HeroMasteryContextSummary;
  deterministicNotes: HeroMasteryNote[];
  games: number;
  heroId: string;
  heroName: string | null;
  kda: number;
  losses: number;
  masteryVerdict: HeroMasteryVerdict;
  profileId: string;
  recentMatches: HeroMasteryRecentMatch[];
  recentTrend: HeroMasteryRecentTrend;
  winRate: number;
  wins: number;
}

export interface RoleAnalyticsTeam {
  captainNickname: string | null;
  captainProfileId: string | null;
  id: string;
  name: string;
  slug: string | null;
  tag: string | null;
}


export interface CurrentTeamAnalyticsResponse {
  recentTeamMatches: AnalyticsMatchHistory[];
  rosterPerformance: PlayerAnalyticsMetric[];
  team: RoleAnalyticsTeam | null;
  teamSummary: TeamAnalyticsMetric[];
}

export interface OrganizerAnalyticsResponse {
  activePublishedTournaments: number;
  approvedRegistrations: number;
  importJobs: number;
  pendingRegistrations: number;
  processedMatchGames: number;
  tournaments: number;
}

export interface RecentImportMetric {
  completedAt: string | null;
  createdAt: string | null;
  dotaMatchId: string | null;
  errorCode: string | null;
  id: string;
  status: string;
}

export interface OrganizerTournamentAnalyticsResponse {
  avgDurationSeconds: number | null;
  gamesProcessed: number;
  heroMetrics: HeroAnalyticsMetric[];
  importCoveragePercent: number;
  matchesWithoutImport: number;
  recentImports: RecentImportMetric[];
  teamComparison: TeamAnalyticsMetric[];
  topTeams: TeamAnalyticsMetric[];
  tournamentId: string;
  tournamentSummary: TournamentAnalyticsMetric | null;
}

export interface OrganizerTournamentLookup {
  status: string;
  title: string;
  tournamentId: string;
}

export interface TeamLookup {
  name: string;
  tag: string | null;
  teamId: string;
}

export interface TeamPlayerLookup {
  displayName: string;
  nickname: string;
  profileId: string;
  teamId: string;
  teamName: string;
}

export interface PlayerComparisonCandidate {
  analyticsGamesCount: number;
  avatarUrl: string | null;
  displayName: string;
  hasAnalyticsData: boolean;
  label: string | null;
  nickname: string | null;
  profileId: string;
  teamId: string | null;
  teamName: string | null;
}

export interface PlayerComparisonLookupResponse {
  ambiguous: boolean;
  candidates: PlayerComparisonCandidate[];
  exactMatch: boolean;
  query: string;
}


export interface AnalyticsComparisonFiltersResponse {
  accessScope: "protected" | "public" | string;
  from: string | null;
  heroId: string | null;
  limit: number;
  profileId: string | null;
  teamId: string | null;
  to: string | null;
  tournamentId: string | null;
}

/** The one dataset both sides of a comparison are read from, chosen by the server. */
export interface ComparisonScope {
  accessScope: string;
  description: string;
  kind: "ADMIN" | "PUBLIC" | "SHARED_TEAM" | string;
  teamId: string | null;
  tournamentId: string | null;
}

export type ComparisonSideState = "EMPTY" | "INSUFFICIENT_DATA" | "OK";

/** One side (series A or B): its own sample and what was left out of it. */
export interface ComparisonSide {
  eligibleGames: number;
  id: string;
  minimumGames: number;
  missingHeroRows: number;
  name: string;
  series: "A" | "B";
  state: ComparisonSideState;
  unknownOutcomeGames: number;
}

export type ComparisonStatus = "COMPARABLE" | "EMPTY" | "INSUFFICIENT_DATA" | "NOT_COMPARABLE";

export interface ComparisonSummary {
  message: string;
  scope: ComparisonScope;
  sideA: ComparisonSide;
  sideB: ComparisonSide;
  status: ComparisonStatus;
}

/** One hero for one team; pickRate divides by that team's own games (teamGames). */
export interface TeamHeroMetric {
  avgAssists: number | null;
  avgDeaths: number | null;
  avgGpm: number | null;
  avgHeroDamage: number | null;
  avgKills: number | null;
  avgXpm: number | null;
  dotaHeroId: number | null;
  gamesPlayed: number;
  heroId: string;
  heroName: string;
  iconUrl: string | null;
  kda: number | null;
  losses: number;
  pickRate: number | null;
  teamGames: number;
  teamId: string;
  winRate: number | null;
  wins: number;
}

export interface TeamHeroDelta {
  avgDeaths: number | null;
  avgGpm: number | null;
  avgHeroDamage: number | null;
  avgXpm: number | null;
  gamesPlayed: number | null;
  kda: number | null;
  pickRate: number | null;
  winRate: number | null;
}

export interface TeamHeroComparison {
  delta: TeamHeroDelta | null;
  dotaHeroId: number | null;
  heroId: string;
  heroName: string;
  iconUrl: string | null;
  minimumGames: number;
  sufficientSample: boolean;
  teamA: TeamHeroMetric | null;
  teamB: TeamHeroMetric | null;
}

export interface TeamMetricsDelta {
  avgAssists: number | null;
  avgDeaths: number | null;
  avgGpm: number | null;
  avgHeroDamage: number | null;
  avgKda: number | null;
  avgKills: number | null;
  avgXpm: number | null;
  gamesPlayed: number | null;
  losses: number | null;
  winRate: number | null;
  wins: number | null;
}

export interface TeamComparisonResponse {
  delta: TeamMetricsDelta | null;
  filters: AnalyticsComparisonFiltersResponse;
  heroComparisons: TeamHeroComparison[];
  /** Head-to-head games only: both teams played. */
  recentMatches: AnalyticsMatchHistory[];
  summary: ComparisonSummary | null;
  teamA: TeamAnalyticsMetric | null;
  teamAHeroes: TeamHeroMetric[];
  teamAId: string;
  teamB: TeamAnalyticsMetric | null;
  teamBHeroes: TeamHeroMetric[];
  teamBId: string;
  teams: TeamAnalyticsMetric[];
}

export interface PlayerComparisonMetric {
  avgAssists: number;
  avgDeaths: number;
  avgDenies: number;
  avgGpm: number;
  avgHeroDamage: number;
  avgHeroHealing: number;
  avgKills: number;
  avgLastHits: number;
  avgNetWorth: number;
  avgTowerDamage: number;
  avgXpm: number;
  displayName: string;
  gamesPlayed: number;
  kda: number;
  losses: number;
  profileId: string;
  winRate: number;
  wins: number;
}

export interface PlayerComparisonMetricDelta {
  avgAssists: number | null;
  avgDeaths: number | null;
  avgDenies: number | null;
  avgGpm: number | null;
  avgHeroDamage: number | null;
  avgHeroHealing: number | null;
  avgKills: number | null;
  avgLastHits: number | null;
  avgNetWorth: number | null;
  avgTowerDamage: number | null;
  avgXpm: number | null;
  gamesPlayed: number | null;
  kda: number | null;
  losses: number | null;
  winRate: number | null;
  wins: number | null;
}

export interface PlayerComparisonHeadline {
  delta: PlayerComparisonMetricDelta | null;
  profileA: PlayerComparisonMetric | null;
  profileB: PlayerComparisonMetric | null;
}

export interface PlayerComparisonHeroStats {
  avgAssists: number;
  avgDeaths: number;
  avgGpm: number;
  avgHeroDamage: number;
  avgHeroHealing: number;
  avgKills: number;
  avgTowerDamage: number;
  avgXpm: number;
  gamesPlayed: number;
  kda: number;
  losses: number;
  profileId: string;
  winRate: number;
  wins: number;
}

export interface PlayerComparisonHeroDelta {
  avgDeaths: number | null;
  avgGpm: number | null;
  avgHeroDamage: number | null;
  avgTowerDamage: number | null;
  avgXpm: number | null;
  gamesPlayed: number | null;
  kda: number | null;
  winRate: number | null;
}

export interface PlayerComparisonSharedHero {
  delta: PlayerComparisonHeroDelta | null;
  dotaHeroId: number | null;
  heroId: string | null;
  heroName: string | null;
  iconUrl: string | null;
  profileA: PlayerComparisonHeroStats | null;
  profileB: PlayerComparisonHeroStats | null;
}

export interface PlayerComparisonMatchPlayer {
  assists: number;
  deaths: number;
  denies: number | null;
  dotaHeroId: number | null;
  goldPerMin: number | null;
  heroDamage: number | null;
  heroHealing: number | null;
  heroId: string | null;
  heroName: string | null;
  kda: number;
  kills: number;
  lastHits: number | null;
  netWorth: number | null;
  profileId: string;
  teamId: string | null;
  teamName: string | null;
  teamSide: string | null;
  towerDamage: number | null;
  won: boolean | null;
  xpPerMin: number | null;
}

export interface PlayerComparisonMatch {
  dotaMatchId: string | null;
  matchGameId: string | null;
  matchId: string | null;
  playedAt: string | null;
  profileA: PlayerComparisonMatchPlayer | null;
  profileB: PlayerComparisonMatchPlayer | null;
  teamAId: string | null;
  teamAName: string | null;
  teamBId: string | null;
  teamBName: string | null;
  tournamentId: string | null;
  tournamentName: string | null;
  winnerSide: string | null;
  winnerTeamId: string | null;
}

export interface PlayerComparisonWarning {
  code: string;
  heroId: string | null;
  message: string;
  metricName: string;
  profileId: string | null;
  recommendedMinimum: number;
  sampleSize: number;
  severity: string;
}

export interface PlayerComparisonResponse {
  enrichedMatchHistory: PlayerComparisonMatch[];
  filters: AnalyticsComparisonFiltersResponse;
  headlineComparison: PlayerComparisonHeadline | null;
  playerA: PlayerAnalyticsMetric | null;
  playerB: PlayerAnalyticsMetric | null;
  players: PlayerAnalyticsMetric[];
  profileAId: string;
  profileAHeroDetails: PlayerHeroPerformance[];
  profileBHeroDetails: PlayerHeroPerformance[];
  profileBId: string;
  recentMatches: AnalyticsMatchHistory[];
  sharedHeroComparisons: PlayerComparisonSharedHero[];
  summary: ComparisonSummary | null;
  warnings: PlayerComparisonWarning[];
}

export interface CompareAnalyticsTeamsInput {
  filters?: AnalyticsFilters;
  teamAId: string;
  teamBId: string;
}

export interface CompareAnalyticsPlayersInput {
  filters?: AnalyticsFilters;
  profileAId: string;
  profileBId: string;
}

export interface LookupPlayerComparisonCandidatesInput {
  filters?: AnalyticsFilters;
  q?: string;
  query?: string;
  search?: string;
}

function playerComparisonSearchParam({ q, query }: LookupPlayerComparisonCandidatesInput) {
  if (query) {
    return "query";
  }

  if (q) {
    return "q";
  }

  return "search";
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function arrayPayload(value: unknown) {
  if (Array.isArray(value)) {
    return value;
  }

  if (isRecord(value) && Array.isArray(value.content)) {
    return value.content;
  }

  if (isRecord(value) && Array.isArray(value.items)) {
    return value.items;
  }

  return null;
}

function analyticsArrayPayload(value: unknown, label: string) {
  const payload = arrayPayload(value);

  if (!payload) {
    throw new Error(`Analytics ${label} response has an invalid format.`);
  }

  return payload;
}

function text(value: unknown, fallback = "No data") {
  return typeof value === "string" && value.trim() ? value : fallback;
}

function nullableText(value: unknown) {
  return typeof value === "string" && value.trim() ? value : null;
}

function numberValue(value: unknown) {
  if (typeof value === "number" && Number.isFinite(value)) {
    return value;
  }

  if (typeof value === "string") {
    const parsed = Number(value);

    if (Number.isFinite(parsed)) {
      return parsed;
    }
  }

  return 0;
}

function nullableNumber(value: unknown) {
  if (value === null || value === undefined) {
    return null;
  }

  const parsed = numberValue(value);
  return Number.isFinite(parsed) ? parsed : null;
}

function nullableBoolean(value: unknown) {
  return typeof value === "boolean" ? value : null;
}


function contextWeightClassification(value: unknown): ContextWeightClassification | null {
  if (value === "NORMAL" || value === "ROUGH_GAME" || value === "STOMP_LOSS" || value === "LOW_CONFIDENCE") {
    return value;
  }

  return null;
}

function contextWeightReason(value: unknown): ContextWeightReason | null {
  if (
    value === "HIGH_DEATHS" ||
    value === "LOW_KDA" ||
    value === "LOW_OBJECTIVE_PRESSURE" ||
    value === "TEAM_SCORE_DISADVANTAGE" ||
    value === "STOMP_LOSS_CONTEXT" ||
    value === "LOW_NET_WORTH_OR_LEVEL" ||
    value === "SUPPORT_IMPACT_PROTECTED" ||
    value === "INSUFFICIENT_BASELINE"
  ) {
    return value;
  }

  return null;
}

function heroMasteryVerdict(value: unknown): HeroMasteryVerdict {
  if (value === "STRONG" || value === "STABLE" || value === "NEEDS_WORK" || value === "INSUFFICIENT_DATA") {
    return value;
  }

  return "INSUFFICIENT_DATA";
}

function heroMasteryComparisonDirection(value: unknown): HeroMasteryComparisonDirection {
  if (value === "BETTER" || value === "WORSE" || value === "SIMILAR") {
    return value;
  }

  return "SIMILAR";
}

function heroMasteryNoteCategory(value: unknown): HeroMasteryNoteCategory {
  if (
    value === "ECONOMY" ||
    value === "FIGHTING" ||
    value === "OBJECTIVE" ||
    value === "SURVIVABILITY" ||
    value === "CONTEXT" ||
    value === "SAMPLE_SIZE"
  ) {
    return value;
  }

  return "SAMPLE_SIZE";
}

function heroMasteryNoteSeverity(value: unknown): HeroMasteryNoteSeverity {
  if (value === "INFO" || value === "LOW" || value === "MEDIUM" || value === "HIGH") {
    return value;
  }

  return "INFO";
}

function setStringParam(params: URLSearchParams, key: string, value?: string | null) {
  const cleanValue = value?.trim();

  if (cleanValue) {
    params.set(key, cleanValue);
  }
}

function setLimitParam(params: URLSearchParams, value?: number | null) {
  if (typeof value === "number" && Number.isFinite(value) && value > 0) {
    params.set("limit", String(value));
  }
}

function queryString(
  filters?: AnalyticsFilters,
  options?: {
    omitHeroId?: boolean;
    omitProfileId?: boolean;
    omitTournamentId?: boolean;
  }
) {
  const params = new URLSearchParams();

  if (!options?.omitTournamentId) {
    setStringParam(params, "tournamentId", filters?.tournamentId);
  }

  setStringParam(params, "teamId", filters?.teamId);

  if (!options?.omitProfileId) {
    setStringParam(params, "profileId", filters?.profileId);
  }

  if (!options?.omitHeroId) {
    setStringParam(params, "heroId", filters?.heroId);
  }

  setStringParam(params, "from", filters?.from);
  setStringParam(params, "to", filters?.to);
  setLimitParam(params, filters?.limit);

  const value = params.toString();
  return value ? `?${value}` : "";
}

function mapPlayer(value: unknown): PlayerAnalyticsMetric {
  const item = isRecord(value) ? value : {};

  return {
    assists: numberValue(item.assists),
    avgAssists: numberValue(item.avgAssists),
    avgDeaths: numberValue(item.avgDeaths),
    avgGpm: numberValue(item.avgGpm),
    avgHeroDamage: numberValue(item.avgHeroDamage),
    avgKills: numberValue(item.avgKills),
    avgXpm: numberValue(item.avgXpm),
    deaths: numberValue(item.deaths),
    displayName: text(item.displayName, "Unknown player"),
    gamesPlayed: numberValue(item.gamesPlayed),
    kda: numberValue(item.kda),
    kills: numberValue(item.kills),
    losses: numberValue(item.losses),
    profileId: text(item.profileId, "unknown-player"),
    teamId: nullableText(item.teamId),
    teamName: nullableText(item.teamName),
    tournamentId: nullableText(item.tournamentId),
    tournamentName: nullableText(item.tournamentName),
    winRate: numberValue(item.winRate),
    wins: numberValue(item.wins)
  };
}

function mapTeam(value: unknown): TeamAnalyticsMetric {
  const item = isRecord(value) ? value : {};

  return {
    assists: numberValue(item.totalAssists),
    avgAssists: numberValue(item.avgAssists),
    avgDeaths: numberValue(item.avgDeaths),
    avgGpm: numberValue(item.avgGpm),
    avgHeroDamage: numberValue(item.avgHeroDamage),
    avgKda: numberValue(item.avgKda),
    avgKills: numberValue(item.avgKills),
    avgXpm: numberValue(item.avgXpm),
    deaths: numberValue(item.totalDeaths),
    gamesPlayed: numberValue(item.gamesPlayed),
    kills: numberValue(item.totalKills),
    losses: numberValue(item.losses),
    teamId: text(item.teamId, "unknown-team"),
    teamName: text(item.teamName, "Unknown team"),
    tournamentId: nullableText(item.tournamentId),
    tournamentName: nullableText(item.tournamentName),
    winRate: numberValue(item.winRate),
    wins: numberValue(item.wins)
  };
}

function mapHero(value: unknown): HeroAnalyticsMetric {
  const item = isRecord(value) ? value : {};

  return {
    assists: numberValue(item.totalAssists),
    avgAssists: numberValue(item.avgAssists),
    avgDeaths: numberValue(item.avgDeaths),
    avgGpm: numberValue(item.avgGpm),
    avgHeroDamage: numberValue(item.avgHeroDamage),
    avgKills: numberValue(item.avgKills),
    avgXpm: numberValue(item.avgXpm),
    dotaHeroId: nullableNumber(item.dotaHeroId),
    gamesPlayed: numberValue(item.gamesPlayed),
    heroId: text(item.heroId, "unknown-hero"),
    iconUrl: nullableText(item.iconUrl),
    imageUrl: nullableText(item.imageUrl),
    kda: numberValue(item.kda),
    kills: numberValue(item.totalKills),
    localizedName: text(item.localizedName, text(item.name, "Unknown hero")),
    losses: numberValue(item.losses),
    name: text(item.name, "unknown_hero"),
    tournamentId: nullableText(item.tournamentId),
    tournamentName: nullableText(item.tournamentName),
    winRate: numberValue(item.winRate),
    wins: numberValue(item.wins)
  };
}

function mapPickedHero(value: unknown): PickedHeroMetric {
  const item = isRecord(value) ? value : {};

  return {
    dotaHeroId: nullableNumber(item.dotaHeroId),
    heroId: text(item.heroId, "unknown-hero"),
    iconUrl: nullableText(item.iconUrl),
    imageUrl: nullableText(item.imageUrl),
    localizedName: text(item.localizedName, "Unknown hero"),
    picks: numberValue(item.picks)
  };
}

function mapTournament(value: unknown): TournamentAnalyticsMetric {
  const item = isRecord(value) ? value : {};

  return {
    assists: numberValue(item.totalAssists),
    avgDurationSeconds: nullableNumber(item.avgDurationSeconds),
    avgKda: numberValue(item.avgKda),
    avgKillsPerGame: numberValue(item.avgKillsPerGame),
    deaths: numberValue(item.totalDeaths),
    gamesPlayed: numberValue(item.gamesPlayed),
    heroesPickedCount: numberValue(item.heroesPickedCount),
    kills: numberValue(item.totalKills),
    mostPickedHeroes: (arrayPayload(item.mostPickedHeroes) ?? []).map(mapPickedHero),
    playersCount: numberValue(item.playersCount),
    teamsCount: numberValue(item.teamsCount),
    tournamentId: text(item.tournamentId, "unknown-tournament"),
    tournamentName: text(item.tournamentName, "Unknown tournament")
  };
}

function mapRefresh(value: unknown): AnalyticsRefreshResult {
  const item = isRecord(value) ? value : {};

  return {
    completedAt: nullableText(item.completedAt),
    durationMs: nullableNumber(item.durationMs),
    message: text(item.message, "Analytics refresh request completed."),
    reason: text(item.reason, "admin request"),
    requestedAt: nullableText(item.requestedAt),
    status: text(item.status, "UNKNOWN")
  };
}

function mapMatchHistory(value: unknown): AnalyticsMatchHistory {
  const item = isRecord(value) ? value : {};

  return {
    dotaMatchId: nullableText(item.dotaMatchId),
    matchGameId: nullableText(item.matchGameId),
    matchId: nullableText(item.matchId),
    playedAt: nullableText(item.playedAt),
    teamAId: nullableText(item.teamAId),
    teamAName: nullableText(item.teamAName),
    teamBId: nullableText(item.teamBId),
    teamBName: nullableText(item.teamBName),
    tournamentId: nullableText(item.tournamentId),
    tournamentName: nullableText(item.tournamentName),
    winnerTeamId: nullableText(item.winnerTeamId)
  };
}


function mapPlayerHeroPerformance(value: unknown): PlayerHeroPerformance {
  const item = isRecord(value) ? value : {};

  return {
    avgAssists: numberValue(item.avgAssists),
    avgDeaths: numberValue(item.avgDeaths),
    avgDenies: numberValue(item.avgDenies),
    avgGpm: numberValue(item.avgGpm),
    avgHeroDamage: numberValue(item.avgHeroDamage),
    avgHeroHealing: numberValue(item.avgHeroHealing),
    avgKda: numberValue(item.avgKda),
    avgKills: numberValue(item.avgKills),
    avgLastHits: numberValue(item.avgLastHits),
    avgTowerDamage: numberValue(item.avgTowerDamage),
    avgXpm: numberValue(item.avgXpm),
    bestDotaMatchId: nullableText(item.bestDotaMatchId),
    bestKda: numberValue(item.bestKda),
    bestMatchGameId: nullableText(item.bestMatchGameId),
    bestMatchId: nullableText(item.bestMatchId),
    bestPlayedAt: nullableText(item.bestPlayedAt),
    dotaHeroId: nullableNumber(item.dotaHeroId),
    heroId: nullableText(item.heroId),
    heroName: nullableText(item.heroName),
    iconUrl: nullableText(item.iconUrl),
    losses: numberValue(item.losses),
    matches: numberValue(item.matches),
    recentDotaMatchId: nullableText(item.recentDotaMatchId),
    recentMatchGameId: nullableText(item.recentMatchGameId),
    recentMatchId: nullableText(item.recentMatchId),
    recentPlayedAt: nullableText(item.recentPlayedAt),
    winRate: numberValue(item.winRate),
    wins: numberValue(item.wins)
  };
}



function mapHeroMasteryMetricComparison(value: unknown): HeroMasteryMetricComparison {
  const item = isRecord(value) ? value : {};

  return {
    delta: numberValue(item.delta),
    direction: heroMasteryComparisonDirection(item.direction),
    heroValue: numberValue(item.heroValue),
    interpretation: text(item.interpretation, "No comparison interpretation available."),
    metric: text(item.metric, "metric"),
    overallValue: numberValue(item.overallValue)
  };
}

function mapHeroMasteryTrendMetric(value: unknown): HeroMasteryTrendMetric {
  const item = isRecord(value) ? value : {};

  return {
    delta: numberValue(item.delta),
    direction: heroMasteryComparisonDirection(item.direction),
    interpretation: text(item.interpretation, "No trend interpretation available."),
    metric: text(item.metric, "metric"),
    previousValue: numberValue(item.previousValue),
    recentValue: numberValue(item.recentValue)
  };
}

function mapHeroMasteryRecentTrend(value: unknown): HeroMasteryRecentTrend {
  const item = isRecord(value) ? value : {};

  return {
    interpretation: text(item.interpretation, "Not enough recent hero matches for a trend window."),
    metrics: (arrayPayload(item.metrics) ?? []).map(mapHeroMasteryTrendMetric),
    previousWindowSize: numberValue(item.previousWindowSize),
    recentWindowSize: numberValue(item.recentWindowSize),
    sampleSize: numberValue(item.sampleSize)
  };
}

function mapHeroMasteryContextSummary(value: unknown): HeroMasteryContextSummary {
  const item = isRecord(value) ? value : {};

  return {
    averageContextWeight: nullableNumber(item.averageContextWeight) ?? 1,
    lowConfidenceCount: numberValue(item.lowConfidenceCount),
    normalGameCount: numberValue(item.normalGameCount),
    note: text(item.note, "No recent hero match context is available."),
    roughGameCount: numberValue(item.roughGameCount),
    stompLossCount: numberValue(item.stompLossCount)
  };
}

function mapHeroMasteryNote(value: unknown): HeroMasteryNote {
  const item = isRecord(value) ? value : {};

  return {
    baselineValue: nullableNumber(item.baselineValue),
    category: heroMasteryNoteCategory(item.category),
    currentValue: nullableNumber(item.currentValue),
    message: text(item.message, "No deterministic note available."),
    metricName: nullableText(item.metricName),
    severity: heroMasteryNoteSeverity(item.severity)
  };
}

function mapHeroMasteryRecentMatch(value: unknown): HeroMasteryRecentMatch {
  const item = isRecord(value) ? value : {};

  return {
    assists: numberValue(item.assists),
    contextClassification: contextWeightClassification(item.contextClassification),
    contextMessage: text(item.contextMessage, "No context weighting details"),
    contextReasons: (arrayPayload(item.contextReasons) ?? [])
      .map(contextWeightReason)
      .filter((reason): reason is ContextWeightReason => reason !== null),
    contextWeight: nullableNumber(item.contextWeight) ?? 1,
    deaths: numberValue(item.deaths),
    denies: nullableNumber(item.denies),
    direScore: nullableNumber(item.direScore),
    dotaMatchId: nullableText(item.dotaMatchId),
    durationSeconds: nullableNumber(item.durationSeconds),
    goldPerMin: nullableNumber(item.goldPerMin),
    heroDamage: nullableNumber(item.heroDamage),
    heroHealing: nullableNumber(item.heroHealing),
    heroId: nullableText(item.heroId),
    heroName: nullableText(item.heroName),
    kda: numberValue(item.kda),
    kills: numberValue(item.kills),
    lastHits: nullableNumber(item.lastHits),
    level: nullableNumber(item.level),
    matchGameId: nullableText(item.matchGameId),
    matchId: nullableText(item.matchId),
    netWorth: nullableNumber(item.netWorth),
    playedAt: nullableText(item.playedAt),
    radiantScore: nullableNumber(item.radiantScore),
    teamSide: nullableText(item.teamSide),
    towerDamage: nullableNumber(item.towerDamage),
    winnerSide: nullableText(item.winnerSide),
    won: nullableBoolean(item.won),
    xpPerMin: nullableNumber(item.xpPerMin)
  };
}

function mapHeroMasteryResponse(value: unknown): HeroMasteryResponse {
  const item = isRecord(value) ? value : {};

  return {
    avgAssists: numberValue(item.avgAssists),
    avgDeaths: numberValue(item.avgDeaths),
    avgDenies: numberValue(item.avgDenies),
    avgGoldPerMin: numberValue(item.avgGoldPerMin),
    avgHeroDamage: numberValue(item.avgHeroDamage),
    avgHeroHealing: numberValue(item.avgHeroHealing),
    avgKills: numberValue(item.avgKills),
    avgLastHits: numberValue(item.avgLastHits),
    avgLevel: numberValue(item.avgLevel),
    avgNetWorth: numberValue(item.avgNetWorth),
    avgTowerDamage: numberValue(item.avgTowerDamage),
    avgXpPerMin: numberValue(item.avgXpPerMin),
    comparisonToPlayerOverallBaseline: (arrayPayload(item.comparisonToPlayerOverallBaseline) ?? [])
      .map(mapHeroMasteryMetricComparison),
    contextSummary: mapHeroMasteryContextSummary(item.contextSummary),
    deterministicNotes: (arrayPayload(item.deterministicNotes) ?? []).map(mapHeroMasteryNote),
    games: numberValue(item.games),
    heroId: text(item.heroId, "unknown-hero"),
    heroName: nullableText(item.heroName),
    kda: numberValue(item.kda),
    losses: numberValue(item.losses),
    masteryVerdict: heroMasteryVerdict(item.masteryVerdict),
    profileId: text(item.profileId, "unknown-player"),
    recentMatches: (arrayPayload(item.recentMatches) ?? []).map(mapHeroMasteryRecentMatch),
    recentTrend: mapHeroMasteryRecentTrend(item.recentTrend),
    winRate: numberValue(item.winRate),
    wins: numberValue(item.wins)
  };
}

function mapOrganizerTournamentLookup(value: unknown): OrganizerTournamentLookup {
  const item = isRecord(value) ? value : {};

  return {
    status: text(item.status, "unknown"),
    title: text(item.title, "Unknown tournament"),
    tournamentId: text(item.tournamentId, "unknown-tournament")
  };
}

function mapTeamLookup(value: unknown): TeamLookup {
  const item = isRecord(value) ? value : {};

  return {
    name: text(item.name, "Unknown team"),
    tag: nullableText(item.tag),
    teamId: text(item.teamId, "unknown-team")
  };
}

function mapTeamPlayerLookup(value: unknown): TeamPlayerLookup {
  const item = isRecord(value) ? value : {};

  return {
    displayName: text(item.displayName, "Unknown player"),
    nickname: text(item.nickname, "Unknown player"),
    profileId: text(item.profileId, "unknown-player"),
    teamId: text(item.teamId, "unknown-team"),
    teamName: text(item.teamName, "Unknown team")
  };
}

function mapPlayerComparisonCandidate(value: unknown): PlayerComparisonCandidate {
  const item = isRecord(value) ? value : {};

  return {
    analyticsGamesCount: numberValue(item.analyticsGamesCount),
    avatarUrl: nullableText(item.avatarUrl),
    displayName: text(item.displayName, "Unknown player"),
    hasAnalyticsData: Boolean(item.hasAnalyticsData),
    label: nullableText(item.label),
    nickname: nullableText(item.nickname),
    profileId: text(item.profileId, "unknown-player"),
    teamId: nullableText(item.teamId),
    teamName: nullableText(item.teamName)
  };
}

function mapPlayerComparisonLookupResponse(value: unknown): PlayerComparisonLookupResponse {
  const item = isRecord(value) ? value : {};

  return {
    ambiguous: Boolean(item.ambiguous),
    candidates: (arrayPayload(item.candidates) ?? []).map(mapPlayerComparisonCandidate),
    exactMatch: Boolean(item.exactMatch),
    query: text(item.query, "")
  };
}


function mapComparisonFilters(value: unknown): AnalyticsComparisonFiltersResponse {
  const item = isRecord(value) ? value : {};

  return {
    accessScope: text(item.accessScope, "public"),
    from: nullableText(item.from),
    heroId: nullableText(item.heroId),
    limit: numberValue(item.limit),
    profileId: nullableText(item.profileId),
    teamId: nullableText(item.teamId),
    to: nullableText(item.to),
    tournamentId: nullableText(item.tournamentId)
  };
}

function mapRoleAnalyticsTeam(value: unknown): RoleAnalyticsTeam | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    captainNickname: nullableText(value.captainNickname),
    captainProfileId: nullableText(value.captainProfileId),
    id: text(value.id, "unknown-team"),
    name: text(value.name, "Unknown team"),
    slug: nullableText(value.slug),
    tag: nullableText(value.tag)
  };
}


function mapCurrentTeamAnalyticsResponse(value: unknown): CurrentTeamAnalyticsResponse {
  const item = isRecord(value) ? value : {};

  return {
    recentTeamMatches: (arrayPayload(item.recentTeamMatches) ?? []).map(mapMatchHistory),
    rosterPerformance: (arrayPayload(item.rosterPerformance) ?? []).map(mapPlayer),
    team: mapRoleAnalyticsTeam(item.team),
    teamSummary: (arrayPayload(item.teamSummary) ?? []).map(mapTeam)
  };
}

function mapOrganizerAnalyticsResponse(value: unknown): OrganizerAnalyticsResponse {
  const item = isRecord(value) ? value : {};

  return {
    activePublishedTournaments: numberValue(item.activePublishedTournaments),
    approvedRegistrations: numberValue(item.approvedRegistrations),
    importJobs: numberValue(item.importJobs),
    pendingRegistrations: numberValue(item.pendingRegistrations),
    processedMatchGames: numberValue(item.processedMatchGames),
    tournaments: numberValue(item.tournaments)
  };
}

function mapRecentImport(value: unknown): RecentImportMetric {
  const item = isRecord(value) ? value : {};

  return {
    completedAt: nullableText(item.completedAt),
    createdAt: nullableText(item.createdAt),
    dotaMatchId: nullableText(item.dotaMatchId),
    errorCode: nullableText(item.errorCode),
    id: text(item.id, "unknown-import"),
    status: text(item.status, "unknown")
  };
}

function mapOrganizerTournamentAnalyticsResponse(value: unknown): OrganizerTournamentAnalyticsResponse {
  const item = isRecord(value) ? value : {};

  return {
    avgDurationSeconds: nullableNumber(item.avgDurationSeconds),
    gamesProcessed: numberValue(item.gamesProcessed),
    heroMetrics: (arrayPayload(item.heroMetrics) ?? []).map(mapHero),
    importCoveragePercent: numberValue(item.importCoveragePercent),
    matchesWithoutImport: numberValue(item.matchesWithoutImport),
    recentImports: (arrayPayload(item.recentImports) ?? []).map(mapRecentImport),
    teamComparison: (arrayPayload(item.teamComparison) ?? []).map(mapTeam),
    topTeams: (arrayPayload(item.topTeams) ?? []).map(mapTeam),
    tournamentId: text(item.tournamentId, "unknown-tournament"),
    tournamentSummary: isRecord(item.tournamentSummary) ? mapTournament(item.tournamentSummary) : null
  };
}

function mapComparisonSide(value: unknown, series: "A" | "B"): ComparisonSide {
  const item = isRecord(value) ? value : {};
  const state = text(item.state, "EMPTY");

  return {
    eligibleGames: numberValue(item.eligibleGames),
    id: text(item.id, `unknown-${series}`),
    minimumGames: numberValue(item.minimumGames),
    missingHeroRows: numberValue(item.missingHeroRows),
    name: text(item.name, `Side ${series}`),
    series,
    state: state === "OK" || state === "INSUFFICIENT_DATA" ? state : "EMPTY",
    unknownOutcomeGames: numberValue(item.unknownOutcomeGames)
  };
}

function mapComparisonSummary(value: unknown): ComparisonSummary | null {
  if (!isRecord(value)) {
    return null;
  }

  const scope = isRecord(value.scope) ? value.scope : {};
  const status = text(value.status, "EMPTY");

  return {
    message: text(value.message, ""),
    scope: {
      accessScope: text(scope.accessScope, "public"),
      description: text(scope.description, ""),
      kind: text(scope.kind, "PUBLIC"),
      teamId: nullableText(scope.teamId),
      tournamentId: nullableText(scope.tournamentId)
    },
    sideA: mapComparisonSide(value.sideA, "A"),
    sideB: mapComparisonSide(value.sideB, "B"),
    status: status === "COMPARABLE" || status === "INSUFFICIENT_DATA" || status === "NOT_COMPARABLE" ? status : "EMPTY"
  };
}

function mapTeamHeroMetric(value: unknown): TeamHeroMetric | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    avgAssists: nullableNumber(value.avgAssists),
    avgDeaths: nullableNumber(value.avgDeaths),
    avgGpm: nullableNumber(value.avgGpm),
    avgHeroDamage: nullableNumber(value.avgHeroDamage),
    avgKills: nullableNumber(value.avgKills),
    avgXpm: nullableNumber(value.avgXpm),
    dotaHeroId: nullableNumber(value.dotaHeroId),
    gamesPlayed: numberValue(value.gamesPlayed),
    heroId: text(value.heroId, "unknown-hero"),
    heroName: text(value.localizedName, text(value.name, "Unknown hero")),
    iconUrl: nullableText(value.iconUrl),
    kda: nullableNumber(value.kda),
    losses: numberValue(value.losses),
    pickRate: nullableNumber(value.pickRate),
    teamGames: numberValue(value.teamGames),
    teamId: text(value.teamId, "unknown-team"),
    winRate: nullableNumber(value.winRate),
    wins: numberValue(value.wins)
  };
}

function mapTeamHeroComparison(value: unknown): TeamHeroComparison {
  const item = isRecord(value) ? value : {};
  const delta = isRecord(item.delta) ? item.delta : null;

  return {
    delta: delta
      ? {
        avgDeaths: nullableNumber(delta.avgDeaths),
        avgGpm: nullableNumber(delta.avgGpm),
        avgHeroDamage: nullableNumber(delta.avgHeroDamage),
        avgXpm: nullableNumber(delta.avgXpm),
        gamesPlayed: nullableNumber(delta.gamesPlayed),
        kda: nullableNumber(delta.kda),
        pickRate: nullableNumber(delta.pickRate),
        winRate: nullableNumber(delta.winRate)
      }
      : null,
    dotaHeroId: nullableNumber(item.dotaHeroId),
    heroId: text(item.heroId, "unknown-hero"),
    heroName: text(item.heroName, "Unknown hero"),
    iconUrl: nullableText(item.iconUrl),
    minimumGames: numberValue(item.minimumGames),
    sufficientSample: item.sufficientSample === true,
    teamA: mapTeamHeroMetric(item.teamA),
    teamB: mapTeamHeroMetric(item.teamB)
  };
}

function mapTeamMetricsDelta(value: unknown): TeamMetricsDelta | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    avgAssists: nullableNumber(value.avgAssists),
    avgDeaths: nullableNumber(value.avgDeaths),
    avgGpm: nullableNumber(value.avgGpm),
    avgHeroDamage: nullableNumber(value.avgHeroDamage),
    avgKda: nullableNumber(value.avgKda),
    avgKills: nullableNumber(value.avgKills),
    avgXpm: nullableNumber(value.avgXpm),
    gamesPlayed: nullableNumber(value.gamesPlayed),
    losses: nullableNumber(value.losses),
    winRate: nullableNumber(value.winRate),
    wins: nullableNumber(value.wins)
  };
}

function teamHeroList(value: unknown) {
  return (arrayPayload(value) ?? [])
    .map(mapTeamHeroMetric)
    .filter((hero): hero is TeamHeroMetric => hero !== null);
}

function mapTeamComparisonResponse(value: unknown): TeamComparisonResponse {
  const item = isRecord(value) ? value : {};

  return {
    delta: mapTeamMetricsDelta(item.delta),
    filters: mapComparisonFilters(item.filters),
    heroComparisons: (arrayPayload(item.heroComparisons) ?? []).map(mapTeamHeroComparison),
    recentMatches: (arrayPayload(item.recentMatches) ?? []).map(mapMatchHistory),
    summary: mapComparisonSummary(item.summary),
    teamA: isRecord(item.teamA) ? mapTeam(item.teamA) : null,
    teamAHeroes: teamHeroList(item.teamAHeroes),
    teamAId: text(item.teamAId, "unknown-team-a"),
    teamB: isRecord(item.teamB) ? mapTeam(item.teamB) : null,
    teamBHeroes: teamHeroList(item.teamBHeroes),
    teamBId: text(item.teamBId, "unknown-team-b"),
    teams: (arrayPayload(item.teams) ?? []).map(mapTeam)
  };
}

function mapPlayerComparisonMetric(value: unknown): PlayerComparisonMetric | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    avgAssists: numberValue(value.avgAssists),
    avgDeaths: numberValue(value.avgDeaths),
    avgDenies: numberValue(value.avgDenies),
    avgGpm: numberValue(value.avgGpm),
    avgHeroDamage: numberValue(value.avgHeroDamage),
    avgHeroHealing: numberValue(value.avgHeroHealing),
    avgKills: numberValue(value.avgKills),
    avgLastHits: numberValue(value.avgLastHits),
    avgNetWorth: numberValue(value.avgNetWorth),
    avgTowerDamage: numberValue(value.avgTowerDamage),
    avgXpm: numberValue(value.avgXpm),
    displayName: text(value.displayName, "Unknown player"),
    gamesPlayed: numberValue(value.gamesPlayed),
    kda: numberValue(value.kda),
    losses: numberValue(value.losses),
    profileId: text(value.profileId, "unknown-player"),
    winRate: numberValue(value.winRate),
    wins: numberValue(value.wins)
  };
}

function mapPlayerComparisonMetricDelta(value: unknown): PlayerComparisonMetricDelta | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    avgAssists: nullableNumber(value.avgAssists),
    avgDeaths: nullableNumber(value.avgDeaths),
    avgDenies: nullableNumber(value.avgDenies),
    avgGpm: nullableNumber(value.avgGpm),
    avgHeroDamage: nullableNumber(value.avgHeroDamage),
    avgHeroHealing: nullableNumber(value.avgHeroHealing),
    avgKills: nullableNumber(value.avgKills),
    avgLastHits: nullableNumber(value.avgLastHits),
    avgNetWorth: nullableNumber(value.avgNetWorth),
    avgTowerDamage: nullableNumber(value.avgTowerDamage),
    avgXpm: nullableNumber(value.avgXpm),
    gamesPlayed: nullableNumber(value.gamesPlayed),
    kda: nullableNumber(value.kda),
    losses: nullableNumber(value.losses),
    winRate: nullableNumber(value.winRate),
    wins: nullableNumber(value.wins)
  };
}

function mapPlayerComparisonHeadline(value: unknown): PlayerComparisonHeadline | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    delta: mapPlayerComparisonMetricDelta(value.delta),
    profileA: mapPlayerComparisonMetric(value.profileA),
    profileB: mapPlayerComparisonMetric(value.profileB)
  };
}

function mapPlayerComparisonHeroStats(value: unknown): PlayerComparisonHeroStats | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    avgAssists: numberValue(value.avgAssists),
    avgDeaths: numberValue(value.avgDeaths),
    avgGpm: numberValue(value.avgGpm),
    avgHeroDamage: numberValue(value.avgHeroDamage),
    avgHeroHealing: numberValue(value.avgHeroHealing),
    avgKills: numberValue(value.avgKills),
    avgTowerDamage: numberValue(value.avgTowerDamage),
    avgXpm: numberValue(value.avgXpm),
    gamesPlayed: numberValue(value.gamesPlayed),
    kda: numberValue(value.kda),
    losses: numberValue(value.losses),
    profileId: text(value.profileId, "unknown-player"),
    winRate: numberValue(value.winRate),
    wins: numberValue(value.wins)
  };
}

function mapPlayerComparisonHeroDelta(value: unknown): PlayerComparisonHeroDelta | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    avgDeaths: nullableNumber(value.avgDeaths),
    avgGpm: nullableNumber(value.avgGpm),
    avgHeroDamage: nullableNumber(value.avgHeroDamage),
    avgTowerDamage: nullableNumber(value.avgTowerDamage),
    avgXpm: nullableNumber(value.avgXpm),
    gamesPlayed: nullableNumber(value.gamesPlayed),
    kda: nullableNumber(value.kda),
    winRate: nullableNumber(value.winRate)
  };
}

function mapPlayerComparisonSharedHero(value: unknown): PlayerComparisonSharedHero {
  const item = isRecord(value) ? value : {};

  return {
    delta: mapPlayerComparisonHeroDelta(item.delta),
    dotaHeroId: nullableNumber(item.dotaHeroId),
    heroId: nullableText(item.heroId),
    heroName: nullableText(item.heroName),
    iconUrl: nullableText(item.iconUrl),
    profileA: mapPlayerComparisonHeroStats(item.profileA),
    profileB: mapPlayerComparisonHeroStats(item.profileB)
  };
}

function mapPlayerComparisonMatchPlayer(value: unknown): PlayerComparisonMatchPlayer | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    assists: numberValue(value.assists),
    deaths: numberValue(value.deaths),
    denies: nullableNumber(value.denies),
    dotaHeroId: nullableNumber(value.dotaHeroId),
    goldPerMin: nullableNumber(value.goldPerMin),
    heroDamage: nullableNumber(value.heroDamage),
    heroHealing: nullableNumber(value.heroHealing),
    heroId: nullableText(value.heroId),
    heroName: nullableText(value.heroName),
    kda: numberValue(value.kda),
    kills: numberValue(value.kills),
    lastHits: nullableNumber(value.lastHits),
    netWorth: nullableNumber(value.netWorth),
    profileId: text(value.profileId, "unknown-player"),
    teamId: nullableText(value.teamId),
    teamName: nullableText(value.teamName),
    teamSide: nullableText(value.teamSide),
    towerDamage: nullableNumber(value.towerDamage),
    won: nullableBoolean(value.won),
    xpPerMin: nullableNumber(value.xpPerMin)
  };
}

function mapPlayerComparisonMatch(value: unknown): PlayerComparisonMatch {
  const item = isRecord(value) ? value : {};

  return {
    dotaMatchId: nullableText(item.dotaMatchId),
    matchGameId: nullableText(item.matchGameId),
    matchId: nullableText(item.matchId),
    playedAt: nullableText(item.playedAt),
    profileA: mapPlayerComparisonMatchPlayer(item.profileA),
    profileB: mapPlayerComparisonMatchPlayer(item.profileB),
    teamAId: nullableText(item.teamAId),
    teamAName: nullableText(item.teamAName),
    teamBId: nullableText(item.teamBId),
    teamBName: nullableText(item.teamBName),
    tournamentId: nullableText(item.tournamentId),
    tournamentName: nullableText(item.tournamentName),
    winnerSide: nullableText(item.winnerSide),
    winnerTeamId: nullableText(item.winnerTeamId)
  };
}

function mapPlayerComparisonWarning(value: unknown): PlayerComparisonWarning {
  const item = isRecord(value) ? value : {};

  return {
    code: text(item.code, "UNKNOWN_WARNING"),
    heroId: nullableText(item.heroId),
    message: text(item.message, "Comparison warning."),
    metricName: text(item.metricName, "comparison"),
    profileId: nullableText(item.profileId),
    recommendedMinimum: numberValue(item.recommendedMinimum),
    sampleSize: numberValue(item.sampleSize),
    severity: text(item.severity, "INFO")
  };
}

function mapPlayerComparisonResponse(value: unknown): PlayerComparisonResponse {
  const item = isRecord(value) ? value : {};

  return {
    enrichedMatchHistory: (arrayPayload(item.enrichedMatchHistory) ?? []).map(mapPlayerComparisonMatch),
    filters: mapComparisonFilters(item.filters),
    headlineComparison: mapPlayerComparisonHeadline(item.headlineComparison),
    playerA: isRecord(item.playerA) ? mapPlayer(item.playerA) : null,
    playerB: isRecord(item.playerB) ? mapPlayer(item.playerB) : null,
    players: (arrayPayload(item.players) ?? []).map(mapPlayer),
    profileAId: text(item.profileAId, "unknown-profile-a"),
    profileAHeroDetails: (arrayPayload(item.profileAHeroDetails) ?? []).map(mapPlayerHeroPerformance),
    profileBHeroDetails: (arrayPayload(item.profileBHeroDetails) ?? []).map(mapPlayerHeroPerformance),
    profileBId: text(item.profileBId, "unknown-profile-b"),
    recentMatches: (arrayPayload(item.recentMatches) ?? []).map(mapMatchHistory),
    sharedHeroComparisons: (arrayPayload(item.sharedHeroComparisons) ?? []).map(mapPlayerComparisonSharedHero),
    summary: mapComparisonSummary(item.summary),
    warnings: (arrayPayload(item.warnings) ?? []).map(mapPlayerComparisonWarning)
  };
}

export async function getPublicPlayerMetrics(filters?: AnalyticsFilters) {
  return analyticsArrayPayload(
    await getApi<unknown>(`/public/analytics/players${queryString(filters)}`),
    "players"
  ).map(mapPlayer);
}

export async function getPublicTeamMetrics(filters?: AnalyticsFilters) {
  return analyticsArrayPayload(
    await getApi<unknown>(`/public/analytics/teams${queryString(filters)}`),
    "teams"
  ).map(mapTeam);
}

export async function getPublicHeroMetrics(filters?: AnalyticsFilters) {
  return analyticsArrayPayload(
    await getApi<unknown>(`/public/analytics/heroes${queryString(filters)}`),
    "heroes"
  ).map(mapHero);
}

export async function getPublicTournamentMetrics(filters?: AnalyticsFilters) {
  return analyticsArrayPayload(
    await getApi<unknown>(`/public/analytics/tournaments${queryString(filters)}`),
    "tournaments"
  ).map(mapTournament);
}

export async function getPublicTournamentAnalytics(tournamentId: string) {
  return mapTournament(
    await getApi<unknown>(`/public/analytics/tournaments/${tournamentId}`)
  );
}

export async function getPublicAnalyticsSnapshot(filters?: AnalyticsFilters): Promise<AnalyticsSnapshot> {
  const [players, teams, heroes, tournaments] = await Promise.all([
    getPublicPlayerMetrics(filters),
    getPublicTeamMetrics(filters),
    getPublicHeroMetrics(filters),
    getPublicTournamentMetrics(filters)
  ]);

  return {
    heroes,
    players,
    teams,
    tournaments
  };
}


export async function getMyPlayerHeroPerformance(filters?: AnalyticsFilters, signal?: AbortSignal) {
  return analyticsArrayPayload(
    await getApiAuthenticated<unknown>(`/me/analytics/heroes${queryString(filters)}`, undefined, { signal }),
    "player hero performance"
  ).map(mapPlayerHeroPerformance);
}

export async function getMyHeroMastery(heroId: string, filters?: AnalyticsFilters, signal?: AbortSignal) {
  const cleanHeroId = heroId.trim();
  if (!cleanHeroId) {
    throw new Error("Hero id is required for hero mastery analytics.");
  }

  return mapHeroMasteryResponse(
    await getApiAuthenticated<unknown>(
      `/me/analytics/heroes/${encodeURIComponent(cleanHeroId)}/mastery${queryString(filters, {
        omitHeroId: true,
        omitProfileId: true
      })}`,
      undefined,
      { signal }
    )
  );
}



export async function getMyTeamAnalytics(filters?: AnalyticsFilters) {
  return mapCurrentTeamAnalyticsResponse(await getApiAuthenticated<unknown>(`/me/team/analytics${queryString(filters)}`));
}

export async function getOrganizerAnalytics(filters?: AnalyticsFilters) {
  return mapOrganizerAnalyticsResponse(await getApiAuthenticated<unknown>(`/organizer/analytics${queryString(filters)}`));
}

export async function getOrganizerTournamentAnalytics(tournamentId: string, filters?: AnalyticsFilters) {
  return mapOrganizerTournamentAnalyticsResponse(
    await getApiAuthenticated<unknown>(
      `/organizer/tournaments/${tournamentId}/analytics${queryString(filters, { omitTournamentId: true })}`
    )
  );
}

export async function getOrganizerTournamentLookups(limit?: number) {
  return analyticsArrayPayload(
    await getApiAuthenticated<unknown>(`/organizer/lookups/tournaments${queryString({ limit })}`),
    "organizer tournament lookups"
  ).map(mapOrganizerTournamentLookup);
}

export async function getMyTeamLookups(limit?: number) {
  return analyticsArrayPayload(
    await getApiAuthenticated<unknown>(`/me/lookups/teams${queryString({ limit })}`),
    "team lookups"
  ).map(mapTeamLookup);
}

export async function getTeamPlayerLookups(teamId: string, limit?: number) {
  return analyticsArrayPayload(
    await getApiAuthenticated<unknown>(`/teams/${teamId}/lookups/players${queryString({ limit })}`),
    "team player lookups"
  ).map(mapTeamPlayerLookup);
}


export async function compareAnalyticsTeams({ filters, teamAId, teamBId }: CompareAnalyticsTeamsInput, signal?: AbortSignal) {
  const params = new URLSearchParams();

  setStringParam(params, "teamAId", teamAId);
  setStringParam(params, "teamBId", teamBId);
  // Team Compare takes only the filters both teams share (tournament, hero, time); a profile filter is a 400.
  setStringParam(params, "tournamentId", filters?.tournamentId);
  setStringParam(params, "heroId", filters?.heroId);
  setStringParam(params, "from", filters?.from);
  setStringParam(params, "to", filters?.to);
  setLimitParam(params, filters?.limit);

  return mapTeamComparisonResponse(
    await getApiAuthenticated<unknown>(`/analytics/compare/teams?${params.toString()}`, undefined, { signal })
  );
}

export async function compareAnalyticsPlayers({ filters, profileAId, profileBId }: CompareAnalyticsPlayersInput, signal?: AbortSignal) {
  const params = new URLSearchParams();

  setStringParam(params, "profileAId", profileAId);
  setStringParam(params, "profileBId", profileBId);
  setStringParam(params, "tournamentId", filters?.tournamentId);
  setStringParam(params, "teamId", filters?.teamId);
  setStringParam(params, "profileId", filters?.profileId);
  setStringParam(params, "heroId", filters?.heroId);
  setStringParam(params, "from", filters?.from);
  setStringParam(params, "to", filters?.to);
  setLimitParam(params, filters?.limit);

  return mapPlayerComparisonResponse(
    await getApiAuthenticated<unknown>(`/analytics/compare/players?${params.toString()}`, undefined, { signal })
  );
}

export async function lookupPlayerComparisonCandidates({ filters, q, query, search }: LookupPlayerComparisonCandidatesInput) {
  const params = new URLSearchParams();
  const searchValue = query ?? q ?? search;
  const searchParam = playerComparisonSearchParam({ q, query });

  setStringParam(params, searchParam, searchValue);
  setStringParam(params, "tournamentId", filters?.tournamentId);
  setStringParam(params, "teamId", filters?.teamId);
  setStringParam(params, "heroId", filters?.heroId);
  setStringParam(params, "from", filters?.from);
  setStringParam(params, "to", filters?.to);
  setLimitParam(params, filters?.limit);

  return mapPlayerComparisonLookupResponse(
    await getApiAuthenticated<unknown>(`/analytics/compare/players/candidates?${params.toString()}`)
  );
}

export async function refreshAnalyticsAdmin() {
  return mapRefresh(await postApiAuthenticated<unknown>("/admin/analytics/refresh", undefined));
}

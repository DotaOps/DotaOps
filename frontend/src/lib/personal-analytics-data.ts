import { getApiAuthenticated } from "@/lib/api";

/**
 * The signed-in player's own analytics (phase 3, #163/#164): `GET /api/me/analytics/snapshot` and
 * `GET /api/me/analytics/form`. Contract: docs/reference/personal-analytics-snapshot-api.md.
 *
 * Mappers are defensive: a value the backend did not send (or sent with the wrong type) becomes `null`, never `0`,
 * because a missing value is not a zero (analytics-source-and-scope.md, section 15).
 */

export type PersonalAnalyticsState = "EMPTY" | "INSUFFICIENT_DATA" | "PARTIAL" | "OK";
export type PersonalGameContext = "application" | "standalone";
export type PersonalGameSide = "RADIANT" | "DIRE";
export type PersonalGameResult = "W" | "L";

/** Filters the personal endpoints accept. The profile is always the signed-in player's, so there is no profileId. */
export interface PersonalAnalyticsFilters {
  from?: string;
  heroId?: string;
  teamId?: string;
  to?: string;
  tournamentId?: string;
}

export interface PersonalAppliedFilters {
  from: string | null;
  heroId: string | null;
  teamId: string | null;
  to: string | null;
  tournamentId: string | null;
}

export interface PersonalCoverage {
  applicationLinkedGames: number | null;
  eligibleGames: number | null;
  excluded: {
    missingHero: number | null;
    missingPlayedAt: number | null;
    unknownOutcome: number | null;
  };
  imports: {
    failed: number | null;
    pending: number | null;
  };
  parsedGames: number | null;
  standaloneGames: number | null;
  unparsedGames: number | null;
}

export interface PersonalSummary {
  avgAssists: number | null;
  avgDeaths: number | null;
  avgGpm: number | null;
  avgHeroDamage: number | null;
  avgKills: number | null;
  avgXpm: number | null;
  games: number | null;
  kda: number | null;
  losses: number | null;
  winRate: number | null;
  wins: number | null;
}

export interface PersonalHeroRow {
  dotaHeroId: number | null;
  games: number | null;
  heroId: string;
  iconUrl: string | null;
  kda: number | null;
  losses: number | null;
  name: string | null;
  winRate: number | null;
  wins: number | null;
}

export interface PersonalRecentMatch {
  assists: number | null;
  context: PersonalGameContext | null;
  deaths: number | null;
  dotaMatchId: string | null;
  durationSeconds: number | null;
  gpm: number | null;
  heroIconUrl: string | null;
  heroId: string | null;
  heroName: string | null;
  kills: number | null;
  matchGameId: string | null;
  parsed: boolean | null;
  playedAt: string | null;
  side: PersonalGameSide | null;
  teamName: string | null;
  tournamentName: string | null;
  won: boolean | null;
  xpm: number | null;
}

export interface PersonalAnalyticsSnapshot {
  asOf: string | null;
  coverage: PersonalCoverage;
  filters: PersonalAppliedFilters;
  heroes: PersonalHeroRow[];
  minimumSample: number | null;
  recentMatches: PersonalRecentMatch[];
  state: PersonalAnalyticsState;
  summary: PersonalSummary;
  timeContext: {
    firstPlayedAt: string | null;
    lastPlayedAt: string | null;
  };
}

export interface PersonalFormSlice {
  avgGpm: number | null;
  avgXpm: number | null;
  firstPlayedAt: string | null;
  games: number | null;
  kda: number | null;
  lastPlayedAt: string | null;
  losses: number | null;
  /** Newest first. */
  results: PersonalGameResult[];
  winRate: number | null;
  wins: number | null;
}

export interface PersonalFormWindow {
  comparable: boolean;
  complete: boolean;
  current: PersonalFormSlice;
  previous: PersonalFormSlice;
  size: number;
}

export interface PersonalSplitRow<Key extends string> {
  games: number | null;
  insufficient: boolean;
  kda: number | null;
  key: Key;
  losses: number | null;
  winRate: number | null;
  wins: number | null;
}

export interface PersonalRecentForm {
  asOf: string | null;
  filters: PersonalAppliedFilters;
  minimumSample: number | null;
  splits: {
    context: PersonalSplitRow<PersonalGameContext>[];
    side: PersonalSplitRow<PersonalGameSide>[];
    sideUnknownGames: number | null;
  };
  state: PersonalAnalyticsState;
  totalGames: number | null;
  windows: PersonalFormWindow[];
}

/** Thrown when a response does not follow the contract (for example an unknown `state`). */
export class PersonalAnalyticsContractError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "PersonalAnalyticsContractError";
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function recordOf(value: unknown): Record<string, unknown> {
  return isRecord(value) ? value : {};
}

function nullableText(value: unknown) {
  return typeof value === "string" && value.trim() ? value : null;
}

function nullableNumber(value: unknown) {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function nullableCount(value: unknown) {
  return typeof value === "number" && Number.isInteger(value) && value >= 0 ? value : null;
}

function nullableBoolean(value: unknown) {
  return typeof value === "boolean" ? value : null;
}

/** Dota match ids arrive as strings; tolerate a number but keep it as digits. */
function nullableDotaMatchId(value: unknown) {
  if (typeof value === "number" && Number.isSafeInteger(value) && value > 0) {
    return String(value);
  }

  const text = nullableText(value);
  return text && /^\d+$/.test(text) ? text : null;
}

export function personalAnalyticsState(value: unknown): PersonalAnalyticsState | null {
  switch (value) {
    case "EMPTY":
    case "INSUFFICIENT_DATA":
    case "PARTIAL":
    case "OK":
      return value;
    default:
      return null;
  }
}

function gameContext(value: unknown): PersonalGameContext | null {
  const normalized = typeof value === "string" ? value.toLowerCase() : null;
  return normalized === "application" || normalized === "standalone" ? normalized : null;
}

function gameSide(value: unknown): PersonalGameSide | null {
  const normalized = typeof value === "string" ? value.toUpperCase() : null;
  return normalized === "RADIANT" || normalized === "DIRE" ? normalized : null;
}

function gameResult(value: unknown): PersonalGameResult | null {
  return value === "W" || value === "L" ? value : null;
}

function mapAppliedFilters(value: unknown): PersonalAppliedFilters {
  const record = recordOf(value);

  return {
    from: nullableText(record.from),
    heroId: nullableText(record.heroId),
    teamId: nullableText(record.teamId),
    to: nullableText(record.to),
    tournamentId: nullableText(record.tournamentId)
  };
}

function mapCoverage(value: unknown): PersonalCoverage {
  const record = recordOf(value);
  const excluded = recordOf(record.excluded);
  const imports = recordOf(record.imports);

  return {
    applicationLinkedGames: nullableCount(record.applicationLinkedGames),
    eligibleGames: nullableCount(record.eligibleGames),
    excluded: {
      missingHero: nullableCount(excluded.missingHero),
      missingPlayedAt: nullableCount(excluded.missingPlayedAt),
      unknownOutcome: nullableCount(excluded.unknownOutcome)
    },
    imports: {
      failed: nullableCount(imports.failed),
      pending: nullableCount(imports.pending)
    },
    parsedGames: nullableCount(record.parsedGames),
    standaloneGames: nullableCount(record.standaloneGames),
    unparsedGames: nullableCount(record.unparsedGames)
  };
}

function mapSummary(value: unknown): PersonalSummary {
  const record = recordOf(value);

  return {
    avgAssists: nullableNumber(record.avgAssists),
    avgDeaths: nullableNumber(record.avgDeaths),
    avgGpm: nullableNumber(record.avgGpm),
    avgHeroDamage: nullableNumber(record.avgHeroDamage),
    avgKills: nullableNumber(record.avgKills),
    avgXpm: nullableNumber(record.avgXpm),
    games: nullableCount(record.games),
    kda: nullableNumber(record.kda),
    losses: nullableCount(record.losses),
    winRate: nullableNumber(record.winRate),
    wins: nullableCount(record.wins)
  };
}

export function mapPersonalHeroRow(value: unknown): PersonalHeroRow | null {
  if (!isRecord(value)) {
    return null;
  }

  const heroId = nullableText(value.heroId);
  if (!heroId) {
    return null;
  }

  return {
    dotaHeroId: nullableCount(value.dotaHeroId),
    games: nullableCount(value.games),
    heroId,
    iconUrl: nullableText(value.iconUrl),
    kda: nullableNumber(value.kda),
    losses: nullableCount(value.losses),
    name: nullableText(value.name),
    winRate: nullableNumber(value.winRate),
    wins: nullableCount(value.wins)
  };
}

export function mapPersonalRecentMatch(value: unknown): PersonalRecentMatch | null {
  if (!isRecord(value)) {
    return null;
  }

  const matchGameId = nullableText(value.matchGameId);
  const dotaMatchId = nullableDotaMatchId(value.dotaMatchId);
  if (!matchGameId && !dotaMatchId) {
    return null;
  }

  return {
    assists: nullableCount(value.assists),
    context: gameContext(value.context),
    deaths: nullableCount(value.deaths),
    dotaMatchId,
    durationSeconds: nullableCount(value.durationSeconds),
    gpm: nullableNumber(value.gpm),
    heroIconUrl: nullableText(value.heroIconUrl),
    heroId: nullableText(value.heroId),
    heroName: nullableText(value.heroName),
    kills: nullableCount(value.kills),
    matchGameId,
    parsed: nullableBoolean(value.parsed),
    playedAt: nullableText(value.playedAt),
    side: gameSide(value.side),
    teamName: nullableText(value.teamName),
    tournamentName: nullableText(value.tournamentName),
    won: nullableBoolean(value.won),
    xpm: nullableNumber(value.xpm)
  };
}

function mapList<T>(value: unknown, mapper: (row: unknown) => T | null) {
  return (Array.isArray(value) ? value : []).map(mapper).filter((row): row is T => row !== null);
}

function requireState(value: unknown, endpoint: string) {
  const state = personalAnalyticsState(value);

  if (!state) {
    throw new PersonalAnalyticsContractError(`Unexpected ${endpoint} state.`);
  }

  return state;
}

export function mapPersonalAnalyticsSnapshot(value: unknown): PersonalAnalyticsSnapshot {
  if (!isRecord(value)) {
    throw new PersonalAnalyticsContractError("Unexpected snapshot response.");
  }

  const timeContext = recordOf(value.timeContext);

  return {
    asOf: nullableText(value.asOf),
    coverage: mapCoverage(value.coverage),
    filters: mapAppliedFilters(value.filters),
    heroes: mapList(value.heroes, mapPersonalHeroRow),
    minimumSample: nullableCount(value.minimumSample),
    recentMatches: mapList(value.recentMatches, mapPersonalRecentMatch),
    state: requireState(value.state, "snapshot"),
    summary: mapSummary(value.summary),
    timeContext: {
      firstPlayedAt: nullableText(timeContext.firstPlayedAt),
      lastPlayedAt: nullableText(timeContext.lastPlayedAt)
    }
  };
}

function mapFormSlice(value: unknown): PersonalFormSlice {
  const record = recordOf(value);

  return {
    avgGpm: nullableNumber(record.avgGpm),
    avgXpm: nullableNumber(record.avgXpm),
    firstPlayedAt: nullableText(record.firstPlayedAt),
    games: nullableCount(record.games),
    kda: nullableNumber(record.kda),
    lastPlayedAt: nullableText(record.lastPlayedAt),
    losses: nullableCount(record.losses),
    results: mapList(record.results, gameResult),
    winRate: nullableNumber(record.winRate),
    wins: nullableCount(record.wins)
  };
}

export function mapPersonalFormWindow(value: unknown): PersonalFormWindow | null {
  if (!isRecord(value)) {
    return null;
  }

  const size = nullableCount(value.size);
  if (!size) {
    return null;
  }

  const complete = value.complete === true;

  return {
    // A change between windows is shown only when the backend says both windows are full.
    comparable: complete && value.comparable === true,
    complete,
    current: mapFormSlice(value.current),
    previous: mapFormSlice(value.previous),
    size
  };
}

function splitRowMapper<Key extends string>(keyOf: (value: unknown) => Key | null) {
  return (value: unknown): PersonalSplitRow<Key> | null => {
    if (!isRecord(value)) {
      return null;
    }

    const key = keyOf(value.key);
    if (!key) {
      return null;
    }

    return {
      games: nullableCount(value.games),
      // Unknown means "do not draw conclusions", so treat a missing flag as insufficient.
      insufficient: value.insufficient !== false,
      kda: nullableNumber(value.kda),
      key,
      losses: nullableCount(value.losses),
      winRate: nullableNumber(value.winRate),
      wins: nullableCount(value.wins)
    };
  };
}

export function mapPersonalRecentForm(value: unknown): PersonalRecentForm {
  if (!isRecord(value)) {
    throw new PersonalAnalyticsContractError("Unexpected recent form response.");
  }

  const splits = recordOf(value.splits);

  return {
    asOf: nullableText(value.asOf),
    filters: mapAppliedFilters(value.filters),
    minimumSample: nullableCount(value.minimumSample),
    splits: {
      context: mapList(splits.context, splitRowMapper(gameContext)),
      side: mapList(splits.side, splitRowMapper(gameSide)),
      sideUnknownGames: nullableCount(splits.sideUnknownGames)
    },
    state: requireState(value.state, "recent form"),
    totalGames: nullableCount(value.totalGames),
    windows: mapList(value.windows, mapPersonalFormWindow).sort((first, second) => first.size - second.size)
  };
}

/** Query string for the personal endpoints: `from`/`to` as UTC ISO instants, ids as given. */
export function personalAnalyticsQuery(filters?: PersonalAnalyticsFilters) {
  const params = new URLSearchParams();
  const entries: [keyof PersonalAnalyticsFilters, string | undefined][] = [
    ["from", filters?.from],
    ["to", filters?.to],
    ["heroId", filters?.heroId],
    ["teamId", filters?.teamId],
    ["tournamentId", filters?.tournamentId]
  ];

  for (const [key, value] of entries) {
    const clean = value?.trim();
    if (clean) {
      params.set(key, clean);
    }
  }

  const query = params.toString();
  return query ? `?${query}` : "";
}

/** Stable key for a filter set: equal filters give an equal key, whatever the property order. */
export function personalAnalyticsFilterKey(filters?: PersonalAnalyticsFilters) {
  return personalAnalyticsQuery(filters) || "?";
}

export async function getPersonalAnalyticsSnapshot(filters: PersonalAnalyticsFilters | undefined, signal?: AbortSignal) {
  return mapPersonalAnalyticsSnapshot(
    await getApiAuthenticated<unknown>(`/me/analytics/snapshot${personalAnalyticsQuery(filters)}`, undefined, { signal })
  );
}

export async function getPersonalRecentForm(filters: PersonalAnalyticsFilters | undefined, signal?: AbortSignal) {
  return mapPersonalRecentForm(
    await getApiAuthenticated<unknown>(`/me/analytics/form${personalAnalyticsQuery(filters)}`, undefined, { signal })
  );
}

export async function getPersonalMatchHistory(page: number, signal: AbortSignal) {
  const data = await getApiAuthenticated<unknown>(`/me/analytics/history?page=${page}`, undefined, { signal });
  if (!isRecord(data) || data.page !== page || !Array.isArray(data.games)) {
    throw new Error("Invalid personal history page.");
  }
  const total = nullableCount(data.total);
  const withDetails = nullableCount(data.withDetails);
  const size = nullableCount(data.size);
  if (total === null || withDetails === null || withDetails > total || !size) {
    throw new Error("Invalid personal history totals.");
  }
  return { games: mapList(data.games, mapPersonalRecentMatch), page, size, total, withDetails };
}

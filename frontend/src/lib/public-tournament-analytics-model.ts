/*
 * Filters, paths and texts of Tournament Analytics V1 (docs/reference/public-analytics-api.md section 22). Pure and without value
 * imports, so it is unit-tested directly.
 */

/** The filters of the Analytics tab; `null` is no filter. Dates are days (`YYYY-MM-DD`), counted in UTC. */
export interface TournamentAnalyticsFilters {
  fromDay: string | null;
  groupId: string | null;
  heroId: string | null;
  stage: string | null;
  teamId: string | null;
  toDay: string | null;
}

export const EMPTY_TOURNAMENT_ANALYTICS_FILTERS: TournamentAnalyticsFilters = {
  fromDay: null,
  groupId: null,
  heroId: null,
  stage: null,
  teamId: null,
  toDay: null
};

const DAY = /^\d{4}-\d{2}-\d{2}$/;

function isDay(value: string | null): value is string {
  return value !== null && DAY.test(value) && !Number.isNaN(Date.parse(`${value}T00:00:00Z`));
}

/** `?stage=…&groupId=…&teamId=…&heroId=…&from=…&to=…`, empty values left out; `""` when there is nothing. */
export function tournamentAnalyticsQuery(filters: TournamentAnalyticsFilters) {
  const params = new URLSearchParams();
  const entries: [string, string | null][] = [
    ["stage", filters.stage],
    ["groupId", filters.groupId],
    ["teamId", filters.teamId],
    ["heroId", filters.heroId],
    ["from", isDay(filters.fromDay) ? `${filters.fromDay}T00:00:00Z` : null],
    ["to", isDay(filters.toDay) ? `${filters.toDay}T23:59:59Z` : null]
  ];

  for (const [name, value] of entries) {
    if (value) {
      params.set(name, value);
    }
  }

  const query = params.toString();
  return query ? `?${query}` : "";
}

export function tournamentAnalyticsApiPath(tournamentId: string, filters: TournamentAnalyticsFilters) {
  return `/public/tournaments/${encodeURIComponent(tournamentId)}/analytics${tournamentAnalyticsQuery(filters)}`;
}

export function hasTournamentAnalyticsFilters(filters: TournamentAnalyticsFilters) {
  return Object.values(filters).some((value) => value !== null && value !== "");
}

/** The day range is backwards: the API would answer 400, so the tab says so instead of asking. */
export function isBackwardsRange(filters: Pick<TournamentAnalyticsFilters, "fromDay" | "toDay">) {
  return isDay(filters.fromDay) && isDay(filters.toDay) && filters.fromDay > filters.toDay;
}

/* The stage select holds stages and groups: `stage:<name>` or `group:<id>`. */

export interface ScopeOption {
  label: string;
  value: string;
}

export function scopeOptions(
  stages: readonly string[],
  groups: ReadonlyArray<{ id: string; name: string | null; stage: string | null }>
): ScopeOption[] {
  const options: ScopeOption[] = [];

  for (const stage of stages) {
    options.push({ label: stage, value: `stage:${stage}` });
    for (const group of groups.filter((entry) => entry.stage === stage)) {
      options.push({ label: `${stage} · ${group.name ?? "Group"}`, value: `group:${group.id}` });
    }
  }

  for (const group of groups.filter((entry) => !entry.stage || !stages.includes(entry.stage))) {
    options.push({ label: group.name ?? "Group", value: `group:${group.id}` });
  }

  return options;
}

export function scopeValue(filters: Pick<TournamentAnalyticsFilters, "groupId" | "stage">) {
  if (filters.groupId) {
    return `group:${filters.groupId}`;
  }
  return filters.stage ? `stage:${filters.stage}` : "";
}

/** The filters with the stage select's value; `""` clears both. */
export function withScopeValue(filters: TournamentAnalyticsFilters, value: string): TournamentAnalyticsFilters {
  if (value.startsWith("group:")) {
    return { ...filters, groupId: value.slice("group:".length) || null, stage: null };
  }
  if (value.startsWith("stage:")) {
    return { ...filters, groupId: null, stage: value.slice("stage:".length) || null };
  }
  return { ...filters, groupId: null, stage: null };
}

/* Texts */

export function coverageSummary(coverage: { gamesImported: number; gamesPlayed: number }) {
  if (coverage.gamesPlayed === 0) {
    return "No games played in this scope yet.";
  }
  const games = coverage.gamesPlayed === 1 ? "game" : "games";
  return `${coverage.gamesImported} of ${coverage.gamesPlayed} played ${games} imported`;
}

/** What is missing from the sample, e.g. `"2 pending, 1 failed, 3 not imported"`; `null` when nothing is. */
export function coverageMissing(coverage: { gamesFailed: number; gamesNotImported: number; gamesPending: number }) {
  const parts = [
    coverage.gamesPending > 0 ? `${coverage.gamesPending} pending` : null,
    coverage.gamesFailed > 0 ? `${coverage.gamesFailed} failed` : null,
    coverage.gamesNotImported > 0 ? `${coverage.gamesNotImported} not imported` : null
  ].filter((part): part is string => part !== null);
  return parts.length > 0 ? parts.join(", ") : null;
}

/** `"Groups · Group A"`, `"Playoffs"`, `"Main stage"` for a series without a stage. */
export function stageSplitLabel(split: { groupName: string | null; stage: string | null }) {
  const stage = split.stage ?? "Main stage";
  return split.groupName ? `${stage} · ${split.groupName}` : stage;
}

/** `"62.5%"`; `"—"` without a value. */
export function formatRatePct(value: number | null) {
  if (value === null || !Number.isFinite(value)) {
    return "—";
  }
  return `${Number.isInteger(value) ? value : value.toFixed(1)}%`;
}

/** `"35:04"`; `"—"` without a value. */
export function formatDurationClock(seconds: number | null) {
  if (seconds === null || !Number.isFinite(seconds) || seconds < 0) {
    return "—";
  }
  const whole = Math.round(seconds);
  return `${Math.floor(whole / 60)}:${String(whole % 60).padStart(2, "0")}`;
}

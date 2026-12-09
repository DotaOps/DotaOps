import { getApiAuthenticated } from "@/lib/api";
import {
  personalAnalyticsQuery,
  personalAnalyticsState,
  type PersonalAnalyticsFilters,
  type PersonalAnalyticsState
} from "@/lib/personal-analytics-data";
import { teamAnalyticsQuery, type TeamAnalyticsFilters } from "@/lib/team-analytics-data";

/**
 * Benchmarks (#165): `GET /api/me/analytics/benchmarks` and `GET /api/teams/{teamId}/benchmarks`.
 * Method and contract: docs/reference/analytics-benchmarks.md. Percentiles are whole numbers where higher is always better
 * (deaths already inverted); below a minimum they are `null`, never `0`.
 */

export type BenchmarkWindow = 10 | 20 | 50;

export const benchmarkWindows: BenchmarkWindow[] = [10, 20, 50];

export interface PersonalBenchmarkMetric {
  games: number;
  key: string;
  medianValue: number | null;
  percentile: number | null;
  state: PersonalAnalyticsState;
}

export interface PersonalBenchmarks {
  cohort: string;
  gamesInWindow: number;
  gamesWithoutBenchmarks: number;
  metrics: PersonalBenchmarkMetric[];
  minimumGames: number;
  state: PersonalAnalyticsState;
  window: number;
}

export interface TeamBenchmarkMetric {
  cohortMedian: number | null;
  cohortSize: number;
  games: number;
  higherIsBetter: boolean;
  key: string;
  percentile: number | null;
  state: PersonalAnalyticsState;
  value: number | null;
}

export interface TeamBenchmarkPlayer {
  currentMember: boolean;
  displayName: string;
  games: number;
  metrics: TeamBenchmarkMetric[];
  position: number;
  profileId: string;
}

export interface TeamBenchmarks {
  cohort: string;
  minimumCohort: number;
  minimumGames: number;
  players: TeamBenchmarkPlayer[];
  tournamentName: string | null;
}

export class BenchmarkContractError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "BenchmarkContractError";
  }
}

const metricLabels: Record<string, string> = {
  assists_per_min: "Assists / min",
  deaths_per_min: "Deaths / min",
  denies_per_min: "Denies / min",
  gold_per_min: "GPM",
  hero_damage_per_min: "Hero damage / min",
  hero_healing_per_min: "Healing / min",
  kills_per_min: "Kills / min",
  lane_efficiency_pct: "Lane efficiency %",
  last_hits_per_min: "Last hits / min",
  teamfight_participation: "Teamfight participation %",
  tower_damage: "Tower damage",
  tower_damage_per_min: "Tower damage / min",
  xp_per_min: "XPM"
};

export function benchmarkMetricLabel(key: string) {
  return metricLabels[key] ?? key.replaceAll("_", " ");
}

const positionNames: Record<number, string> = {
  1: "carries",
  2: "mids",
  3: "offlaners",
  4: "soft supports",
  5: "hard supports"
};

export function benchmarkPositionName(position: number) {
  return positionNames[position] ?? `position ${position} players`;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function text(value: unknown) {
  return typeof value === "string" && value.trim() ? value : null;
}

function number(value: unknown) {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function count(value: unknown) {
  const parsed = number(value);
  return parsed !== null && parsed >= 0 ? Math.round(parsed) : 0;
}

function percentile(value: unknown) {
  const parsed = number(value);
  return parsed !== null && parsed >= 0 && parsed <= 100 ? Math.round(parsed) : null;
}

function records(value: unknown) {
  return Array.isArray(value) ? value.filter(isRecord) : [];
}

function state(value: unknown) {
  return personalAnalyticsState(value) ?? "INSUFFICIENT_DATA";
}

export function mapPersonalBenchmarks(value: unknown): PersonalBenchmarks {
  if (!isRecord(value) || !personalAnalyticsState(value.state)) {
    throw new BenchmarkContractError("Unexpected benchmarks response.");
  }

  return {
    cohort: text(value.cohort) ?? "OpenDota hero benchmark",
    gamesInWindow: count(value.gamesInWindow),
    gamesWithoutBenchmarks: count(value.gamesWithoutBenchmarks),
    metrics: records(value.metrics).map((metric) => ({
      games: count(metric.games),
      key: text(metric.key) ?? "unknown",
      medianValue: number(metric.medianValue),
      percentile: percentile(metric.percentile),
      state: state(metric.state)
    })),
    minimumGames: count(value.minimumGames),
    state: state(value.state),
    window: count(value.window)
  };
}

export function mapTeamBenchmarks(value: unknown): TeamBenchmarks {
  if (!isRecord(value) || !Array.isArray(value.players)) {
    throw new BenchmarkContractError("Unexpected team benchmarks response.");
  }

  const scope = isRecord(value.scope) ? value.scope : {};

  return {
    cohort: text(value.cohort) ?? "Players at the same position",
    minimumCohort: count(value.minimumCohort),
    minimumGames: count(value.minimumGames),
    players: records(value.players).map((player) => ({
      currentMember: player.currentMember === true,
      displayName: text(player.displayName) ?? "Unknown player",
      games: count(player.games),
      metrics: records(player.metrics).map((metric) => ({
        cohortMedian: number(metric.cohortMedian),
        cohortSize: count(metric.cohortSize),
        games: count(metric.games),
        higherIsBetter: metric.higherIsBetter !== false,
        key: text(metric.key) ?? "unknown",
        percentile: percentile(metric.percentile),
        state: state(metric.state),
        value: number(metric.value)
      })),
      position: count(player.position),
      profileId: text(player.profileId) ?? "unknown-player"
    })),
    tournamentName: text(scope.tournamentName)
  };
}

export async function getPersonalBenchmarks(window: BenchmarkWindow, filters: PersonalAnalyticsFilters, signal?: AbortSignal) {
  const params = new URLSearchParams(personalAnalyticsQuery(filters));
  params.set("window", String(window));
  return mapPersonalBenchmarks(
    await getApiAuthenticated<unknown>(`/me/analytics/benchmarks?${params}`, undefined, { signal })
  );
}

/** Team benchmarks take the tournament and time filters only; a hero filter would make the cohort too small. */
export async function getTeamBenchmarks(teamId: string, filters: TeamAnalyticsFilters | undefined, signal?: AbortSignal) {
  const scoped = filters ? { ...filters, heroId: undefined } : undefined;
  return mapTeamBenchmarks(
    await getApiAuthenticated<unknown>(
      `/teams/${encodeURIComponent(teamId)}/benchmarks${teamAnalyticsQuery(scoped)}`,
      undefined,
      { signal }
    )
  );
}

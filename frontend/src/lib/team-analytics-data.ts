import { getApiAuthenticated } from "@/lib/api";
import { personalAnalyticsState, type PersonalAnalyticsState } from "@/lib/personal-analytics-data";

/**
 * Team Analytics V1 (#169): `GET /api/teams/{teamId}/analytics`. Contract: docs/reference/team-analytics-api.md.
 *
 * Counts only tournament games, and each player for the team they played for in that game, so a roster change does
 * not rewrite history. A missing value is `null`, never `0`.
 */

export type TeamAnalyticsAccess = "member" | "organizer";
export type TeamSeriesResult = "WON" | "LOST" | "UNDECIDED";

export interface TeamAnalyticsFilters {
  from?: string;
  heroId?: string;
  to?: string;
  tournamentId?: string;
}

export interface TeamAnalyticsSeries {
  bestOf: number | null;
  gamesInScope: number | null;
  gamesWon: number | null;
  matchId: string;
  opponentName: string | null;
  playedAt: string | null;
  result: TeamSeriesResult;
  roundName: string | null;
  scoreAgainst: number | null;
  scoreFor: number | null;
  tournamentName: string | null;
}

export interface TeamAnalyticsHero {
  games: number | null;
  heroId: string;
  iconUrl: string | null;
  losses: number | null;
  name: string | null;
  players: number | null;
  winRate: number | null;
  wins: number | null;
}

export interface TeamAnalyticsPlayer {
  avgGpm: number | null;
  avgXpm: number | null;
  currentMember: boolean;
  displayName: string | null;
  games: number | null;
  heroes: number | null;
  kda: number | null;
  lastPlayedAt: string | null;
  losses: number | null;
  profileId: string;
  winRate: number | null;
  wins: number | null;
}

export interface TeamAnalyticsTournament {
  games: number | null;
  losses: number | null;
  seriesPlayed: number | null;
  seriesWon: number | null;
  tournamentId: string;
  tournamentName: string | null;
  winRate: number | null;
  wins: number | null;
}

export interface TeamAnalytics {
  asOf: string | null;
  coverage: {
    games: number | null;
    /** Decided games without all ten player rows, left out of every figure (#170). */
    incompleteGames: number | null;
    missingPlayedAt: number | null;
    series: number | null;
    unknownOutcome: number | null;
    unlinkedPlayerRows: number | null;
  };
  form: {
    games: number | null;
    losses: number | null;
    results: ("W" | "L")[];
    winRate: number | null;
    wins: number | null;
  };
  heroPool: TeamAnalyticsHero[];
  minimumSample: number | null;
  players: TeamAnalyticsPlayer[];
  scope: {
    access: TeamAnalyticsAccess | null;
    tournamentId: string | null;
  };
  series: TeamAnalyticsSeries[];
  state: PersonalAnalyticsState;
  summary: {
    avgDurationSeconds: number | null;
    avgTeamDeaths: number | null;
    avgTeamKills: number | null;
    games: number | null;
    losses: number | null;
    seriesLost: number | null;
    seriesPlayed: number | null;
    seriesWinRate: number | null;
    seriesWon: number | null;
    winRate: number | null;
    wins: number | null;
  };
  team: { id: string; logoUrl: string | null; name: string | null; tag: string | null } | null;
  tournaments: TeamAnalyticsTournament[];
}

export class TeamAnalyticsContractError extends Error {
  constructor(message: string) {
    super(message);
    this.name = "TeamAnalyticsContractError";
  }
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function recordOf(value: unknown): Record<string, unknown> {
  return isRecord(value) ? value : {};
}

function text(value: unknown) {
  return typeof value === "string" && value.trim() ? value : null;
}

function number(value: unknown) {
  return typeof value === "number" && Number.isFinite(value) ? value : null;
}

function count(value: unknown) {
  const parsed = number(value);
  return parsed !== null && parsed >= 0 ? Math.round(parsed) : null;
}

function list<T>(value: unknown, mapper: (row: Record<string, unknown>) => T | null): T[] {
  return Array.isArray(value) ? value.filter(isRecord).map(mapper).filter((row): row is T => row !== null) : [];
}

function seriesResult(value: unknown): TeamSeriesResult {
  return value === "WON" || value === "LOST" ? value : "UNDECIDED";
}

export function mapTeamAnalytics(value: unknown): TeamAnalytics {
  if (!isRecord(value)) {
    throw new TeamAnalyticsContractError("Unexpected team analytics response.");
  }

  const state = personalAnalyticsState(value.state);
  if (!state) {
    throw new TeamAnalyticsContractError("Team analytics response has no state.");
  }

  const team = recordOf(value.team);
  const scope = recordOf(value.scope);
  const coverage = recordOf(value.coverage);
  const summary = recordOf(value.summary);
  const form = recordOf(value.form);
  const teamId = text(team.id);

  return {
    asOf: text(value.asOf),
    coverage: {
      games: count(coverage.games),
      incompleteGames: count(coverage.incompleteGames),
      missingPlayedAt: count(coverage.missingPlayedAt),
      series: count(coverage.series),
      unknownOutcome: count(coverage.unknownOutcome),
      unlinkedPlayerRows: count(coverage.unlinkedPlayerRows)
    },
    form: {
      games: count(form.games),
      losses: count(form.losses),
      results: Array.isArray(form.results)
        ? form.results.filter((result): result is "W" | "L" => result === "W" || result === "L")
        : [],
      winRate: number(form.winRate),
      wins: count(form.wins)
    },
    heroPool: list(value.heroPool, (row) => {
      const heroId = text(row.heroId);
      return heroId
        ? {
            games: count(row.games),
            heroId,
            iconUrl: text(row.iconUrl),
            losses: count(row.losses),
            name: text(row.name),
            players: count(row.players),
            winRate: number(row.winRate),
            wins: count(row.wins)
          }
        : null;
    }),
    minimumSample: count(value.minimumSample),
    players: list(value.players, (row) => {
      const profileId = text(row.profileId);
      return profileId
        ? {
            avgGpm: number(row.avgGpm),
            avgXpm: number(row.avgXpm),
            currentMember: row.currentMember === true,
            displayName: text(row.displayName),
            games: count(row.games),
            heroes: count(row.heroes),
            kda: number(row.kda),
            lastPlayedAt: text(row.lastPlayedAt),
            losses: count(row.losses),
            profileId,
            winRate: number(row.winRate),
            wins: count(row.wins)
          }
        : null;
    }),
    scope: {
      access: scope.access === "member" || scope.access === "organizer" ? scope.access : null,
      tournamentId: text(scope.tournamentId)
    },
    series: list(value.series, (row) => {
      const matchId = text(row.matchId);
      return matchId
        ? {
            bestOf: count(row.bestOf),
            gamesInScope: count(row.gamesInScope),
            gamesWon: count(row.gamesWon),
            matchId,
            opponentName: text(row.opponentName),
            playedAt: text(row.playedAt),
            result: seriesResult(row.result),
            roundName: text(row.roundName),
            scoreAgainst: count(row.scoreAgainst),
            scoreFor: count(row.scoreFor),
            tournamentName: text(row.tournamentName)
          }
        : null;
    }),
    state,
    summary: {
      avgDurationSeconds: count(summary.avgDurationSeconds),
      avgTeamDeaths: number(summary.avgTeamDeaths),
      avgTeamKills: number(summary.avgTeamKills),
      games: count(summary.games),
      losses: count(summary.losses),
      seriesLost: count(summary.seriesLost),
      seriesPlayed: count(summary.seriesPlayed),
      seriesWinRate: number(summary.seriesWinRate),
      seriesWon: count(summary.seriesWon),
      winRate: number(summary.winRate),
      wins: count(summary.wins)
    },
    team: teamId ? { id: teamId, logoUrl: text(team.logoUrl), name: text(team.name), tag: text(team.tag) } : null,
    tournaments: list(value.tournaments, (row) => {
      const tournamentId = text(row.tournamentId);
      return tournamentId
        ? {
            games: count(row.games),
            losses: count(row.losses),
            seriesPlayed: count(row.seriesPlayed),
            seriesWon: count(row.seriesWon),
            tournamentId,
            tournamentName: text(row.tournamentName),
            winRate: number(row.winRate),
            wins: count(row.wins)
          }
        : null;
    })
  };
}

/** Query string: `from`/`to` as UTC ISO instants, ids as given. */
export function teamAnalyticsQuery(filters?: TeamAnalyticsFilters) {
  const params = new URLSearchParams();
  for (const key of ["from", "to", "tournamentId", "heroId"] as const) {
    const clean = filters?.[key]?.trim();
    if (clean) {
      params.set(key, clean);
    }
  }

  const query = params.toString();
  return query ? `?${query}` : "";
}

export async function getTeamAnalytics(teamId: string, filters: TeamAnalyticsFilters | undefined, signal?: AbortSignal) {
  return mapTeamAnalytics(
    await getApiAuthenticated<unknown>(
      `/teams/${encodeURIComponent(teamId)}/analytics${teamAnalyticsQuery(filters)}`,
      undefined,
      { signal }
    )
  );
}

import { getPagedApi } from "@/lib/api";
import type { GameHeroRef, GameSide, GameTeamRef } from "@/lib/public-game-data";
import { mapTournamentAnalytics } from "@/lib/public-tournament-analytics-parse";
import { tournamentAnalyticsApiPath, type TournamentAnalyticsFilters } from "@/lib/public-tournament-analytics-model";

/**
 * Tournament Analytics V1 (`GET /api/public/tournaments/{id}/analytics`, docs/reference/public-analytics-api.md section 22).
 * Series and game results come from the tournament's records; durations, sides, kills and heroes from the imported
 * games (the sample). A `null` number means unavailable, never zero.
 */

export interface TournamentAnalyticsGroup {
  id: string;
  name: string | null;
  stage: string | null;
}

export interface TournamentAnalyticsOptions {
  groups: TournamentAnalyticsGroup[];
  heroes: GameHeroRef[];
  stages: string[];
  teams: GameTeamRef[];
}

export interface TournamentSeriesCounts {
  cancelled: number;
  finished: number;
  live: number;
  /** Scheduled or ready. */
  scheduled: number;
  total: number;
}

export interface TournamentCoverage {
  gamesFailed: number;
  gamesImported: number;
  gamesNotImported: number;
  gamesParsed: number;
  gamesPending: number;
  /** Games of the series in scope that were played (a winner, a Dota match id or stats). */
  gamesPlayed: number;
  gamesWithDraft: number;
  importedPercent: number | null;
  /** Some played games are not imported. */
  partial: boolean;
}

export interface TournamentGameRef {
  direTeam: GameTeamRef | null;
  dotaMatchId: string | null;
  durationSeconds: number;
  matchId: string | null;
  radiantTeam: GameTeamRef | null;
  winnerSide: GameSide | null;
}

export interface TournamentOverview {
  avgDurationSeconds: number | null;
  avgKillsPerGame: number | null;
  /** Imported games in scope: the sample. */
  games: number;
  longest: TournamentGameRef | null;
  shortest: TournamentGameRef | null;
  totalKills: number | null;
}

export interface TournamentSides {
  direWins: number;
  games: number;
  radiantWinRate: number | null;
  radiantWins: number;
}

export interface TournamentTeamRecord {
  avgDurationSeconds: number | null;
  games: number;
  importedGames: number;
  losses: number;
  series: number;
  seriesLosses: number;
  seriesWins: number;
  team: GameTeamRef | null;
  winRate: number | null;
  wins: number;
}

export interface TournamentHeroMeta {
  banRate: number | null;
  bans: number;
  contestRate: number | null;
  hero: GameHeroRef | null;
  losses: number;
  pickRate: number | null;
  picks: number;
  winRate: number | null;
  wins: number;
}

export interface TournamentStageSplit {
  avgDurationSeconds: number | null;
  direWins: number;
  gamesImported: number;
  gamesPlayed: number;
  groupId: string | null;
  groupName: string | null;
  radiantWins: number;
  series: number;
  seriesFinished: number;
  stage: string | null;
}

export interface TournamentAnalytics {
  coverage: TournamentCoverage;
  heroes: TournamentHeroMeta[];
  options: TournamentAnalyticsOptions;
  overview: TournamentOverview;
  series: TournamentSeriesCounts;
  sides: TournamentSides;
  stages: TournamentStageSplit[];
  teams: TournamentTeamRecord[];
}

/** One public tournament's analytics. A tournament that is not public rejects with an `ApiRequestError` of 404. */
export async function getTournamentAnalytics(
  tournamentId: string,
  filters: TournamentAnalyticsFilters,
  signal?: AbortSignal
): Promise<TournamentAnalytics> {
  return mapTournamentAnalytics(await getPagedApi<unknown>(tournamentAnalyticsApiPath(tournamentId, filters), { signal }));
}

import { getPagedApi } from "@/lib/api";
import type { GameHeroRef, GamePlayerRef, GameSide, GameTeamRef, GameTournamentRef } from "@/lib/public-game-data";
import { mapPublicSeries } from "@/lib/public-series-parse";

/**
 * One public series as a whole (`GET /api/public/matches/{matchId}/analytics`, docs/reference/public-analytics-api.md
 * section 21). Totals count only the series' imported games; every number may be `null`, which means unavailable,
 * never zero. Advanced values (wards, stuns, towers, Roshan, teamfights) come only from parsed games.
 */

/** `IMPORTED`: has stats and a game page. `PENDING`/`FAILED`: the import is queued or failed. */
export type SeriesGameState = "IMPORTED" | "PENDING" | "FAILED" | "NOT_IMPORTED";

export interface SeriesInfo {
  bestOf: number;
  finishedAt: string | null;
  id: string;
  roundName: string | null;
  roundNumber: number | null;
  scheduledAt: string | null;
  scoreA: number;
  scoreB: number;
  seriesNumber: number | null;
  stageName: string | null;
  startedAt: string | null;
  /** `scheduled`, `ready`, `live`, `finished` or `cancelled`. */
  status: string | null;
  teamA: GameTeamRef | null;
  teamB: GameTeamRef | null;
  winnerTeamId: string | null;
}

export interface SeriesCoverage {
  bestOf: number;
  gamesFailed: number;
  gamesImported: number;
  gamesNotImported: number;
  gamesParsed: number;
  gamesPending: number;
  /** The larger of the series score's game count and the decided or imported games. */
  gamesPlayed: number;
}

export interface SeriesGame {
  /** False when some of the ten player rows are missing. */
  complete: boolean;
  direHeroes: GameHeroRef[];
  direScore: number | null;
  direTeam: GameTeamRef | null;
  /** Set only for an imported game, which has a game page. */
  dotaMatchId: string | null;
  durationSeconds: number | null;
  gameNumber: number | null;
  parsed: boolean;
  radiantHeroes: GameHeroRef[];
  radiantScore: number | null;
  radiantTeam: GameTeamRef | null;
  startedAt: string | null;
  state: SeriesGameState;
  winnerSide: GameSide | null;
  winnerTeamId: string | null;
}

export interface SeriesHeroGames {
  games: number;
  hero: GameHeroRef | null;
  wins: number;
}

export interface SeriesTeam {
  assists: number | null;
  avgGpm: number | null;
  avgXpm: number | null;
  deaths: number | null;
  denies: number | null;
  games: number;
  healing: number | null;
  heroDamage: number | null;
  heroes: SeriesHeroGames[];
  kills: number | null;
  lastHits: number | null;
  observersPlaced: number | null;
  /** The games the advanced values come from. */
  parsedGames: number;
  roshanKills: number | null;
  sentriesPlaced: number | null;
  stunSeconds: number | null;
  team: GameTeamRef | null;
  towerDamage: number | null;
  towerKills: number | null;
  wins: number;
}

export interface SeriesPlayer {
  assists: number | null;
  avgGpm: number | null;
  avgLastHits: number | null;
  avgNetWorth: number | null;
  /** Share of the team's fights, 0–1. */
  avgTeamfightParticipation: number | null;
  avgXpm: number | null;
  deaths: number | null;
  games: number;
  healing: number | null;
  heroDamage: number | null;
  heroes: SeriesHeroGames[];
  kda: number | null;
  kills: number | null;
  observersPlaced: number | null;
  parsedGames: number;
  /** `null`: an unlinked player. */
  player: GamePlayerRef | null;
  sentriesPlaced: number | null;
  stunSeconds: number | null;
  teamId: string | null;
  towerDamage: number | null;
  wins: number;
}

export interface PublicSeries {
  coverage: SeriesCoverage;
  games: SeriesGame[];
  players: SeriesPlayer[];
  series: SeriesInfo;
  teams: SeriesTeam[];
  tournament: GameTournamentRef | null;
}

/** The endpoint path of a series (relative to the API base URL). */
export function publicSeriesApiPath(matchId: string) {
  return `/public/matches/${encodeURIComponent(matchId)}/analytics`;
}

/** One public series. A series that is missing or not public rejects with an `ApiRequestError` of status 404. */
export async function getPublicSeries(matchId: string, signal?: AbortSignal): Promise<PublicSeries> {
  return mapPublicSeries(await getPagedApi<unknown>(publicSeriesApiPath(matchId), { signal }));
}

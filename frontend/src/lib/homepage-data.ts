import { getPublicTournamentMetrics } from "@/lib/analytics-data";
import { sortTournamentsForLanding } from "@/lib/homepage-featured";
import { averageGameSeconds } from "@/lib/homepage-preview";
import { getPublicStatsTab, type HeroStatsRow, type TeamStatsRow } from "@/lib/public-stats-data";
import { DEFAULT_STATS_STATE, MAX_STATS_PAGE_SIZE, defaultStatsView } from "@/lib/public-stats-url-state";
import { getPublicTournaments } from "@/lib/tournament-data";
import type { Tournament } from "@/lib/types";

export interface PublicHomepageData {
  /** Public tournament games: the scope of /stats, else the sum over the tournament analytics. */
  analyzedMatchesCount: number | null;
  averageDurationSeconds: number | null;
  /** The tournaments of the "Latest tournaments" row: live, open, upcoming, then the latest finished. */
  featuredTournaments: Tournament[];
  /** Every hero played in public tournament games, most played first, as /stats sorts them. */
  heroesByGames: HeroStatsRow[];
  publicTournamentCount: number;
  /** The teams with the most wins (ties: name), as /stats sorts them. */
  topTeams: TeamStatsRow[];
}

// The 100 tournaments the public analytics endpoint returns at most.
const TOURNAMENT_METRICS_LIMIT = 100;
const FEATURED_TOURNAMENT_COUNT = 3;
// The portraits of the wall behind the headline and of the mosaic, from one request: the largest page the stats
// endpoint returns, which holds every hero of the game.
const HERO_COUNT = MAX_STATS_PAGE_SIZE;
// The logos of the closing banner.
const TOP_TEAM_COUNT = 12;

async function heroesOfSeason() {
  const result = await getPublicStatsTab({
    ...DEFAULT_STATS_STATE,
    direction: "desc",
    size: HERO_COUNT,
    sort: "games",
    tab: "heroes"
  });

  return result.tab === "heroes" ? { games: result.scope.games, heroes: result.items } : null;
}

async function topTeamsOfSeason() {
  const result = await getPublicStatsTab({
    ...DEFAULT_STATS_STATE,
    direction: "desc",
    size: TOP_TEAM_COUNT,
    sort: "wins",
    tab: "teams",
    view: defaultStatsView("teams")
  });

  return result.tab === "teams" ? result.items : [];
}

export async function getPublicHomepageData(): Promise<PublicHomepageData> {
  const [tournaments, tournamentMetrics, heroResult, topTeams] = await Promise.all([
    getPublicTournaments().catch(() => []),
    getPublicTournamentMetrics({ limit: TOURNAMENT_METRICS_LIMIT }).catch(() => []),
    heroesOfSeason().catch(() => null),
    topTeamsOfSeason().catch(() => [])
  ]);

  const gamesInScope = heroResult?.games ?? null;
  const tournamentGames =
    tournamentMetrics.length > 0
      ? tournamentMetrics.reduce((total, tournament) => total + tournament.gamesPlayed, 0)
      : null;

  return {
    analyzedMatchesCount: gamesInScope ?? tournamentGames,
    averageDurationSeconds: averageGameSeconds(tournamentMetrics),
    featuredTournaments: sortTournamentsForLanding(tournaments).slice(0, FEATURED_TOURNAMENT_COUNT),
    heroesByGames: heroResult?.heroes ?? [],
    publicTournamentCount: tournaments.length,
    topTeams
  };
}

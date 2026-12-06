import { getPublicTournamentMetrics } from "@/lib/analytics-data";
import { averageGameSeconds } from "@/lib/homepage-preview";
import { getPublicStatsTab, type HeroStatsRow, type TeamStatsRow } from "@/lib/public-stats-data";
import { DEFAULT_STATS_STATE, defaultStatsView } from "@/lib/public-stats-url-state";
import { getPublicTournaments } from "@/lib/tournament-data";
import type { Tournament } from "@/lib/types";

export interface PublicHomepageData {
  activeOrPublishedCount: number;
  /** Public tournament games: the scope of /stats, else the sum over the tournament analytics. */
  analyzedMatchesCount: number | null;
  averageDurationSeconds: number | null;
  featuredTournaments: Tournament[];
  hasAnalyticsData: boolean;
  publicTournamentCount: number;
  registrationOpenCount: number;
  /** The most played hero over all public tournament games, as /stats sorts it. */
  topHeroPreview: HeroStatsRow | null;
  /** The team with the most wins (ties: name), as /stats sorts it. */
  topTeamPreview: TeamStatsRow | null;
  upcomingTournaments: Tournament[];
}

function timestamp(value: string | null | undefined) {
  if (!value) {
    return Number.POSITIVE_INFINITY;
  }

  const parsed = Date.parse(value);
  return Number.isFinite(parsed) ? parsed : Number.POSITIVE_INFINITY;
}

function isRegistrationOpen(tournament: Tournament, now: number) {
  if (tournament.status === "registration") {
    return true;
  }

  const opensAt = tournament.registrationOpensAt ? Date.parse(tournament.registrationOpensAt) : null;
  const closesAt = tournament.registrationClosesAt ? Date.parse(tournament.registrationClosesAt) : null;

  if (opensAt === null && closesAt === null) {
    return false;
  }

  const opens = opensAt === null || opensAt <= now;
  const closes = closesAt === null || closesAt >= now;

  return opens && closes;
}

function statusPriority(status: Tournament["status"]) {
  switch (status) {
    case "live":
      return 0;
    case "registration":
      return 1;
    case "published":
      return 2;
    case "finished":
      return 3;
    default:
      return 4;
  }
}

function sortTournamentsForLanding(tournaments: Tournament[]) {
  return [...tournaments].sort((left, right) => {
    const priorityDiff = statusPriority(left.status) - statusPriority(right.status);

    if (priorityDiff !== 0) {
      return priorityDiff;
    }

    const startDiff = timestamp(left.startsAt) - timestamp(right.startsAt);

    if (Number.isFinite(startDiff) && startDiff !== 0) {
      return startDiff;
    }

    return `${left.title}-${left.id}`.localeCompare(`${right.title}-${right.id}`);
  });
}

// The 100 tournaments the public analytics endpoint returns at most.
const TOURNAMENT_METRICS_LIMIT = 100;

async function topHeroOfSeason() {
  const result = await getPublicStatsTab({ ...DEFAULT_STATS_STATE, direction: "desc", size: 1, sort: "games", tab: "heroes" });

  return result.tab === "heroes" ? { games: result.scope.games, hero: result.items[0] ?? null } : null;
}

async function topTeamOfSeason() {
  const result = await getPublicStatsTab({
    ...DEFAULT_STATS_STATE,
    direction: "desc",
    size: 1,
    sort: "wins",
    tab: "teams",
    view: defaultStatsView("teams")
  });

  return result.tab === "teams" ? (result.items[0] ?? null) : null;
}

export async function getPublicHomepageData(): Promise<PublicHomepageData> {
  const [tournaments, tournamentMetrics, heroResult, topTeam] = await Promise.all([
    getPublicTournaments().catch(() => []),
    getPublicTournamentMetrics({ limit: TOURNAMENT_METRICS_LIMIT }).catch(() => []),
    topHeroOfSeason().catch(() => null),
    topTeamOfSeason().catch(() => null)
  ]);

  const sortedTournaments = sortTournamentsForLanding(tournaments);
  const referenceTime = Date.now();
  const activeOrPublishedCount = tournaments.filter((tournament) =>
    ["registration", "published", "live"].includes(tournament.status)
  ).length;
  const registrationOpenCount = tournaments.filter((tournament) => isRegistrationOpen(tournament, referenceTime)).length;
  const gamesInScope = heroResult?.games ?? null;
  const tournamentGames =
    tournamentMetrics.length > 0
      ? tournamentMetrics.reduce((total, tournament) => total + tournament.gamesPlayed, 0)
      : null;
  const topHeroPreview = heroResult?.hero ?? null;

  return {
    activeOrPublishedCount,
    analyzedMatchesCount: gamesInScope ?? tournamentGames,
    averageDurationSeconds: averageGameSeconds(tournamentMetrics),
    featuredTournaments: sortedTournaments.slice(0, 6),
    hasAnalyticsData: topHeroPreview !== null || topTeam !== null || tournamentMetrics.length > 0,
    publicTournamentCount: tournaments.length,
    registrationOpenCount,
    topHeroPreview,
    topTeamPreview: topTeam,
    upcomingTournaments: sortedTournaments
      .filter((tournament) => tournament.status !== "finished" && tournament.status !== "archived")
      .slice(0, 4)
  };
}

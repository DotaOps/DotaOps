import type { HeroStatsRow, TeamStatsRow } from "@/lib/public-stats-data";

import { heroPagePath, teamPagePath } from "./public-stats-paths.ts";
import { formatStatsDuration, formatStatsValue } from "./public-stats-table.ts";

/**
 * The home page's analytics preview: the season's most played hero, the team with the most wins and the average game
 * length, with the same numbers and formats as /stats (docs/reference/public-analytics-api.md). Pure, so it is unit-tested
 * directly; the page only lays the cards out.
 */

export interface HomePreviewStat {
  label: string;
  value: string;
}

export type HomePreviewMedia =
  | { imageUrl: string | null; kind: "hero"; name: string | null }
  | { kind: "team"; logoUrl: string | null; name: string | null }
  | { kind: "duration" };

export interface HomePreviewCard {
  /** The hero or team page, or the stats tables; `null` when there is nothing to open. */
  href: string | null;
  key: "duration" | "hero" | "team";
  label: string;
  media: HomePreviewMedia;
  /** Shown instead of the stats when the value is missing. */
  note: string | null;
  stats: HomePreviewStat[];
  title: string;
}

/** A tournament's game count and average game length, as the public tournament analytics give them. */
export interface TournamentDurationSample {
  avgDurationSeconds: number | null;
  gamesPlayed: number;
}

/**
 * The average game length over every game of the tournaments: each tournament's average weighted by its games, so a
 * large event counts more than a small one. `null` when no tournament has a length.
 */
export function averageGameSeconds(tournaments: readonly TournamentDurationSample[]) {
  let seconds = 0;
  let games = 0;

  for (const tournament of tournaments) {
    const average = tournament.avgDurationSeconds;

    if (typeof average === "number" && Number.isFinite(average) && tournament.gamesPlayed > 0) {
      seconds += average * tournament.gamesPlayed;
      games += tournament.gamesPlayed;
    }
  }

  return games > 0 ? Math.round(seconds / games) : null;
}

function rate(value: number | null) {
  return formatStatsValue(value, "rate");
}

function count(value: number | null) {
  return formatStatsValue(value, "count");
}

function heroCard(hero: HeroStatsRow | null): HomePreviewCard {
  if (!hero) {
    return {
      href: null,
      key: "hero",
      label: "Most played hero",
      media: { imageUrl: null, kind: "hero", name: null },
      note: "Hero stats appear once public tournament games are imported.",
      stats: [],
      title: "No data"
    };
  }

  return {
    href: heroPagePath(hero.slug),
    key: "hero",
    label: "Most played hero",
    // The 16:9 portrait, as on the hero page; the small icon only when there is no portrait.
    media: { imageUrl: hero.imageUrl ?? hero.iconUrl, kind: "hero", name: hero.name },
    note: null,
    stats: [
      { label: "Games", value: count(hero.games) },
      { label: "Win rate", value: rate(hero.winRate) },
      { label: "Pick rate", value: rate(hero.pickRate) }
    ],
    title: hero.name ?? "Unknown hero"
  };
}

function teamCard(team: TeamStatsRow | null): HomePreviewCard {
  if (!team) {
    return {
      href: null,
      key: "team",
      label: "Most wins",
      media: { kind: "team", logoUrl: null, name: null },
      note: "Team stats appear once public tournament games are imported.",
      stats: [],
      title: "No data"
    };
  }

  const series =
    team.seriesWins === null || team.seriesLosses === null ? count(null) : `${team.seriesWins}–${team.seriesLosses}`;

  return {
    href: teamPagePath(team.slug),
    key: "team",
    label: "Most wins",
    media: { kind: "team", logoUrl: team.logoUrl, name: team.name },
    note: null,
    stats: [
      { label: "Games", value: count(team.games) },
      { label: "Win rate", value: rate(team.winRate) },
      { label: "Series", value: series }
    ],
    title: team.name ?? "Unknown team"
  };
}

function durationCard(averageSeconds: number | null, games: number | null): HomePreviewCard {
  if (averageSeconds === null) {
    return {
      href: null,
      key: "duration",
      label: "Average game",
      media: { kind: "duration" },
      note: "Game lengths appear once public tournament games are imported.",
      stats: [],
      title: "No data"
    };
  }

  return {
    href: "/stats?tab=matches",
    key: "duration",
    label: "Average game",
    media: { kind: "duration" },
    note: null,
    stats: [{ label: "Games", value: count(games) }],
    title: formatStatsDuration(averageSeconds)
  };
}

export function homepagePreviewCards({
  analyzedGames,
  averageGameSeconds: averageSeconds,
  topHero,
  topTeam
}: Readonly<{
  analyzedGames: number | null;
  averageGameSeconds: number | null;
  topHero: HeroStatsRow | null;
  topTeam: TeamStatsRow | null;
}>): HomePreviewCard[] {
  return [heroCard(topHero), teamCard(topTeam), durationCard(averageSeconds, analyzedGames)];
}

import type { GameTeamRef } from "./public-game-data";
import { humanize } from "./public-game-format.ts";
import type { PublicSeries, SeriesGame, SeriesInfo } from "./public-series-data";

/** Text of the series panel. Pure, so it is unit-tested directly. */

/** The series page: `/stats/series/[matchId]`. */
export function publicSeriesPath(matchId: string) {
  return `/stats/series/${encodeURIComponent(matchId)}`;
}

export function seriesTeamLabel(team: GameTeamRef | null, fallback: "Team A" | "Team B") {
  return team?.name ?? fallback;
}

/** "Team A vs Team B". */
export function seriesMatchup(series: SeriesInfo) {
  return `${seriesTeamLabel(series.teamA, "Team A")} vs ${seriesTeamLabel(series.teamB, "Team B")}`;
}

/** "Best of 3", or "Single game" for a best of 1. */
export function bestOfLabel(bestOf: number) {
  return bestOf > 1 ? `Best of ${bestOf}` : "Single game";
}

/** The stage (unless it is the default "main") and the round, for example "Playoffs · Final". */
export function seriesRoundLabel(series: SeriesInfo) {
  const stage = series.stageName && series.stageName.toLowerCase() !== "main" ? humanize(series.stageName) : null;
  const round = series.roundName ?? (series.roundNumber !== null ? `Round ${series.roundNumber}` : null);
  // "Playoffs, day 4" already names its stage.
  const repeated = stage !== null && round?.toLowerCase().includes(stage.toLowerCase()) === true;
  return [repeated ? null : stage, round].filter(Boolean).join(" · ") || null;
}

export function seriesStatusLabel(status: string | null) {
  switch (status) {
    case "scheduled":
      return "Scheduled";
    case "ready":
      return "Ready";
    case "live":
      return "Live";
    case "finished":
      return "Finished";
    case "cancelled":
      return "Cancelled";
    default:
      return status ? humanize(status) : null;
  }
}

export function gameStateLabel(game: Pick<SeriesGame, "state" | "parsed" | "complete">) {
  if (game.state === "PENDING") {
    return "Pending";
  }
  if (game.state !== "IMPORTED") {
    return "Unavailable";
  }
  if (!game.complete) {
    return "Partial";
  }
  return game.parsed ? "Full stats" : "Basic stats";
}

/** "3–1"; the series score as the tournament records it. */
export function seriesScore(series: SeriesInfo) {
  return `${series.scoreA}–${series.scoreB}`;
}

/** A game's kill score as "28–31"; a missing side is a dash. */
export function killScore(radiant: number | null, dire: number | null) {
  return radiant === null && dire === null ? "—" : `${radiant ?? "—"}–${dire ?? "—"}`;
}

/** Wins and games as "2–1" (losses are the games not won). */
export function winLossLabel(wins: number, games: number) {
  return `${wins}–${Math.max(games - wins, 0)}`;
}

/** The page title: "Team A vs Team B · Final · DotaOps". */
export function seriesPageTitle(data: Pick<PublicSeries, "series">) {
  return [seriesMatchup(data.series), seriesRoundLabel(data.series), "DotaOps"].filter(Boolean).join(" · ");
}

/** The page description for link previews: tournament, best-of and score. */
export function seriesPageDescription(data: PublicSeries) {
  const parts = [
    data.tournament?.title ?? null,
    bestOfLabel(data.series.bestOf),
    data.series.scoreA + data.series.scoreB > 0 ? `Series ${seriesScore(data.series)}` : null
  ].filter((part): part is string => Boolean(part));

  return `${parts.join(" · ")}.`;
}

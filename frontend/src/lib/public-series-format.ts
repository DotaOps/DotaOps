import type { GameTeamRef } from "./public-game-data";
import { humanize } from "./public-game-format.ts";
import type { PublicSeries, SeriesCoverage, SeriesGameState, SeriesInfo } from "./public-series-data";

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

/**
 * How much of the series the numbers cover: "All 3 games imported", "2 of 3 games imported", "No games imported
 * yet" or, before any game is played, "No games played yet".
 */
export function coverageLabel(coverage: SeriesCoverage) {
  const { gamesImported, gamesPlayed } = coverage;

  if (gamesPlayed === 0 && gamesImported === 0) {
    return "No games played yet";
  }

  if (gamesImported === 0) {
    return "No games imported yet";
  }

  const played = Math.max(gamesPlayed, gamesImported);
  const noun = played === 1 ? "game" : "games";

  return gamesImported >= played ? `All ${played} ${noun} imported` : `${gamesImported} of ${played} ${noun} imported`;
}

/** "1 import pending", "2 imports failed", or `null` for none. */
function importCount(count: number, state: string) {
  if (count <= 0) {
    return null;
  }
  return `${count} ${count === 1 ? "import" : "imports"} ${state}`;
}

/** The games that are not in the numbers yet, for example "1 import pending · 1 import failed". */
export function coverageGaps(coverage: SeriesCoverage) {
  const parts = [
    importCount(coverage.gamesPending, "pending"),
    importCount(coverage.gamesFailed, "failed"),
    coverage.gamesNotImported > 0 ? `${coverage.gamesNotImported} not imported` : null
  ].filter((part): part is string => part !== null);

  return parts.length > 0 ? parts.join(" · ") : null;
}

/** Where the advanced values come from, or `null` when every imported game is parsed. */
export function parsedNote(coverage: SeriesCoverage) {
  if (coverage.gamesImported === 0 || coverage.gamesParsed >= coverage.gamesImported) {
    return null;
  }

  if (coverage.gamesParsed === 0) {
    return "No replay of this series was parsed, so wards, stuns, towers and Roshan are unavailable.";
  }

  return `Wards, stuns, towers and Roshan come from ${coverage.gamesParsed} of ${coverage.gamesImported} imported games (the parsed replays).`;
}

export function gameStateLabel(state: SeriesGameState) {
  switch (state) {
    case "IMPORTED":
      return "Imported";
    case "PENDING":
      return "Import pending";
    case "FAILED":
      return "Import failed";
    case "NOT_IMPORTED":
      return "Not imported";
  }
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

/** The page description for link previews: tournament, best-of, score and coverage. */
export function seriesPageDescription(data: PublicSeries) {
  const parts = [
    data.tournament?.title ?? null,
    bestOfLabel(data.series.bestOf),
    data.series.scoreA + data.series.scoreB > 0 ? `Series ${seriesScore(data.series)}` : null,
    coverageLabel(data.coverage)
  ].filter((part): part is string => Boolean(part));

  return `${parts.join(" · ")}.`;
}

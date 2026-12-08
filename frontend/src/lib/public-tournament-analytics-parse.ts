import {
  parseHeroRef as hero,
  parseIsRecord as isRecord,
  parseNum as num,
  parseRecords as records,
  parseTeamRef as team,
  parseText as text
} from "./public-game-parse.ts";
import type { GameHeroRef, GameSide, GameTeamRef } from "./public-game-data";
import type {
  TournamentAnalytics,
  TournamentAnalyticsGroup,
  TournamentGameRef,
  TournamentHeroMeta,
  TournamentStageSplit,
  TournamentTeamRecord
} from "./public-tournament-analytics-data";

/**
 * Turns the tournament analytics endpoint's `data` into `TournamentAnalytics`. Pure, so it is unit-tested directly. A
 * value of the wrong type becomes `null` (never 0); counts default to 0 only where the contract always sends them.
 * Throws when the answer is not tournament analytics at all.
 */

type Json = Record<string, unknown>;

function count(value: unknown) {
  const parsed = num(value);
  return parsed !== null && parsed >= 0 ? Math.round(parsed) : 0;
}

function obj(value: unknown): Json {
  return isRecord(value) ? value : {};
}

function side(value: unknown): GameSide | null {
  return value === "RADIANT" || value === "DIRE" ? value : null;
}

function idText(value: unknown) {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0 ? String(value) : text(value);
}

function teams(value: unknown): GameTeamRef[] {
  return records(value).flatMap((entry) => {
    const mapped = team(entry);
    return mapped ? [mapped] : [];
  });
}

function heroes(value: unknown): GameHeroRef[] {
  return records(value).flatMap((entry) => {
    const mapped = hero(entry);
    return mapped ? [mapped] : [];
  });
}

function groups(value: unknown): TournamentAnalyticsGroup[] {
  return records(value).flatMap((entry) => {
    const id = text(entry.id);
    return id ? [{ id, name: text(entry.name), stage: text(entry.stage) }] : [];
  });
}

function gameRef(value: unknown): TournamentGameRef | null {
  if (!isRecord(value)) {
    return null;
  }
  const duration = num(value.durationSeconds);
  if (duration === null) {
    return null;
  }
  return {
    direTeam: team(value.direTeam),
    dotaMatchId: idText(value.dotaMatchId),
    durationSeconds: duration,
    matchId: text(value.matchId),
    radiantTeam: team(value.radiantTeam),
    winnerSide: side(value.winnerSide)
  };
}

function teamRecord(entry: Json): TournamentTeamRecord {
  return {
    avgDurationSeconds: num(entry.avgDurationSeconds),
    games: count(entry.games),
    importedGames: count(entry.importedGames),
    losses: count(entry.losses),
    series: count(entry.series),
    seriesLosses: count(entry.seriesLosses),
    seriesWins: count(entry.seriesWins),
    team: team(entry.team),
    winRate: num(entry.winRate),
    wins: count(entry.wins)
  };
}

function heroMeta(entry: Json): TournamentHeroMeta {
  return {
    banRate: num(entry.banRate),
    bans: count(entry.bans),
    contestRate: num(entry.contestRate),
    hero: hero(entry.hero),
    losses: count(entry.losses),
    pickRate: num(entry.pickRate),
    picks: count(entry.picks),
    winRate: num(entry.winRate),
    wins: count(entry.wins)
  };
}

function stage(entry: Json): TournamentStageSplit {
  return {
    avgDurationSeconds: num(entry.avgDurationSeconds),
    direWins: count(entry.direWins),
    gamesImported: count(entry.gamesImported),
    gamesPlayed: count(entry.gamesPlayed),
    groupId: text(entry.groupId),
    groupName: text(entry.groupName),
    radiantWins: count(entry.radiantWins),
    series: count(entry.series),
    seriesFinished: count(entry.seriesFinished),
    stage: text(entry.stage)
  };
}

export function mapTournamentAnalytics(value: unknown): TournamentAnalytics {
  if (!isRecord(value) || !isRecord(value.coverage) || !isRecord(value.series)) {
    throw new Error("The tournament analytics response was not in the expected format.");
  }

  const options = obj(value.options);
  const series = value.series;
  const coverage = value.coverage;
  const overview = obj(value.overview);
  const sides = obj(value.sides);

  return {
    coverage: {
      gamesFailed: count(coverage.gamesFailed),
      gamesImported: count(coverage.gamesImported),
      gamesNotImported: count(coverage.gamesNotImported),
      gamesParsed: count(coverage.gamesParsed),
      gamesPending: count(coverage.gamesPending),
      gamesPlayed: count(coverage.gamesPlayed),
      gamesWithDraft: count(coverage.gamesWithDraft),
      importedPercent: num(coverage.importedPercent),
      partial: coverage.partial === true
    },
    heroes: records(value.heroes).map(heroMeta),
    options: {
      groups: groups(options.groups),
      heroes: heroes(options.heroes),
      stages: Array.isArray(options.stages)
        ? options.stages.flatMap((entry) => (typeof entry === "string" && entry.trim() ? [entry] : []))
        : [],
      teams: teams(options.teams)
    },
    overview: {
      avgDurationSeconds: num(overview.avgDurationSeconds),
      avgKillsPerGame: num(overview.avgKillsPerGame),
      games: count(overview.games),
      longest: gameRef(overview.longest),
      shortest: gameRef(overview.shortest),
      totalKills: num(overview.totalKills)
    },
    series: {
      cancelled: count(series.cancelled),
      finished: count(series.finished),
      live: count(series.live),
      scheduled: count(series.scheduled),
      total: count(series.total)
    },
    sides: {
      direWins: count(sides.direWins),
      games: count(sides.games),
      radiantWinRate: num(sides.radiantWinRate),
      radiantWins: count(sides.radiantWins)
    },
    stages: records(value.stages).map(stage),
    teams: records(value.teams).map(teamRecord)
  };
}

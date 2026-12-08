import {
  parseBool as bool,
  parseHeroRef as hero,
  parseIsRecord as isRecord,
  parseNum as num,
  parsePlayerRef as playerRef,
  parseRecords as records,
  parseTeamRef as team,
  parseText as text
} from "./public-game-parse.ts";
import type { GameHeroRef, GameSide } from "./public-game-data";
import type {
  PublicSeries,
  SeriesCoverage,
  SeriesGame,
  SeriesGameState,
  SeriesHeroGames,
  SeriesInfo,
  SeriesPlayer,
  SeriesTeam
} from "./public-series-data";

/**
 * Turns the series endpoint's `data` into a `PublicSeries`. Pure, so it is unit-tested directly. A value of the wrong
 * type becomes `null` (never 0); counts default to 0 only where the contract says they are always present.
 */

type Json = Record<string, unknown>;

const STATES: SeriesGameState[] = ["IMPORTED", "PENDING", "FAILED", "NOT_IMPORTED"];

/** A UUID-like series id: the page answers 404 for anything else without asking the API. */
export function isValidSeriesId(value: string) {
  return /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(value);
}

function count(value: unknown) {
  const parsed = num(value);
  return parsed !== null && parsed >= 0 ? Math.round(parsed) : 0;
}

/** A Dota match id, which may come as a number. */
function idText(value: unknown) {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0 ? String(value) : text(value);
}

function side(value: unknown): GameSide | null {
  return value === "RADIANT" || value === "DIRE" ? value : null;
}

function heroes(value: unknown): GameHeroRef[] {
  return records(value).flatMap((entry) => {
    const mapped = hero(entry);
    return mapped ? [mapped] : [];
  });
}

function heroGames(value: unknown): SeriesHeroGames[] {
  return records(value).map((entry) => ({ games: count(entry.games), hero: hero(entry.hero), wins: count(entry.wins) }));
}

function invalidResponse(): never {
  throw new Error("The series response was not in the expected format.");
}

function seriesInfo(value: Json): SeriesInfo {
  const id = text(value.id);

  if (!id) {
    invalidResponse();
  }

  return {
    bestOf: count(value.bestOf) || 1,
    finishedAt: text(value.finishedAt),
    id,
    roundName: text(value.roundName),
    roundNumber: num(value.roundNumber),
    scheduledAt: text(value.scheduledAt),
    scoreA: count(value.scoreA),
    scoreB: count(value.scoreB),
    seriesNumber: num(value.seriesNumber),
    stageName: text(value.stageName),
    startedAt: text(value.startedAt),
    status: text(value.status),
    teamA: team(value.teamA),
    teamB: team(value.teamB),
    winnerTeamId: text(value.winnerTeamId)
  };
}

function coverage(value: unknown, bestOf: number): SeriesCoverage {
  const source = isRecord(value) ? value : {};

  return {
    bestOf: count(source.bestOf) || bestOf,
    gamesFailed: count(source.gamesFailed),
    gamesImported: count(source.gamesImported),
    gamesNotImported: count(source.gamesNotImported),
    gamesParsed: count(source.gamesParsed),
    gamesPending: count(source.gamesPending),
    gamesPlayed: count(source.gamesPlayed)
  };
}

function game(value: Json): SeriesGame {
  const state = STATES.find((candidate) => candidate === value.state) ?? "NOT_IMPORTED";

  return {
    complete: bool(value.complete) ?? false,
    direHeroes: heroes(value.direHeroes),
    direScore: num(value.direScore),
    direTeam: team(value.direTeam),
    dotaMatchId: state === "IMPORTED" ? idText(value.dotaMatchId) : null,
    durationSeconds: num(value.durationSeconds),
    gameNumber: num(value.gameNumber),
    parsed: bool(value.parsed) ?? false,
    radiantHeroes: heroes(value.radiantHeroes),
    radiantScore: num(value.radiantScore),
    radiantTeam: team(value.radiantTeam),
    startedAt: text(value.startedAt),
    state,
    winnerSide: side(value.winnerSide),
    winnerTeamId: text(value.winnerTeamId)
  };
}

function seriesTeam(value: Json): SeriesTeam {
  return {
    assists: num(value.assists),
    avgGpm: num(value.avgGpm),
    avgXpm: num(value.avgXpm),
    deaths: num(value.deaths),
    denies: num(value.denies),
    games: count(value.games),
    healing: num(value.healing),
    heroDamage: num(value.heroDamage),
    heroes: heroGames(value.heroes),
    kills: num(value.kills),
    lastHits: num(value.lastHits),
    observersPlaced: num(value.observersPlaced),
    parsedGames: count(value.parsedGames),
    roshanKills: num(value.roshanKills),
    sentriesPlaced: num(value.sentriesPlaced),
    stunSeconds: num(value.stunSeconds),
    team: team(value.team),
    towerDamage: num(value.towerDamage),
    towerKills: num(value.towerKills),
    wins: count(value.wins)
  };
}

function seriesPlayer(value: Json): SeriesPlayer {
  return {
    assists: num(value.assists),
    avgGpm: num(value.avgGpm),
    avgLastHits: num(value.avgLastHits),
    avgNetWorth: num(value.avgNetWorth),
    avgTeamfightParticipation: num(value.avgTeamfightParticipation),
    avgXpm: num(value.avgXpm),
    deaths: num(value.deaths),
    games: count(value.games),
    healing: num(value.healing),
    heroDamage: num(value.heroDamage),
    heroes: heroGames(value.heroes),
    kda: num(value.kda),
    kills: num(value.kills),
    observersPlaced: num(value.observersPlaced),
    parsedGames: count(value.parsedGames),
    player: playerRef(value.player),
    sentriesPlaced: num(value.sentriesPlaced),
    stunSeconds: num(value.stunSeconds),
    teamId: text(value.teamId),
    towerDamage: num(value.towerDamage),
    wins: count(value.wins)
  };
}

/** The `data` of a series response. Throws when it has no series. */
export function mapPublicSeries(value: unknown): PublicSeries {
  if (!isRecord(value) || !isRecord(value.series)) {
    invalidResponse();
  }

  const series = seriesInfo(value.series);
  const tournament = isRecord(value.tournament)
    ? { id: text(value.tournament.id), slug: text(value.tournament.slug), title: text(value.tournament.title) }
    : null;

  return {
    coverage: coverage(value.coverage, series.bestOf),
    games: records(value.games).map(game),
    players: records(value.players).map(seriesPlayer),
    series,
    teams: records(value.teams).map(seriesTeam),
    tournament
  };
}

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { SeriesCoverage } from "./public-series-data";
import {
  coverageGaps,
  coverageLabel,
  killScore,
  parsedNote,
  seriesPageTitle,
  seriesRoundLabel,
  winLossLabel
} from "./public-series-format.ts";
import { isValidSeriesId, mapPublicSeries } from "./public-series-parse.ts";

const SERIES_ID = "11111111-2222-4333-8444-555555555555";

function seriesJson(overrides: Record<string, unknown> = {}) {
  return {
    coverage: {
      bestOf: 5, gamesFailed: 1, gamesImported: 2, gamesNotImported: 0, gamesParsed: 1, gamesPending: 1, gamesPlayed: 4
    },
    games: [
      {
        complete: true, direHeroes: [{ id: "h-6", name: "Lion" }], direScore: 10, direTeam: { id: "t-b", name: "Beta" },
        dotaMatchId: 8412345678, durationSeconds: 2000, gameNumber: 1, parsed: true,
        radiantHeroes: [{ id: "h-1", name: "Axe" }, "not a hero"], radiantScore: 20,
        radiantTeam: { id: "t-a", name: "Alpha" }, startedAt: "2026-12-01T18:00:00Z", state: "IMPORTED",
        winnerSide: "RADIANT", winnerTeamId: "t-a"
      },
      { dotaMatchId: "999", gameNumber: 3, state: "PENDING", winnerSide: "LEFT" },
      { gameNumber: 4, state: "SOMETHING_NEW" }
    ],
    players: [
      {
        games: 2, heroes: [{ games: 2, hero: { id: "h-1", name: "Axe" }, wins: 1 }], kda: "4.5", kills: 10,
        observersPlaced: null, player: null, teamId: "t-a", wins: 1
      }
    ],
    series: {
      bestOf: 5, id: SERIES_ID, roundName: "Final", scoreA: 3, scoreB: 1, stageName: "playoffs", status: "finished",
      teamA: { id: "t-a", name: "Alpha" }, teamB: {}, winnerTeamId: "t-a"
    },
    teams: [{ games: 2, kills: "oops", team: { id: "t-a", name: "Alpha" }, wins: 1 }],
    tournament: { id: "t-1", slug: "cup", title: "Cup" },
    ...overrides
  };
}

function coverage(overrides: Partial<SeriesCoverage>): SeriesCoverage {
  return {
    bestOf: 3, gamesFailed: 0, gamesImported: 0, gamesNotImported: 0, gamesParsed: 0, gamesPending: 0, gamesPlayed: 0,
    ...overrides
  };
}

describe("isValidSeriesId", () => {
  it("accepts a UUID only", () => {
    assert.equal(isValidSeriesId(SERIES_ID), true);
    assert.equal(isValidSeriesId("8412345678"), false);
    assert.equal(isValidSeriesId(`${SERIES_ID}x`), false);
  });
});

describe("mapPublicSeries", () => {
  it("maps the series, keeping missing values as null", () => {
    const series = mapPublicSeries(seriesJson());

    assert.equal(series.series.id, SERIES_ID);
    assert.equal(series.series.scoreA, 3);
    assert.equal(series.series.teamB, null);
    assert.equal(series.coverage.gamesPlayed, 4);
    assert.equal(series.games.length, 3);
    assert.equal(series.games[0].dotaMatchId, "8412345678");
    assert.deepEqual(series.games[0].radiantHeroes.map((hero) => hero.name), ["Axe"]);
    // Only an imported game has a page.
    assert.equal(series.games[1].dotaMatchId, null);
    assert.equal(series.games[1].winnerSide, null);
    assert.equal(series.games[2].state, "NOT_IMPORTED");
    assert.equal(series.teams[0].kills, null);
    assert.equal(series.teams[0].towerKills, null);
    assert.equal(series.players[0].player, null);
    assert.equal(series.players[0].kda, 4.5);
    assert.equal(series.players[0].observersPlaced, null);
    assert.equal(series.tournament?.title, "Cup");
  });

  it("rejects a response without a series", () => {
    assert.throws(() => mapPublicSeries({ games: [] }), /expected format/);
    assert.throws(() => mapPublicSeries(seriesJson({ series: { bestOf: 3 } })), /expected format/);
  });

  it("reads lists of the wrong type as empty", () => {
    const series = mapPublicSeries(seriesJson({ games: null, players: "x", teams: {} }));
    assert.deepEqual([series.games, series.players, series.teams], [[], [], []]);
  });
});

describe("coverage text", () => {
  it("says how many games are imported", () => {
    assert.equal(coverageLabel(coverage({})), "No games played yet");
    assert.equal(coverageLabel(coverage({ gamesPlayed: 2 })), "No games imported yet");
    assert.equal(coverageLabel(coverage({ gamesImported: 2, gamesPlayed: 3 })), "2 of 3 games imported");
    assert.equal(coverageLabel(coverage({ gamesImported: 3, gamesPlayed: 3 })), "All 3 games imported");
    assert.equal(coverageLabel(coverage({ gamesImported: 1, gamesPlayed: 1 })), "All 1 game imported");
  });

  it("lists the gaps and where advanced values come from", () => {
    assert.equal(coverageGaps(coverage({})), null);
    assert.equal(coverageGaps(coverage({ gamesFailed: 1, gamesPending: 2 })), "2 imports pending · 1 import failed");
    assert.equal(parsedNote(coverage({ gamesImported: 2, gamesParsed: 2 })), null);
    assert.match(parsedNote(coverage({ gamesImported: 2 })) ?? "", /unavailable/);
    assert.match(parsedNote(coverage({ gamesImported: 3, gamesParsed: 1 })) ?? "", /1 of 3/);
  });

  it("writes the title and win–loss", () => {
    assert.equal(seriesPageTitle(mapPublicSeries(seriesJson())), "Alpha vs Team B · Playoffs · Final · DotaOps");
    assert.equal(winLossLabel(2, 3), "2–1");
    assert.equal(killScore(28, 31), "28–31");
    assert.equal(killScore(null, null), "—");
    const repeated = mapPublicSeries(seriesJson({ series: { ...seriesJson().series, roundName: "Playoffs, day 4" } }));
    assert.equal(seriesRoundLabel(repeated.series), "Playoffs, day 4");
  });
});

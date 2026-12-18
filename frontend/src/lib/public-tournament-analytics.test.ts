import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  EMPTY_TOURNAMENT_ANALYTICS_FILTERS,
  coverageMissing,
  coverageSummary,
  formatDurationClock,
  formatRatePct,
  hasTournamentAnalyticsFilters,
  isBackwardsRange,
  scopeOptions,
  scopeValue,
  stageSplitLabel,
  tournamentAnalyticsApiPath,
  tournamentAnalyticsQuery,
  withScopeValue
} from "./public-tournament-analytics-model.ts";
import { mapTournamentAnalytics } from "./public-tournament-analytics-parse.ts";
import { tournamentHighlights } from "./tournament-insights.ts";

const TOURNAMENT = "4f9e1a41-ff21-4f10-9a78-4de7f7022f99";
const GROUP = "11111111-0000-4000-8000-000000000001";
const TEAM = "22222222-0000-4000-8000-000000000002";
const HERO = "33333333-0000-4000-8000-000000000003";

function analyticsJson(): Record<string, unknown> {
  return {
    coverage: {
      gamesFailed: 0,
      gamesImported: 3,
      gamesNotImported: 1,
      gamesParsed: 1,
      gamesPending: 1,
      gamesPlayed: 5,
      gamesWithDraft: 1,
      importedPercent: 60.0,
      partial: true
    },
    filters: { stage: null },
    heroes: [
      { banRate: null, bans: 0, contestRate: null, hero: { id: HERO, name: "Axe", slug: "axe" }, losses: 1, pickRate: 100, picks: 3, winRate: 66.67, wins: 2 }
    ],
    options: {
      groups: [{ id: GROUP, name: "Group A", stage: "Groups" }, { name: "No id" }],
      heroes: [{ id: HERO, name: "Axe", slug: "axe" }],
      stages: ["Groups", "Playoffs", 7, " "],
      teams: [{ id: TEAM, name: "Alpha", slug: "alpha" }]
    },
    overview: {
      avgDurationSeconds: 2100,
      avgKillsPerGame: 50,
      games: 3,
      longest: { direTeam: null, dotaMatchId: 8123456789, durationSeconds: 2400, matchId: "m", radiantTeam: null, winnerSide: "DIRE" },
      shortest: { durationSeconds: "x" },
      totalKills: 150
    },
    series: { cancelled: 1, finished: 2, live: 1, scheduled: 1, total: 5 },
    sides: { direWins: 1, games: 3, radiantWinRate: 66.67, radiantWins: 2 },
    stages: [
      { avgDurationSeconds: null, direWins: 0, gamesImported: 0, gamesPlayed: 2, groupId: null, groupName: null, radiantWins: 0, series: 2, seriesFinished: 0, stage: "Playoffs" }
    ],
    teams: [
      { avgDurationSeconds: 2100, games: 4, importedGames: 2, losses: 1, series: 2, seriesLosses: 0, seriesWins: 1, team: { id: TEAM, name: "Alpha" }, winRate: 75, wins: 3 }
    ],
    tournament: { id: TOURNAMENT }
  };
}

describe("tournament insights", () => {
  function highlights(values: Record<string, unknown>) {
    return tournamentHighlights(mapTournamentAnalytics({ series: {}, coverage: {}, ...values }));
  }

  it("hides the panel for schedules, unknown teams and matches without counted stats", () => {
    assert.equal(highlights({ series: { scheduled: 10, total: 10 } }), null);
    assert.equal(highlights({ coverage: { gamesPlayed: 4 }, teams: [{ wins: 3 }], heroes: [{}] }), null);
    assert.equal(highlights({ coverage: { gamesImported: 1 }, stages: [{}], teams: [{}] }), null);
  });

  it("keeps all tied game leaders without relying on imports or unfiltered series scores", () => {
    const data = highlights({ coverage: { gamesPlayed: 8 }, teams: [
      { team: { name: "One" }, wins: 3, losses: 1, seriesWins: 0 },
      { team: { name: "Two" }, wins: 2, losses: 0 },
      { team: { name: "Three" }, wins: 1, losses: 5, seriesWins: 5 }
    ] });
    assert.deepEqual(data?.leaders.map((team) => team.name), ["One", "Two"]);
    assert.equal(data?.leaders[0].margin, 2);
    assert.equal(data?.sides, null);
    assert.equal(data?.pace, null);
  });

  it("uses the draft count for bans, omits unknown outcomes and preserves the hero table order", () => {
    const data = mapTournamentAnalytics({
      series: {}, coverage: { gamesImported: 20, gamesWithDraft: 12 },
      heroes: [
        { hero: { name: "Axe" }, picks: 1, wins: 1, losses: 0, bans: 8 },
        { hero: { name: "Chen" }, picks: 12, wins: 0, losses: 0, bans: 4 },
        { hero: { name: "Razor" }, picks: 10, wins: 6, losses: 2, bans: 2 },
        { hero: { name: "Tiny" }, picks: 0, bans: 11 },
        { hero: null, picks: 20, wins: 13, losses: 7 }
      ]
    });
    const draft = tournamentHighlights(data)?.draft;
    assert.equal(draft?.drafts, 12);
    assert.equal(draft?.pool, 3);
    assert.equal(draft?.singlePicks, 1);
    assert.deepEqual(draft?.picks.map((entry) => entry.hero?.name), ["Razor", "Axe"]);
    assert.equal(draft?.bans[0].hero?.name, "Tiny");
    assert.equal(data.heroes[0].hero?.name, "Axe");
    assert.deepEqual(tournamentHighlights(mapTournamentAnalytics(analyticsJson()))?.draft.bans, []);
  });

  it("distinguishes groups in the same stage, excludes undecided games and handles even splits", () => {
    const stage = { stage: "Groups", gamesImported: 6 };
    const data = highlights({
      coverage: { gamesImported: 12 }, sides: { radiantWins: 5, direWins: 5 },
      stages: [
        { ...stage, groupId: "a", groupName: "A", radiantWins: 3, direWins: 2 },
        { ...stage, groupId: "b", groupName: "B", radiantWins: 2, direWins: 3 },
        { stage: "Playoffs", gamesImported: 0 }
      ]
    });
    assert.equal(data?.sides?.margin, 0);
    assert.deepEqual(data?.sides?.stages.map((row) => row.label), ["Groups · A", "Groups · B"]);
    assert.equal(data?.sides?.stages[0].direWins, 2);
  });

  it("compares team averages only with at least five imports each and a positive duration", () => {
    const team = (name: string, importedGames: number, avgDurationSeconds: number | null) =>
      ({ team: { name }, importedGames, avgDurationSeconds });
    const teams = [team("A", 6, 2268), team("B", 5, 3035), team("C", 4, 1200), team("D", 10, null)];
    const pace = highlights({ teams, coverage: { gamesImported: 20 } })?.pace;
    assert.equal(pace?.first.name, "A");
    assert.equal(pace?.last.name, "B");
    assert.equal(pace?.gap, 767);
    assert.equal(highlights({ teams: [teams[1], teams[2]] }), null);
  });
});

describe("tournament analytics filters", () => {
  it("builds the query with days in UTC and leaves out empty values", () => {
    assert.equal(tournamentAnalyticsQuery(EMPTY_TOURNAMENT_ANALYTICS_FILTERS), "");
    assert.equal(
      tournamentAnalyticsQuery({ fromDay: "2026-11-01", groupId: GROUP, heroId: HERO, stage: null, teamId: TEAM, toDay: "2026-11-30" }),
      `?groupId=${GROUP}&teamId=${TEAM}&heroId=${HERO}&from=2026-11-01T00%3A00%3A00Z&to=2026-11-30T23%3A59%3A59Z`
    );
    assert.equal(
      tournamentAnalyticsQuery({ ...EMPTY_TOURNAMENT_ANALYTICS_FILTERS, fromDay: "2026-13-45", stage: "Group stage" }),
      "?stage=Group+stage"
    );
    assert.equal(
      tournamentAnalyticsApiPath(TOURNAMENT, EMPTY_TOURNAMENT_ANALYTICS_FILTERS),
      `/public/tournaments/${TOURNAMENT}/analytics`
    );
  });

  it("knows when filters are set and when the range is backwards", () => {
    assert.equal(hasTournamentAnalyticsFilters(EMPTY_TOURNAMENT_ANALYTICS_FILTERS), false);
    assert.equal(hasTournamentAnalyticsFilters({ ...EMPTY_TOURNAMENT_ANALYTICS_FILTERS, teamId: TEAM }), true);
    assert.equal(isBackwardsRange({ fromDay: "2026-11-30", toDay: "2026-11-01" }), true);
    assert.equal(isBackwardsRange({ fromDay: "2026-11-01", toDay: "2026-11-01" }), false);
    assert.equal(isBackwardsRange({ fromDay: null, toDay: "2026-11-01" }), false);
  });

  it("lists stages with their groups in one select and maps its value back", () => {
    const options = scopeOptions(["Groups", "Playoffs"], [
      { id: GROUP, name: "Group A", stage: "Groups" },
      { id: "g2", name: null, stage: null }
    ]);
    assert.deepEqual(options.map((option) => option.label), ["Groups", "Groups · Group A", "Playoffs", "Group"]);

    const grouped = withScopeValue({ ...EMPTY_TOURNAMENT_ANALYTICS_FILTERS, stage: "Groups" }, `group:${GROUP}`);
    assert.equal(grouped.groupId, GROUP);
    assert.equal(grouped.stage, null);
    assert.equal(scopeValue(grouped), `group:${GROUP}`);

    const staged = withScopeValue(grouped, "stage:Playoffs");
    assert.deepEqual([staged.stage, staged.groupId], ["Playoffs", null]);
    assert.equal(scopeValue(staged), "stage:Playoffs");
    assert.equal(scopeValue(withScopeValue(staged, "")), "");
  });
});

describe("tournament analytics texts", () => {
  it("describes coverage", () => {
    assert.equal(coverageSummary({ gamesImported: 3, gamesPlayed: 5 }), "3 of 5 played games imported");
    assert.equal(coverageSummary({ gamesImported: 1, gamesPlayed: 1 }), "1 of 1 played game imported");
    assert.equal(coverageSummary({ gamesImported: 0, gamesPlayed: 0 }), "No games played in this scope yet.");
    assert.equal(coverageMissing({ gamesFailed: 1, gamesNotImported: 3, gamesPending: 2 }), "2 pending, 1 failed, 3 not imported");
    assert.equal(coverageMissing({ gamesFailed: 0, gamesNotImported: 0, gamesPending: 0 }), null);
  });

  it("formats stages, rates and durations, with a dash for no value", () => {
    assert.equal(stageSplitLabel({ groupName: "Group A", stage: "Groups" }), "Groups · Group A");
    assert.equal(stageSplitLabel({ groupName: null, stage: null }), "Main stage");
    assert.equal(formatRatePct(66.67), "66.7%");
    assert.equal(formatRatePct(0), "0%");
    assert.equal(formatRatePct(null), "—");
    assert.equal(formatDurationClock(2104), "35:04");
    assert.equal(formatDurationClock(null), "—");
  });
});

describe("mapTournamentAnalytics", () => {
  it("maps the whole answer", () => {
    const data = mapTournamentAnalytics(analyticsJson());

    assert.equal(data.series.total, 5);
    assert.equal(data.coverage.partial, true);
    assert.equal(data.coverage.importedPercent, 60);
    assert.deepEqual(data.options.stages, ["Groups", "Playoffs"]);
    assert.equal(data.options.groups.length, 1);
    assert.equal(data.overview.longest?.dotaMatchId, "8123456789");
    assert.equal(data.overview.shortest, null);
    assert.equal(data.sides.radiantWinRate, 66.67);
    assert.equal(data.teams[0]?.team?.name, "Alpha");
    assert.equal(data.teams[0]?.winRate, 75);
    assert.equal(data.heroes[0]?.banRate, null);
    assert.equal(data.stages[0]?.avgDurationSeconds, null);
  });

  it("keeps missing numbers null, never zero", () => {
    const json = analyticsJson();
    json.overview = { games: 0 };
    json.sides = { games: 0, radiantWinRate: "n/a" };

    const data = mapTournamentAnalytics(json);
    assert.equal(data.overview.avgDurationSeconds, null);
    assert.equal(data.overview.totalKills, null);
    assert.equal(data.sides.radiantWinRate, null);
    assert.deepEqual(data.heroes.length, 1);
  });

  it("rejects an answer that is not tournament analytics", () => {
    assert.throws(() => mapTournamentAnalytics(null), /tournament analytics response/);
    assert.throws(() => mapTournamentAnalytics({ coverage: {} }), /tournament analytics response/);
  });
});

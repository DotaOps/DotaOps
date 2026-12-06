import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  DEFAULT_STATS_STATE,
  hasActiveStatsFilters,
  isValidStatsRange,
  parseStatsInstant,
  parseStatsUrl,
  statsApiPath,
  statsDateInputValue,
  statsInstantOfDateInput,
  statsUrlQuery,
  withoutStatsFilters,
  withStatsFilters,
  withStatsPage,
  withStatsPageSize,
  withStatsSort,
  withStatsTab,
  withStatsView,
  type StatsUrlState
} from "./public-stats-url-state.ts";

const TOURNAMENT = "1b4e28ba-2fa1-11d2-883f-0016d3cca427";
const TEAM = "6fa459ea-ee8a-3ca4-894e-db77e160355e";

function parse(query: string) {
  return parseStatsUrl(new URLSearchParams(query));
}

describe("parseStatsUrl", () => {
  it("gives the defaults for an empty URL", () => {
    assert.deepEqual(parse(""), DEFAULT_STATS_STATE);
  });

  it("reads every parameter", () => {
    const state = parse(
      `tab=players&tournamentId=${TOURNAMENT.toUpperCase()}&from=2026-08-13T00:00:00Z&to=2026-08-21T00:00:00Z` +
        `&patchId=60&teamId=${TEAM}&position=2&minGames=5&q=%20Ame%20&sort=avgGpm&direction=asc&page=3&size=100`
    );

    assert.deepEqual(state, {
      direction: "asc",
      from: "2026-08-13T00:00:00Z",
      minGames: 5,
      page: 2,
      patchId: 60,
      position: 2,
      q: "Ame",
      size: 100,
      sort: "avgGpm",
      tab: "players",
      teamId: TEAM,
      to: "2026-08-21T00:00:00Z",
      tournamentId: TOURNAMENT,
      view: "overview"
    });
  });

  it("falls back to defaults for malformed values", () => {
    const state = parse(
      "tab=matches&tournamentId=nope&from=yesterday&to=2026-13-45&patchId=-1&teamId=1&position=6" +
        "&minGames=x&sort=nope&direction=up&page=0&size=500"
    );

    assert.deepEqual(state, DEFAULT_STATS_STATE);
  });

  it("keeps only the sort keys of the tab", () => {
    assert.equal(parse("sort=bans").sort, "bans");
    assert.equal(parse("tab=players&sort=bans").sort, "games");
    assert.equal(parse("tab=teams&sort=avgDurationSeconds").sort, "avgDurationSeconds");
  });

  it("drops the position on the Teams tab", () => {
    assert.equal(parse("tab=teams&position=3").position, null);
    assert.equal(parse("tab=heroes&position=3").position, 3);
  });

  it("cuts the name search to 60 characters", () => {
    assert.equal(parse(`q=${"a".repeat(80)}`).q.length, 60);
  });

  it("accepts minGames 0 and patch 0", () => {
    const state = parse("minGames=0&patchId=0");
    assert.equal(state.minGames, 0);
    assert.equal(state.patchId, 0);
  });
});

describe("parseStatsInstant", () => {
  it("normalizes instants to UTC with Z", () => {
    assert.equal(parseStatsInstant("2026-08-13T02:00:00+02:00"), "2026-08-13T00:00:00Z");
    assert.equal(parseStatsInstant("2026-08-13T00:00Z"), "2026-08-13T00:00:00Z");
    assert.equal(parseStatsInstant("2026-08-13T00:00:00.250Z"), "2026-08-13T00:00:00.250Z");
  });

  it("reads a bare date as midnight UTC", () => {
    assert.equal(parseStatsInstant("2026-08-13"), "2026-08-13T00:00:00Z");
  });

  it("rejects local times and garbage", () => {
    assert.equal(parseStatsInstant("2026-08-13T00:00"), null);
    assert.equal(parseStatsInstant("13.8.2026"), null);
    assert.equal(parseStatsInstant(""), null);
    assert.equal(parseStatsInstant(null), null);
  });
});

describe("statsUrlQuery", () => {
  it("is empty for the defaults", () => {
    assert.equal(statsUrlQuery(DEFAULT_STATS_STATE), "");
  });

  it("writes a 1-based page and round-trips through the parser", () => {
    const state: StatsUrlState = {
      ...DEFAULT_STATS_STATE,
      direction: "asc",
      from: "2026-08-13T00:00:00Z",
      minGames: 10,
      page: 1,
      patchId: 60,
      position: 1,
      q: "Team Spirit",
      size: 25,
      sort: "name",
      tab: "players",
      teamId: TEAM,
      to: "2026-08-21T00:00:00Z",
      tournamentId: TOURNAMENT
    };
    const query = statsUrlQuery(state);

    assert.equal(new URLSearchParams(query).get("page"), "2");
    assert.deepEqual(parse(query), state);
  });

  it("writes sort and direction together when either differs from the default", () => {
    const params = new URLSearchParams(statsUrlQuery({ ...DEFAULT_STATS_STATE, direction: "asc" }));
    assert.equal(params.get("sort"), "games");
    assert.equal(params.get("direction"), "asc");
  });
});

describe("statsApiPath", () => {
  it("sends the explicit sort and a 0-based page", () => {
    const path = statsApiPath({ ...DEFAULT_STATS_STATE, page: 2, tab: "teams" });
    const [route, query] = path.split("?");
    const params = new URLSearchParams(query);

    assert.equal(route, "/public/stats/teams");
    assert.equal(params.get("page"), "2");
    assert.equal(params.get("size"), "50");
    assert.equal(params.get("sort"), "games");
    assert.equal(params.get("direction"), "desc");
  });

  it("sends only the filters that are set, and no position to teams", () => {
    const heroes = new URLSearchParams(
      statsApiPath({ ...DEFAULT_STATS_STATE, minGames: 0, patchId: 60, position: 4 }).split("?")[1]
    );
    assert.equal(heroes.get("position"), "4");
    assert.equal(heroes.get("patchId"), "60");
    assert.equal(heroes.get("minGames"), "0");
    assert.equal(heroes.has("tournamentId"), false);
    assert.equal(heroes.has("q"), false);

    const teams = new URLSearchParams(statsApiPath({ ...DEFAULT_STATS_STATE, position: 4, tab: "teams" }).split("?")[1]);
    assert.equal(teams.has("position"), false);
  });
});

describe("state changes", () => {
  const base: StatsUrlState = { ...DEFAULT_STATS_STATE, page: 3, position: 2, sort: "bans", direction: "asc" };

  it("a filter change goes back to the first page", () => {
    const next = withStatsFilters(base, { q: "  Pudge  " });
    assert.equal(next.page, 0);
    assert.equal(next.q, "Pudge");
    assert.equal(next.sort, "bans");
  });

  it("a tab change resets sort and page and drops the position for teams", () => {
    const players = withStatsTab(base, "players");
    assert.equal(players.sort, "games");
    assert.equal(players.direction, "desc");
    assert.equal(players.page, 0);
    assert.equal(players.position, 2);
    assert.equal(withStatsTab(base, "teams").position, null);
  });

  it("clicking the sorted column flips it; another column starts in its own direction", () => {
    const flipped = withStatsSort(base, "bans");
    assert.equal(flipped.direction, "desc");
    assert.equal(flipped.page, 0);

    assert.equal(withStatsSort(base, "winRate").direction, "desc");
    assert.equal(withStatsSort(base, "name").direction, "asc");
  });

  it("ignores a sort key the tab doesn't have", () => {
    const teams: StatsUrlState = { ...DEFAULT_STATS_STATE, tab: "teams" };
    assert.equal(withStatsSort(teams, "bans"), teams);
  });

  it("paging and page size", () => {
    assert.equal(withStatsPage(base, -2).page, 0);
    assert.equal(withStatsPage(base, 4).page, 4);
    assert.equal(withStatsPageSize(base, 100).size, 100);
    assert.equal(withStatsPageSize(base, 100).page, 0);
    assert.equal(withStatsPageSize(base, 500), base);
  });

  it("reset keeps the tab and page size only", () => {
    const reset = withoutStatsFilters({ ...base, size: 100, tab: "players", tournamentId: TOURNAMENT });
    assert.deepEqual(reset, { ...DEFAULT_STATS_STATE, size: 100, tab: "players" });
    assert.equal(hasActiveStatsFilters(reset), false);
    assert.equal(hasActiveStatsFilters(base), true);
  });
});

describe("date range", () => {
  it("from must be before to", () => {
    assert.equal(isValidStatsRange({ from: null, to: null }), true);
    assert.equal(isValidStatsRange({ from: "2026-08-13T00:00:00Z", to: null }), true);
    assert.equal(isValidStatsRange({ from: "2026-08-13T00:00:00Z", to: "2026-08-14T00:00:00Z" }), true);
    assert.equal(isValidStatsRange({ from: "2026-08-13T00:00:00Z", to: "2026-08-13T00:00:00Z" }), false);
    assert.equal(isValidStatsRange({ from: "2026-08-14T00:00:00Z", to: "2026-08-13T00:00:00Z" }), false);
  });

  it("date inputs are UTC days and the end day is inclusive in the picker", () => {
    assert.equal(statsInstantOfDateInput("2026-08-13", "from"), "2026-08-13T00:00:00Z");
    assert.equal(statsInstantOfDateInput("2026-08-20", "to"), "2026-08-21T00:00:00Z");
    assert.equal(statsInstantOfDateInput("2026-12-31", "to"), "2027-01-01T00:00:00Z");
    assert.equal(statsInstantOfDateInput("", "from"), null);

    assert.equal(statsDateInputValue("2026-08-13T00:00:00Z", "from"), "2026-08-13");
    assert.equal(statsDateInputValue("2026-08-21T00:00:00Z", "to"), "2026-08-20");
    assert.equal(statsDateInputValue("2026-08-20T12:00:00Z", "to"), "2026-08-20");
    assert.equal(statsDateInputValue(null, "to"), "");
  });
});

describe("column view", () => {
  it("is read from the URL per tab and left out when it is the default", () => {
    assert.equal(parse("").view, "overview");
    assert.equal(parse("view=Farm").view, "farm");
    assert.equal(parse("tab=teams&view=per-game").view, "per-game");
    // A view of another tab, or an unknown one, falls back to the tab's first view.
    assert.equal(parse("tab=teams&view=farm").view, "overview");
    assert.equal(parse("view=everything").view, "overview");

    assert.equal(statsUrlQuery(parse("view=overview")), "");
    assert.equal(statsUrlQuery(parse("tab=players&view=combat")), "tab=players&view=combat");
  });

  it("changes only the columns, never the request", () => {
    const state = parse(`tournamentId=${TOURNAMENT}&sort=kda&direction=desc`);
    const farm = withStatsView(state, "farm");

    assert.equal(farm.view, "farm");
    assert.equal(statsApiPath(farm), statsApiPath(state));
    assert.equal(farm.page, state.page);
    assert.equal(withStatsView(state, "per-game"), state);
  });

  it("goes back to the default on another tab and survives a filter reset", () => {
    const combat = withStatsView(parse("tab=players"), "combat");

    assert.equal(withStatsTab(combat, "heroes").view, "overview");
    assert.equal(withoutStatsFilters(combat).view, "combat");
  });
});

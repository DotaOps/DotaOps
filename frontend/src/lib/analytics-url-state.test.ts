import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  DEFAULT_ANALYTICS_FILTERS,
  analyticsFiltersKey,
  analyticsUrlQuery,
  parseAnalyticsUrl,
  playerTabFrom,
  recheckFilters,
  resolveAnalyticsFilters,
  staffTabFrom,
  type AnalyticsUrlFilters
} from "./analytics-url-state.ts";

const TEAM = "11111111-1111-4111-8111-111111111111";
const TOURNAMENT = "22222222-2222-4222-8222-222222222222";
const HERO = "33333333-3333-4333-8333-333333333333";
const OTHER = "44444444-4444-4444-8444-444444444444";

function parse(query: string, convertLocalTimes = false) {
  return parseAnalyticsUrl(new URLSearchParams(query), convertLocalTimes);
}

/** Parses a query and writes it back, as the page does on load and after every change. */
function roundTrip(query: string, defaultTab = "me") {
  const url = parse(query);
  const tab = defaultTab === "me" ? playerTabFrom(url.rawTab, url.selectedHeroId) : staffTabFrom(url.rawTab);
  return analyticsUrlQuery({ defaultTab, filters: url.filters, selectedHeroId: url.selectedHeroId, tab });
}

describe("analytics URL round trip", () => {
  it("restores the same filters, tab and hero after a reload", () => {
    const queries = [
      "",
      "tab=heroes",
      "tab=team",
      "tab=compare",
      "range=30d",
      "range=90d&teamId=" + TEAM,
      `from=2026-11-01T00%3A00%3A00.000Z&to=2026-12-01T00%3A00%3A00.000Z&tournamentId=${TOURNAMENT}`,
      `tab=heroes&teamId=${TEAM}&tournamentId=${TOURNAMENT}&selectedHeroId=${HERO}`
    ];

    for (const query of queries) {
      const written = roundTrip(query);
      assert.equal(written, new URLSearchParams(query).toString(), query);
      assert.equal(roundTrip(written), written, `stable: ${query}`);
    }
  });

  it("writes the default tab only when a hero is selected", () => {
    assert.equal(analyticsUrlQuery({ defaultTab: "me", filters: DEFAULT_ANALYTICS_FILTERS, selectedHeroId: null, tab: "me" }), "");
    assert.equal(
      analyticsUrlQuery({ defaultTab: "heroes", filters: DEFAULT_ANALYTICS_FILTERS, selectedHeroId: HERO, tab: "heroes" }),
      `tab=heroes&selectedHeroId=${HERO}`
    );
  });

  it("keeps staff tabs", () => {
    assert.equal(roundTrip("tab=drilldown&range=30d", "overview"), "tab=drilldown&range=30d");
    assert.equal(roundTrip("tab=unknown", "overview"), "");
  });
});

describe("the hero parameter", () => {
  it("is a selection: it never becomes a data filter", () => {
    const url = parse(`tab=heroes&selectedHeroId=${HERO}&teamId=${TEAM}`);
    const resolved = resolveAnalyticsFilters(url.filters, Date.parse("2026-12-08T00:00:00Z"), {
      includeTeamAndTournament: true
    });

    assert.equal(url.selectedHeroId, HERO);
    assert.deepEqual(Object.keys(resolved).sort(), ["teamId"]);
    assert.equal(
      analyticsFiltersKey(url.filters),
      analyticsFiltersKey(parse(`tab=heroes&teamId=${TEAM}`).filters),
      "selecting a hero does not change the data's cache key"
    );
  });

  it("reads the old heroId parameter and writes selectedHeroId", () => {
    const url = parse(`heroId=${HERO}`);

    assert.equal(url.selectedHeroId, HERO);
    assert.equal(playerTabFrom(url.rawTab, url.selectedHeroId), "heroes");
    assert.equal(roundTrip(`heroId=${HERO}`), `tab=heroes&selectedHeroId=${HERO}`);
  });

  it("prefers selectedHeroId over the old name", () => {
    assert.equal(parse(`heroId=${OTHER}&selectedHeroId=${HERO}`).selectedHeroId, HERO);
  });
});

describe("invalid parameters are normalized, not sent", () => {
  it("drops malformed ids and unknown ranges", () => {
    const url = parse("teamId=abc&tournamentId=42&selectedHeroId=x&range=7d");

    assert.deepEqual(url.filters, DEFAULT_ANALYTICS_FILTERS);
    assert.equal(url.selectedHeroId, null);
    assert.equal(roundTrip("teamId=abc&tournamentId=42&selectedHeroId=x&range=7d"), "");
  });

  it("lowercases ids so equal filters give equal URLs", () => {
    assert.equal(parse(`teamId=${TEAM.toUpperCase()}`).filters.teamId, TEAM);
  });

  it("turns an explicit time window into a custom range", () => {
    const url = parse("range=30d&from=2026-11-01T00:00:00Z");

    assert.equal(url.filters.range, "custom");
    assert.equal(url.filters.from, "2026-11-01T00:00:00.000Z");
  });

  it("leaves old local times to the browser", () => {
    assert.equal(parse("from=2026-11-01").hasLocalTimes, true);
    assert.equal(parse("from=2026-11-01").filters.range, "all");
    assert.equal(parse("from=2026-11-01", true).filters.range, "custom");
  });

  it("maps old tab names", () => {
    assert.equal(playerTabFrom("personal", null), "heroes");
    assert.equal(playerTabFrom("overview", null), "me");
    assert.equal(playerTabFrom("insights", null), "insights");
    assert.equal(parse("analyticsTab=team").rawTab, "team");
  });
});

describe("dependent picks", () => {
  const filters: AnalyticsUrlFilters = { ...DEFAULT_ANALYTICS_FILTERS, teamId: TEAM, tournamentId: TOURNAMENT };

  it("drops a team or tournament the viewer cannot choose", () => {
    assert.deepEqual(recheckFilters(filters, { teamIds: [OTHER], tournamentIds: [TOURNAMENT] }), {
      ...filters,
      teamId: null
    });
    assert.deepEqual(recheckFilters(filters, { teamIds: [TEAM], tournamentIds: [] }), { ...filters, tournamentId: null });
  });

  it("keeps the picks when they are allowed or a list did not load", () => {
    assert.equal(recheckFilters(filters, { teamIds: [TEAM], tournamentIds: [TOURNAMENT] }), filters);
    assert.equal(recheckFilters(filters, { teamIds: null, tournamentIds: null }), filters);
  });

  it("keeps the selected hero apart from the data filters (Hero Analytics V2)", () => {
    const params = new URLSearchParams(`tab=heroes&teamId=${TEAM}&selectedHeroId=${HERO}`);
    const url = parseAnalyticsUrl(params, true);

    assert.equal(url.selectedHeroId, HERO);
    assert.deepEqual(resolveAnalyticsFilters(url.filters, 0, { includeTeamAndTournament: true }), { teamId: TEAM });
    assert.equal(
      analyticsUrlQuery({ defaultTab: "me", filters: url.filters, selectedHeroId: OTHER, tab: "heroes" }),
      `tab=heroes&teamId=${TEAM}&selectedHeroId=${OTHER}`,
      "picking another hero changes only selectedHeroId"
    );
  });
});

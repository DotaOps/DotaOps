import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  EMPTY_DETAIL_SCOPE,
  detailGamesApiPath,
  detailRangeText,
  detailScopeQuery,
  detailUrlQuery,
  hasDetailScope,
  heroDetailApiPath,
  isDetailKey,
  parseDetailUrl,
  playerDetailApiPath,
  statsTablePath,
  teamDetailApiPath,
  withDetailPage,
  withDetailScope,
  withoutDetailScope
} from "./public-detail-scope.ts";

const TOURNAMENT = "7F3C2A10-1B2C-4D3E-8F40-5A6B7C8D9E0F";
const PROFILE = "0b3c1b6e-5a7d-4f1e-9c2a-3d4e5f6a7b8c";

function parse(query: string) {
  return parseDetailUrl(new URLSearchParams(query));
}

describe("parseDetailUrl", () => {
  it("reads the scope and the games page", () => {
    const state = parse(`tournamentId=${TOURNAMENT}&patchId=60&from=2026-03-01T00:00:00Z&to=2026-12-01&page=3`);

    assert.deepEqual(state, {
      from: "2026-03-01T00:00:00Z",
      page: 2,
      patchId: 60,
      rangeDropped: false,
      to: "2026-12-01T00:00:00Z",
      tournamentId: TOURNAMENT.toLowerCase()
    });
  });

  it("drops malformed values", () => {
    assert.deepEqual(parse("tournamentId=ti-2026&patchId=-1&from=yesterday&page=0&sort=games&teamId=x"), {
      from: null,
      page: 0,
      patchId: null,
      rangeDropped: false,
      to: null,
      tournamentId: null
    });
    assert.equal(parse("patchId=0").patchId, 0, "patch id 0 is a patch");
  });

  it("drops a range whose start is not before its end, and says so", () => {
    const state = parse("from=2026-05-01&to=2026-05-01&patchId=60");

    assert.equal(state.from, null);
    assert.equal(state.to, null);
    assert.equal(state.rangeDropped, true);
    assert.equal(state.patchId, 60);
  });
});

describe("detail URL and API paths", () => {
  const state = parse(`to=2026-12-01&from=2026-03-01&patchId=60&tournamentId=${TOURNAMENT}`);

  it("writes the canonical query", () => {
    const expected = `tournamentId=${TOURNAMENT.toLowerCase()}&patchId=60&from=2026-03-01T00%3A00%3A00Z&to=2026-12-01T00%3A00%3A00Z`;

    assert.equal(detailScopeQuery(state), expected);
    assert.equal(detailUrlQuery(state), expected);
    assert.equal(detailUrlQuery(withDetailPage(state, 1)), `${expected}&page=2`);
    assert.equal(detailUrlQuery(parse("")), "");
  });

  it("goes back to the first page when the scope changes", () => {
    const paged = withDetailPage(state, 4);

    assert.equal(withDetailScope(paged, { patchId: null }).page, 0);
    assert.equal(withDetailScope(paged, { patchId: null }).patchId, null);
    assert.deepEqual(withoutDetailScope(paged), { ...EMPTY_DETAIL_SCOPE, page: 0, rangeDropped: false });
    assert.equal(hasDetailScope(state), true);
    assert.equal(hasDetailScope(EMPTY_DETAIL_SCOPE), false);
    assert.equal(hasDetailScope({ ...EMPTY_DETAIL_SCOPE, patchId: 0 }), true);
  });

  it("builds the endpoint paths", () => {
    assert.equal(heroDetailApiPath("anti-mage", EMPTY_DETAIL_SCOPE), "/public/stats/heroes/anti-mage");
    assert.equal(teamDetailApiPath("team-falcons", { ...EMPTY_DETAIL_SCOPE, patchId: 60 }), "/public/stats/teams/team-falcons?patchId=60");
    assert.equal(playerDetailApiPath(PROFILE.toUpperCase(), EMPTY_DETAIL_SCOPE), `/public/stats/players/${PROFILE}`);
  });

  it("lists the entity's games in the scope, 25 a page", () => {
    assert.equal(
      detailGamesApiPath({ heroId: "HERO-1" }, state, 2),
      `/public/games?heroId=hero-1&tournamentId=${TOURNAMENT.toLowerCase()}&from=2026-03-01T00%3A00%3A00Z&to=2026-12-01T00%3A00%3A00Z&patchId=60&page=2&size=25`
    );
    assert.equal(detailGamesApiPath({ profileId: PROFILE }, EMPTY_DETAIL_SCOPE, 0), `/public/games?profileId=${PROFILE}&page=0&size=25`);
  });

  it("links back to the table of the same kind and scope", () => {
    assert.equal(statsTablePath("hero", EMPTY_DETAIL_SCOPE), "/stats");
    assert.equal(statsTablePath("team", { ...EMPTY_DETAIL_SCOPE, patchId: 60 }), "/stats?tab=teams&patchId=60");
    assert.equal(statsTablePath("player", EMPTY_DETAIL_SCOPE), "/stats?tab=players");
  });

  it("validates route keys", () => {
    assert.equal(isDetailKey("hero", "anti-mage"), true);
    assert.equal(isDetailKey("hero", "Anti-Mage"), false);
    assert.equal(isDetailKey("team", "a".repeat(81)), false);
    assert.equal(isDetailKey("player", PROFILE), true);
    assert.equal(isDetailKey("player", "anti-mage"), false);
  });
});

describe("detailRangeText", () => {
  it("shows UTC days with the last day included", () => {
    assert.equal(detailRangeText({ from: "2026-03-01T00:00:00Z", to: "2026-11-30T00:00:00Z" }), "2026-03-01 to 2026-11-29");
    assert.equal(detailRangeText({ from: "2026-03-01T00:00:00Z", to: "2026-03-02T00:00:00Z" }), "2026-03-01");
    assert.equal(detailRangeText({ from: "2026-03-01T00:00:00Z", to: null }), "from 2026-03-01");
    assert.equal(detailRangeText({ from: null, to: "2026-03-02T00:00:00Z" }), "until 2026-03-01");
    assert.equal(detailRangeText({ from: null, to: null }), null);
  });
});

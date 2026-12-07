import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  heroPagePath,
  isProfileId,
  isStatsSlug,
  playerPagePath,
  statsDetailQuery,
  teamPagePath
} from "./public-stats-paths.ts";

const PROFILE = "0b3c1b6e-5a7d-4f1e-9c2a-3d4e5f6a7b8c";

describe("detail page paths", () => {
  it("builds the three addresses", () => {
    assert.equal(heroPagePath("anti-mage"), "/stats/heroes/anti-mage");
    assert.equal(teamPagePath("team-falcons"), "/stats/teams/team-falcons");
    assert.equal(playerPagePath(PROFILE.toUpperCase()), `/stats/players/${PROFILE}`);
  });

  it("carries the scope in a fixed order and leaves out empty values", () => {
    const scope = { from: "2026-08-01T00:00:00Z", patchId: 60, to: null, tournamentId: "t-1" };
    assert.equal(statsDetailQuery(scope), "?tournamentId=t-1&patchId=60&from=2026-08-01T00%3A00%3A00Z");
    assert.equal(heroPagePath("axe", { patchId: 0 }), "/stats/heroes/axe?patchId=0");
    assert.equal(statsDetailQuery({ tournamentId: "" }), "");
    assert.equal(statsDetailQuery(null), "");
  });

  it("gives no address without a valid key", () => {
    assert.equal(heroPagePath(null), null);
    assert.equal(heroPagePath("Anti Mage"), null);
    assert.equal(teamPagePath("a".repeat(81)), null);
    assert.equal(playerPagePath("not-a-uuid"), null);
    assert.equal(isStatsSlug("a-b-1"), true);
    assert.equal(isStatsSlug("a--b"), false);
    assert.equal(isProfileId(PROFILE), true);
  });
});

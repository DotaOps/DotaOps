import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { tournamentTeamVisual } from "./tournament-team-ref.ts";

describe("tournament team logo and slug", () => {
  it("reads both from a public team response", () => {
    assert.deepEqual(
      tournamentTeamVisual({
        id: "9f9e1a41-ff21-3f10-9a78-4de7f7022f99",
        logoUrl: "https://example.test/team-spirit.png",
        name: "Team Spirit",
        seedNumber: 1,
        slug: "team-spirit",
        tag: "TS"
      }),
      { logoUrl: "https://example.test/team-spirit.png", slug: "team-spirit" }
    );
  });

  it("accepts the snake_case logo field", () => {
    assert.deepEqual(tournamentTeamVisual({ logo_url: "/logo.png", slug: "a" }), { logoUrl: "/logo.png", slug: "a" });
  });

  it("gives null for missing, blank or wrongly typed parts", () => {
    assert.deepEqual(tournamentTeamVisual({ logoUrl: "  ", name: "No logo" }), { logoUrl: null, slug: null });
    assert.deepEqual(tournamentTeamVisual({ logoUrl: 42, slug: false }), { logoUrl: null, slug: null });
  });

  it("gives null for no team at all", () => {
    assert.deepEqual(tournamentTeamVisual(null), { logoUrl: null, slug: null });
    assert.deepEqual(tournamentTeamVisual(undefined), { logoUrl: null, slug: null });
    assert.deepEqual(tournamentTeamVisual(["team"]), { logoUrl: null, slug: null });
  });
});

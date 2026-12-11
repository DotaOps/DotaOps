import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  mapPublicTournamentTeams,
  rosterBadge,
  rosterRoleLabel,
  splitRoster,
  teamCardSubtitle,
  teamSlugsById
} from "./public-tournament-teams.ts";

const TEAM_ID = "9F9E1A41-FF21-3F10-9A78-4DE7F7022F99";
const PROFILE_ID = "1b2c3d4e-0000-4000-8000-000000000001";

describe("public tournament teams", () => {
  it("maps a team with its roster snapshot", () => {
    const [team] = mapPublicTournamentTeams([
      {
        id: TEAM_ID,
        logoUrl: "https://example.test/logo.png",
        manualPlayers: [],
        name: "Ljubljana Wardens",
        roster: [
          { name: "Carry One", profileId: PROFILE_ID, role: "carry", starter: true },
          { name: "Guest", profileId: null, role: null, starter: true },
          { name: "Bench", profileId: PROFILE_ID, role: "substitute", starter: false }
        ],
        seedNumber: 2,
        slug: "ljubljana-wardens",
        tag: "LJW"
      }
    ]);

    assert.equal(team.slug, "ljubljana-wardens");
    assert.equal(team.seedNumber, 2);
    assert.equal(team.roster.length, 3);
    assert.deepEqual(team.roster[1], { name: "Guest", profileId: null, role: null, starter: true });
    assert.equal(team.roster[2].starter, false);
  });

  it("keeps a disbanded team by name without a slug", () => {
    const [team] = mapPublicTournamentTeams([{ id: TEAM_ID, name: "Gone", slug: null }]);

    assert.equal(team.name, "Gone");
    assert.equal(team.slug, null);
    assert.deepEqual(team.roster, []);
    assert.equal(team.seedNumber, null);
  });

  it("leaves out malformed teams and roster members", () => {
    const teams = mapPublicTournamentTeams([
      null,
      { name: "No id" },
      { id: TEAM_ID, name: "  " },
      { id: TEAM_ID, name: "Kept", roster: [{ profileId: PROFILE_ID }, "x", { name: "Ok" }], seedNumber: -1 }
    ]);

    assert.equal(teams.length, 1);
    assert.deepEqual(teams[0].roster, [{ name: "Ok", profileId: null, role: null, starter: true }]);
    assert.equal(teams[0].seedNumber, null);
    assert.deepEqual(mapPublicTournamentTeams({ teams: [] }), []);
  });

  it("looks up slugs by lower-case team id", () => {
    const slugs = teamSlugsById(mapPublicTournamentTeams([
      { id: TEAM_ID, name: "A", slug: "a" },
      { id: "other", name: "B", slug: null }
    ]));

    assert.equal(slugs.get(TEAM_ID.toLowerCase()), "a");
    assert.equal(slugs.get("other"), null);
    assert.equal(slugs.has("missing"), false);
  });

  it("labels roles and splits the bench", () => {
    assert.equal(rosterRoleLabel("offlane"), "Offlane");
    assert.equal(rosterRoleLabel("hard_support"), "Hard support");
    assert.equal(rosterRoleLabel(null), null);

    const { bench, starters } = splitRoster([
      { name: "A", profileId: null, role: "mid", starter: true },
      { name: "B", profileId: null, role: "coach", starter: false }
    ]);
    assert.deepEqual(starters.map((member) => member.name), ["A"]);
    assert.deepEqual(bench.map((member) => member.name), ["B"]);
  });

  it("hides a team card's tag when it repeats the name", () => {
    assert.equal(teamCardSubtitle({ name: "OG", seedNumber: null, tag: "OG" }), null);
    assert.equal(teamCardSubtitle({ name: "LEGION", seedNumber: null, tag: "legion" }), null);
    assert.equal(teamCardSubtitle({ name: "1win", seedNumber: 3, tag: "1WIN" }), "Seed 3");
    assert.equal(teamCardSubtitle({ name: "O.G.", seedNumber: null, tag: "og" }), null);
    assert.equal(teamCardSubtitle({ name: "Team Liquid", seedNumber: 1, tag: "TL" }), "TL · Seed 1");
    assert.equal(teamCardSubtitle({ name: "Team Liquid", seedNumber: null, tag: null }), null);
  });

  it("shows a role badge only from roster data, without repeating Substitute on the bench", () => {
    assert.equal(rosterBadge({ role: "carry", starter: true }), "Carry");
    assert.equal(rosterBadge({ role: null, starter: true }), null);
    assert.equal(rosterBadge({ role: "substitute", starter: false }), null);
    assert.equal(rosterBadge({ role: "coach", starter: false }), "Coach");
    assert.equal(rosterBadge({ role: "substitute", starter: true }), "Substitute");
  });
});

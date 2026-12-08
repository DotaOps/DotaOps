import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  PROFILE_AME,
  PROFILE_OLD,
  TEAM_FALCONS,
  emptyHeroDetailJson,
  heroDetailJson,
  playerDetailJson,
  teamDetailJson
} from "./public-detail-fixtures.ts";
import {
  mapDetailHeroRef,
  mapDetailPlayerRef,
  mapDetailTeamRef,
  mapHeroDetail,
  mapPlayerDetail,
  mapTeamDetail
} from "./public-detail-parse.ts";

describe("mapHeroDetail", () => {
  it("maps a complete hero page", () => {
    const detail = mapHeroDetail(heroDetailJson());

    assert.equal(detail.hero.name, "Anti-Mage");
    assert.equal(detail.hero.slug, "anti-mage");
    assert.equal(detail.hero.id, "00000000-0000-4000-8000-000000000001");
    assert.equal(detail.hero.primaryAttr, "agi");
    assert.equal(detail.hero.attackType, "Melee");
    assert.deepEqual(detail.hero.roles, ["Carry", "Escape", "Nuker"]);
    assert.deepEqual(detail.scope, { games: 905, gamesWithDraft: 903 });
    assert.equal(detail.row?.games, 44);
    assert.equal(detail.row?.pickRate, 4.86);
    assert.equal(detail.row?.bans, 17);
    assert.equal(detail.row?.avgHealing, 0, "a real zero stays zero");
    assert.equal(detail.unassignedGames, 3);
  });

  it("orders positions by number and keeps the averages", () => {
    const { positions } = mapHeroDetail(heroDetailJson());

    assert.deepEqual(
      positions.map((entry) => entry.position),
      [1, 3]
    );
    assert.equal(positions[0]?.avgGpm, 690.5);
    assert.equal(positions[0]?.kda, 4.1);
  });

  it("keeps null numbers and lower-cases ids", () => {
    const detail = mapHeroDetail(heroDetailJson());
    const [ame, skiter] = detail.players;

    assert.equal(ame?.player?.profileId, PROFILE_AME);
    assert.equal(ame?.player?.name, "Ame", "names are trimmed");
    assert.equal(ame?.team?.id, TEAM_FALCONS);
    assert.equal(skiter?.avgGpm, null);
    assert.equal(skiter?.team, null);

    const liquid = detail.teams[1];
    assert.equal(liquid?.picks, 0);
    assert.equal(liquid?.wins, null);
    assert.equal(liquid?.winRate, null);
    assert.equal(liquid?.bans, 9);
  });

  it("maps a hero without games in the scope", () => {
    const detail = mapHeroDetail(emptyHeroDetailJson());

    assert.equal(detail.row, null);
    assert.deepEqual(detail.players, []);
    assert.deepEqual(detail.positions, []);
    assert.deepEqual(detail.teams, []);
    assert.deepEqual(detail.hero.roles, []);
    assert.deepEqual(detail.scope, { games: 0, gamesWithDraft: 0 });
  });

  it("reads wrong types as missing, never as zero", () => {
    const json = heroDetailJson();
    json.row = { games: "41", winRate: "n/a", bans: true, kda: Number.NaN };
    json.positions = [{ games: 3, position: null }, { games: 2, position: "2" }, "junk"];
    json.players = [{ games: 1, player: null, team: {} }];
    json.unassignedGames = "x";
    json.scope = null;
    (json.hero as Record<string, unknown>).roles = ["Carry", 3, " "];

    const detail = mapHeroDetail(json);

    assert.equal(detail.row?.games, 41);
    assert.equal(detail.row?.winRate, null);
    assert.equal(detail.row?.bans, null);
    assert.equal(detail.row?.kda, null);
    assert.equal(detail.row?.avgGpm, null);
    assert.deepEqual(
      detail.positions.map((entry) => entry.position),
      [2],
      "a position without a number is dropped"
    );
    assert.equal(detail.players[0]?.player, null, "an unlinked player");
    assert.equal(detail.players[0]?.team, null, "an empty team object is no team");
    assert.equal(detail.unassignedGames, null);
    assert.deepEqual(detail.scope, { games: null, gamesWithDraft: null });
    assert.deepEqual(detail.hero.roles, ["Carry"]);
  });

  it("rejects an answer that is not a hero page", () => {
    assert.throws(() => mapHeroDetail(null), /hero response/);
    assert.throws(() => mapHeroDetail([]), /hero response/);
    assert.throws(() => mapHeroDetail({ row: {} }), /hero response/);
  });
});

describe("mapPlayerDetail", () => {
  it("maps a complete player page", () => {
    const detail = mapPlayerDetail(playerDetailJson());

    assert.deepEqual(detail.player, { name: "Ame", profileId: PROFILE_AME });
    assert.equal(detail.bio, "Carry for Xtreme Gaming. 75 games across 6 events in 2026.");
    assert.equal(detail.row?.games, 62);
    assert.equal(detail.row?.mostPlayedPosition, 2);
    assert.deepEqual(detail.row?.team, {
      id: TEAM_FALCONS,
      logoUrl: "https://cdn.example.test/teams/team-falcons.png",
      name: "Team Falcons",
      slug: "team-falcons",
      tag: null
    });
    assert.equal(detail.noTeamGames, 2);
    assert.equal(detail.unassignedGames, 4);
    assert.equal(detail.teams.length, 2);
    assert.equal(detail.teams[0]?.firstPlayedAt, "2026-03-01T12:00:00Z");
    assert.equal(detail.teams[1]?.lastPlayedAt, null);
    assert.equal(detail.heroes[1]?.hero?.slug, null, "a hero without a slug keeps the rest");
    assert.equal(detail.heroes[1]?.hero?.name, "Kez");
    assert.equal(detail.heroes[1]?.kda, null);
    assert.equal(detail.positions[0]?.kda, null, "player positions have no averages");
  });

  it("has no row team when the player row has none", () => {
    const json = playerDetailJson();
    json.row = { games: 3, teamId: null, teamName: null };
    json.bio = "   ";

    assert.equal(mapPlayerDetail(json).row?.team, null);
    assert.equal(mapPlayerDetail(json).bio, null);
  });

  it("maps an empty scope", () => {
    const json = playerDetailJson();
    json.row = null;
    json.teams = [];
    json.heroes = [];
    json.positions = [];
    json.noTeamGames = 0;
    json.unassignedGames = 0;

    const detail = mapPlayerDetail(json);
    assert.equal(detail.row, null);
    assert.deepEqual(detail.teams, []);
    assert.deepEqual(detail.heroes, []);
    assert.equal(detail.noTeamGames, 0);
  });

  it("maps the player's tournaments with a disbanded team as text", () => {
    const json = playerDetailJson();
    json.tournaments = [
      {
        id: "cccccccc-0000-4000-8000-000000000003",
        role: "mid",
        slug: "autumn-cup",
        status: "finished",
        team: { id: TEAM_FALCONS, name: "Gone", slug: null },
        title: "Autumn Cup"
      }
    ];

    const [entry] = mapPlayerDetail(json).tournaments;
    assert.equal(entry?.role, "mid");
    assert.equal(entry?.seedNumber, null);
    assert.equal(entry?.team?.name, "Gone");
    assert.equal(entry?.team?.slug, null);
  });

  it("rejects an answer without a player", () => {
    assert.throws(() => mapPlayerDetail({ player: null }), /player response/);
    assert.throws(() => mapPlayerDetail("x"), /player response/);
  });
});

describe("mapTeamDetail", () => {
  it("maps a complete team page", () => {
    const detail = mapTeamDetail(teamDetailJson());

    assert.equal(detail.team.id, TEAM_FALCONS);
    assert.equal(detail.team.tag, "FLCN");
    assert.equal(detail.row?.series, 25);
    assert.equal(detail.row?.avgDurationSeconds, 2190.5);
    assert.deepEqual(detail.scope, { games: 61, gamesWithDraft: 60 });
    assert.deepEqual(
      detail.players.map((player) => [player.player?.profileId, player.inLatestLineup]),
      [
        [PROFILE_AME, true],
        [PROFILE_OLD, false]
      ]
    );
    assert.equal(detail.players[1]?.kda, null);
    assert.equal(detail.players[1]?.mostPlayedPosition, null);
    assert.equal(detail.heroes[1]?.hero?.slug, null);
    assert.equal(detail.opponentPicks[0]?.hero?.name, "Pudge");
    assert.equal(detail.opponentBans[0]?.bans, 17);
    assert.deepEqual(detail.opponentBans[1], { bans: null, hero: null });
  });

  it("reads a missing lineup flag as unknown", () => {
    const json = teamDetailJson();
    json.players = [{ games: 2, inLatestLineup: "yes", player: { name: "X", profileId: PROFILE_AME } }];

    assert.equal(mapTeamDetail(json).players[0]?.inLatestLineup, null);
  });

  it("maps the team's tournaments and leaves out broken entries", () => {
    const json = teamDetailJson();
    json.row = null;
    json.tournaments = [
      { id: "AAAAAAAA-0000-4000-8000-000000000001", seedNumber: 2, slug: "winter-cup", startsAt: "2026-12-01T18:00:00Z", status: "live", title: "Winter Cup" },
      { id: "bbbbbbbb-0000-4000-8000-000000000002", title: "  " },
      { title: "No id" }
    ];

    const detail = mapTeamDetail(json);
    assert.equal(detail.row, null);
    assert.deepEqual(detail.tournaments, [
      {
        id: "aaaaaaaa-0000-4000-8000-000000000001",
        role: null,
        seedNumber: 2,
        slug: "winter-cup",
        startsAt: "2026-12-01T18:00:00Z",
        status: "live",
        team: null,
        title: "Winter Cup"
      }
    ]);
    assert.deepEqual(mapTeamDetail(teamDetailJson()).tournaments, []);
  });

  it("rejects an answer without a team", () => {
    assert.throws(() => mapTeamDetail({ team: {} }), /team response/);
    assert.throws(() => mapTeamDetail(undefined), /team response/);
  });
});

describe("shared refs", () => {
  it("maps hero, player and team refs", () => {
    assert.equal(mapDetailHeroRef(null), null);
    assert.equal(mapDetailHeroRef({}), null);
    assert.deepEqual(mapDetailHeroRef({ dotaHeroId: "7", name: "Earthshaker" }), {
      dotaHeroId: 7,
      iconUrl: null,
      id: null,
      imageUrl: null,
      name: "Earthshaker",
      slug: null
    });
    assert.equal(mapDetailPlayerRef({ name: " ", profileId: null }), null);
    assert.deepEqual(mapDetailPlayerRef({ name: null, profileId: PROFILE_AME.toUpperCase() }), {
      name: null,
      profileId: PROFILE_AME
    });
    assert.equal(mapDetailTeamRef({ logoUrl: "x" }), null);
  });
});

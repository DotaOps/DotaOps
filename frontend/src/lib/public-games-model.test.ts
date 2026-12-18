import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  formatGamePatch,
  formatGameStart,
  gameStageText,
  groupPublicGamesBySeries,
  teamGameLinks,
  mapPublicGamesPage,
  publicGamePath,
  publicGameRow,
  publicGamesPlayerName,
  type PublicGameListItem
} from "./public-games-model.ts";

const SERIES = "5D2F1A9C-0B3E-4C7D-8E6F-1A2B3C4D5E6F";
const PLAYER = "9B8A7C6D-5E4F-4321-8765-43210FEDCBA9";

function hero(dotaHeroId: number, name: string) {
  return { dotaHeroId, iconUrl: `https://cdn.example/${dotaHeroId}.png`, id: `hero-${dotaHeroId}`, imageUrl: null, name, slug: null };
}

/** A game as the API sends it (docs/reference/public-analytics-api.md §11). */
function apiGame(overrides: Record<string, unknown> = {}) {
  return {
    dire: { players: [], score: 22, team: {} },
    dotaMatchId: "8412345678",
    durationSeconds: 2345,
    gameNumber: 2,
    parsed: true,
    patch: { id: 60, name: "7.41" },
    radiant: {
      players: [
        { hero: hero(2, "Axe"), player: null, slot: 1 },
        { hero: hero(1, "Anti-Mage"), player: { name: " Ame ", profileId: PLAYER }, slot: 0 }
      ],
      score: 31,
      team: { id: "TEAM-A", logoUrl: "https://cdn.example/falcons.png", name: "Team Falcons", slug: "team-falcons", tag: "FLCN" }
    },
    series: { bestOf: 5, id: SERIES, roundName: "Grand final", roundNumber: 5, seriesNumber: 1, stageName: "playoffs" },
    startedAt: "2026-09-14T15:02:11Z",
    tournament: { id: "T-1", slug: "ti-2026", title: "The International 2026" },
    winnerSide: "RADIANT",
    ...overrides
  };
}

function mapOne(overrides: Record<string, unknown> = {}): PublicGameListItem {
  const [item] = mapPublicGamesPage({ items: [apiGame(overrides)] }, 25).items;
  assert.ok(item);
  return item;
}

describe("mapPublicGamesPage", () => {
  it("maps the documented response", () => {
    const result = mapPublicGamesPage(
      {
        items: [apiGame()],
        page: { hasNext: true, hasPrevious: false, page: 0, size: 25, totalElements: 905, totalPages: 37 }
      },
      25
    );
    const [game] = result.items;

    assert.deepEqual(result.page, { hasNext: true, hasPrevious: false, page: 0, size: 25, totalElements: 905, totalPages: 37 });
    assert.equal(game.dotaMatchId, "8412345678");
    assert.equal(game.winnerSide, "RADIANT");
    assert.equal(game.series?.id, SERIES.toLowerCase());
    assert.equal(game.radiant.team?.id, "team-a");
    // An empty team object is no team.
    assert.equal(game.dire.team, null);
    // Players are ordered by slot; names are trimmed and ids lower-cased.
    assert.deepEqual(
      game.radiant.players.map((player) => player.slot),
      [0, 1]
    );
    assert.deepEqual(game.radiant.players[0].player, { name: "Ame", profileId: PLAYER.toLowerCase() });
    assert.equal(game.radiant.players[1].player, null);
  });

  it("leaves out games without a valid Dota match id, which have no page", () => {
    const result = mapPublicGamesPage(
      { items: [apiGame({ dotaMatchId: "84a1" }), apiGame({ dotaMatchId: null }), apiGame({ dotaMatchId: 8412345679 })] },
      25
    );

    assert.deepEqual(
      result.items.map((item) => item.dotaMatchId),
      ["8412345679"]
    );
  });

  it("keeps missing values as null and fills a missing page from the items", () => {
    const game = mapOne({
      durationSeconds: null,
      gameNumber: null,
      parsed: undefined,
      patch: { id: null, name: null },
      radiant: { players: [{ hero: null, player: null, slot: 3 }], score: null, team: null },
      winnerSide: "nobody"
    });

    assert.equal(game.durationSeconds, null);
    assert.equal(game.parsed, false);
    assert.equal(game.patch, null);
    assert.equal(game.winnerSide, null);
    assert.equal(game.radiant.team, null);
    assert.equal(game.radiant.players[0].hero, null);

    assert.deepEqual(mapPublicGamesPage({ items: [] }, 50).page, {
      hasNext: false,
      hasPrevious: false,
      page: 0,
      size: 50,
      totalElements: 0,
      totalPages: 0
    });
  });

  it("rejects a response without items", () => {
    assert.throws(() => mapPublicGamesPage({ games: [] }, 25));
    assert.throws(() => mapPublicGamesPage(null, 25));
  });
});

describe("publicGameRow", () => {
  it("shows what the list needs", () => {
    const row = publicGameRow(mapOne());

    assert.equal(row.href, "/stats/matches/8412345678");
    assert.equal(row.date, "2026-09-14");
    assert.equal(row.time, "15:02");
    assert.equal(row.tournamentTitle, "The International 2026");
    assert.equal(row.stageText, "Playoffs · Grand final · Game 2 · Bo5");
    assert.equal(row.scoreText, "31 : 22");
    assert.equal(row.duration, "39:05");
    assert.equal(row.patch, "7.41");
    assert.equal(row.parsed, true);
    assert.equal(row.radiant.isWinner, true);
    assert.equal(row.dire.isWinner, false);
    assert.equal(row.radiant.name, "Team Falcons");
    assert.equal(row.dire.name, null);
    assert.deepEqual(
      row.radiant.heroes.map((entry) => entry.title),
      ["Anti-Mage · Ame", "Axe · Unlinked player"]
    );
    assert.equal(row.ariaLabel, "Open game 8412345678: Team Falcons 31 : 22 Dire, Team Falcons won, 2026-09-14 15:02 UTC");
  });

  it("links a team name to its team page with the list's scope, and not a side without a team or slug", () => {
    const item = mapOne();

    assert.equal(item.radiant.team?.slug, "team-falcons");
    assert.equal(publicGameRow(item).radiant.href, "/stats/teams/team-falcons");
    assert.equal(
      publicGameRow(item, { from: "2026-08-01T00:00:00Z", patchId: 60, to: null, tournamentId: "t-1" }).radiant.href,
      "/stats/teams/team-falcons?tournamentId=t-1&patchId=60&from=2026-08-01T00%3A00%3A00Z"
    );
    // The Dire side of the fixture has no team; a team without a slug (older backend) has no page either.
    assert.equal(publicGameRow(item).dire.href, null);
    assert.equal(
      publicGameRow(mapOne({ dire: { players: [], score: 1, team: { id: "TEAM-B", name: "Team B" } } })).dire.href,
      null
    );
  });

  it("shows dashes for missing values, never 0", () => {
    const row = publicGameRow(
      mapOne({ dire: { players: [], score: null, team: null }, durationSeconds: null, patch: null, startedAt: null })
    );

    assert.equal(row.scoreText, "31 : —");
    assert.equal(row.duration, "—");
    assert.equal(row.patch, "—");
    assert.equal(row.date, null);
    assert.equal(publicGameRow(mapOne({ dire: { score: null }, radiant: { score: null } })).scoreText, "—");
  });

  it("names a patch without a catalog row by its id", () => {
    assert.equal(formatGamePatch({ id: 58, name: null }), "id 58");
    assert.equal(formatGamePatch({ id: 0, name: null }), "id 0");
    assert.equal(formatGamePatch(null), "—");
  });

  it("reads start times as UTC and rejects garbage", () => {
    assert.deepEqual(formatGameStart("2026-09-14T23:30:00-02:00"), { date: "2026-09-15", time: "01:30" });
    assert.equal(formatGameStart("soon"), null);
    assert.equal(formatGameStart(null), null);
  });

  it("leaves the default stage out and shows only Bo1 for a single game", () => {
    const series = { bestOf: 1, id: null, roundName: null, roundNumber: 2, seriesNumber: null, stageName: "main" };

    assert.equal(gameStageText({ gameNumber: 1, series }), "Round 2 · Bo1");
    assert.equal(gameStageText({ gameNumber: 3, series: { ...series, bestOf: 3, stageName: "group_stage" } }), "Group stage · Round 2 · Game 3 · Bo3");
    assert.equal(gameStageText({ gameNumber: null, series: null }), "");
  });

  it("builds the game page path", () => {
    assert.equal(publicGamePath("123"), "/stats/matches/123");
  });
});

describe("publicGamesPlayerName", () => {
  it("finds the player's public name in the loaded games", () => {
    const games = [mapOne()];

    assert.equal(publicGamesPlayerName(games, PLAYER), "Ame");
    assert.equal(publicGamesPlayerName(games, PLAYER.toLowerCase()), "Ame");
    assert.equal(publicGamesPlayerName(games, "00000000-0000-0000-0000-000000000000"), null);
    assert.equal(publicGamesPlayerName(games, null), null);
    assert.equal(publicGamesPlayerName([], PLAYER), null);
  });
});

describe("teamGameLinks", () => {
  it("uses the opposite side and actual slugs, without making links for missing destinations", () => {
    const item = mapOne({
      dire: { team: { id: "team-b", slug: "liquid" }, players: [{ hero: { ...hero(7, "Razor"), slug: "razor" } }] }
    });
    const links = teamGameLinks([item], "TEAM-B");
    assert.equal(links.opponents.get(SERIES.toLowerCase()), "/stats/teams/team-falcons");
    assert.equal(links.heroes.get("hero-7"), "/stats/heroes/razor");
    assert.equal(links.heroes.has("hero-2"), false);
    assert.equal(links.tournaments.get("t-1"), "/turnirji/ti-2026");
    assert.equal(teamGameLinks([item], "team-a").opponents.get(SERIES.toLowerCase()), "/stats/teams/liquid");
    assert.equal(teamGameLinks([item], "unknown").opponents.size, 0);
    assert.equal(teamGameLinks([], "team-a").series.size, 0);
  });
});

describe("groupPublicGamesBySeries", () => {
  it("lists each series' games in game order with the winner in the title", () => {
    const games = [
      mapOne({ dotaMatchId: "300", gameNumber: 3, winnerSide: "DIRE", dire: { players: [], score: 30, team: { id: "B", name: "Team Liquid" } } }),
      mapOne({ dotaMatchId: "100", gameNumber: 1 }),
      mapOne({ dotaMatchId: "200", gameNumber: 2, winnerSide: "DIRE" }),
      mapOne({ dotaMatchId: "100", gameNumber: 1 }),
      mapOne({ dotaMatchId: "400", series: null })
    ];
    const bySeries = groupPublicGamesBySeries(games);
    const links = bySeries.get(SERIES.toLowerCase());

    assert.equal(bySeries.size, 1);
    assert.deepEqual(
      links?.map((link) => [link.label, link.href, link.winnerSide]),
      [
        ["G1", "/stats/matches/100", "RADIANT"],
        ["G2", "/stats/matches/200", "DIRE"],
        ["G3", "/stats/matches/300", "DIRE"]
      ]
    );
    assert.deepEqual(
      links?.map((link) => link.title),
      ["Game 1: Team Falcons won (Radiant)", "Game 2: Dire won", "Game 3: Team Liquid won (Dire)"]
    );
  });

  it("orders games without a number after the others, by start time", () => {
    const games = [
      mapOne({ dotaMatchId: "20", gameNumber: null, startedAt: "2026-09-14T17:00:00Z" }),
      mapOne({ dotaMatchId: "10", gameNumber: null, startedAt: "2026-09-14T16:00:00Z" }),
      mapOne({ dotaMatchId: "5", gameNumber: 1, winnerSide: null })
    ];
    const links = groupPublicGamesBySeries(games).get(SERIES.toLowerCase()) ?? [];

    assert.deepEqual(
      links.map((link) => `${link.label}:${link.dotaMatchId}`),
      ["G1:5", "G2:10", "G3:20"]
    );
    assert.equal(links[0].title, "Game 1");
  });
});

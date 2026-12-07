import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { HeroStatsRow } from "@/lib/public-stats-data";

import { dealRows, heroTiles, wallRows } from "./homepage-mosaic.ts";

function hero(patch: Partial<HeroStatsRow> = {}): HeroStatsRow {
  return {
    avgAssists: null,
    avgDeaths: null,
    avgDenies: null,
    avgGpm: null,
    avgHealing: null,
    avgHeroDamage: null,
    avgKills: null,
    avgLastHits: null,
    avgLevel: null,
    avgNetWorth: null,
    avgTowerDamage: null,
    avgXpm: null,
    banRate: null,
    bans: null,
    contestRate: null,
    direGames: null,
    direWinRate: null,
    dotaHeroId: 123,
    games: 404,
    heroId: "8b564f46-8baa-40f4-84b7-c0b06582cd0b",
    iconUrl: "https://cdn.example/icons/hoodwink.png",
    imageUrl: "https://cdn.example/hoodwink.png",
    kda: null,
    losses: 220,
    name: "Hoodwink",
    pickRate: 44.64,
    radiantGames: null,
    radiantWinRate: null,
    slug: "hoodwink",
    winRate: 45.54,
    wins: 184,
    ...patch
  };
}

describe("heroTiles", () => {
  it("shows the portrait, the hero page and the game count as /stats formats it", () => {
    assert.deepEqual(heroTiles([hero({ games: 1404 })]), [
      {
        games: "1,404 games",
        href: "/stats/heroes/hoodwink",
        imageUrl: "https://cdn.example/hoodwink.png",
        key: "8b564f46-8baa-40f4-84b7-c0b06582cd0b",
        name: "Hoodwink"
      }
    ]);
  });

  it("falls back to the icon, and leaves out a hero with no picture at all", () => {
    const tiles = heroTiles([
      hero({ heroId: "a", imageUrl: null }),
      hero({ heroId: "b", iconUrl: null, imageUrl: null }),
      hero({ heroId: "c" })
    ]);

    assert.deepEqual(
      tiles.map((tile) => [tile.key, tile.imageUrl]),
      [
        ["a", "https://cdn.example/icons/hoodwink.png"],
        ["c", "https://cdn.example/hoodwink.png"]
      ]
    );
  });

  it("keeps a hero without a slug, a name or a count, but links and counts nothing", () => {
    const [tile] = heroTiles([hero({ games: null, name: null, slug: null })]);

    assert.equal(tile.href, null);
    assert.equal(tile.games, null);
    assert.equal(tile.name, "Unknown hero");
  });

  it("writes one game in the singular", () => {
    assert.equal(heroTiles([hero({ games: 1 })])[0].games, "1 game");
  });
});

describe("dealRows", () => {
  const tiles = Array.from({ length: 11 }, (_, index) => index);

  it("deals the tiles into equal rows, so each row starts with the first of the list", () => {
    assert.deepEqual(dealRows(tiles, 3, 2), [
      [0, 3, 6],
      [1, 4, 7],
      [2, 5, 8]
    ]);
  });

  it("takes fewer rows when the row limit would leave them too short", () => {
    assert.deepEqual(dealRows(tiles, 5, 4), [
      [0, 2, 4, 6, 8],
      [1, 3, 5, 7, 9]
    ]);
  });

  it("keeps the single short row when there are fewer tiles than a row needs", () => {
    assert.deepEqual(dealRows([1, 2, 3], 5, 8), [[1, 2, 3]]);
  });

  it("is empty without tiles", () => {
    assert.deepEqual(dealRows([], 5, 8), []);
  });
});

describe("wallRows", () => {
  it("starts each row further along the list and wraps around", () => {
    assert.deepEqual(wallRows([0, 1, 2, 3, 4], 3, 4, 2), [
      [0, 1, 2, 3],
      [2, 3, 4, 0],
      [4, 0, 1, 2]
    ]);
  });

  it("is empty when a row would have to repeat a picture", () => {
    assert.deepEqual(wallRows([0, 1, 2], 3, 4, 2), []);
  });
});

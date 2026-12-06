import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { mergeRosterHeroes } from "./team-roster-heroes.ts";

describe("roster member's most played heroes", () => {
  it("reads the hero's name, Dota id and icon instead of the internal id", () => {
    const [hero] = mergeRosterHeroes([
      {
        dotaHeroId: 14,
        gamesPlayed: 4,
        heroId: "7bce0fea-c893-4ae6-aa7a-270c2b06c390",
        iconUrl: "https://cdn.example.test/pudge_icon.png",
        localizedName: "Pudge",
        name: "npc_dota_hero_pudge",
        winRate: 50,
        wins: 2
      }
    ]);

    assert.deepEqual(hero, {
      dotaHeroId: 14,
      gamesPlayed: 4,
      iconUrl: "https://cdn.example.test/pudge_icon.png",
      key: "dota:14",
      name: "Pudge",
      winRate: 50,
      wins: 2
    });
  });

  it("sums one hero's rows from several tournaments and recomputes the win rate", () => {
    const heroes = mergeRosterHeroes([
      { dotaHeroId: 86, gamesPlayed: 3, heroId: "31185f89", localizedName: "Rubick", winRate: 33.33, wins: 1 },
      { dotaHeroId: 86, gamesPlayed: 3, heroId: "31185f89", localizedName: "Rubick", winRate: 0, wins: 0 },
      { dotaHeroId: 26, gamesPlayed: 4, heroId: "cd7aae83", localizedName: "Lion", winRate: 75, wins: 3 }
    ]);

    assert.deepEqual(
      heroes.map((hero) => [hero.name, hero.gamesPlayed, hero.wins, Math.round(hero.winRate)]),
      [
        ["Rubick", 6, 1, 17],
        ["Lion", 4, 3, 75]
      ]
    );
  });

  it("falls back to the backend id or the name, derives wins from the rate, and drops empty rows", () => {
    const heroes = mergeRosterHeroes([
      { gamesPlayed: 2, heroId: "abc", name: "Axe", winRate: 50 },
      { gamesPlayed: 2, heroId: "abc", name: "Axe", winRate: 100 },
      { gamesPlayed: 1, localizedName: "Lina", wins: 1 },
      { gamesPlayed: 0, localizedName: "Zeus", wins: 0 },
      { gamesPlayed: 3 }
    ]);

    assert.deepEqual(
      heroes.map((hero) => [hero.key, hero.name, hero.gamesPlayed, hero.wins]),
      [
        ["id:abc", "Axe", 4, 3],
        ["name:lina", "Lina", 1, 1]
      ]
    );
  });

  it("is empty for a missing list", () => {
    assert.deepEqual(mergeRosterHeroes(null), []);
  });
});

import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { abilityCounts, defaultBuildSlot, purchaseGroups, skillOrder } from "./public-game-builds.ts";
import { fullGameJson, partialGameJson } from "./public-game-fixtures.ts";
import { mapPublicGame } from "./public-game-parse.ts";

function build() {
  const value = mapPublicGame(fullGameJson()).players[0].build;
  assert.ok(value);
  return value;
}

describe("purchaseGroups", () => {
  it("splits purchases at the horn, in time order, with negative times", () => {
    const groups = purchaseGroups(build());

    assert.deepEqual(
      groups.starting.map((purchase) => purchase.clock),
      ["-1:29", "-0:30"]
    );
    assert.deepEqual(
      groups.later.map((purchase) => purchase.clock),
      ["3:02", "14:05", "15:00", "21:50", "21:50", "25:00"]
    );
    // Purchases in the same second keep their order (the recipe before the finished item).
    assert.equal(groups.later[3].item?.key, "recipe_black_king_bar");
    assert.equal(groups.later[4].item?.name, "Black King Bar");
  });

  it("sorts out-of-order purchases and puts unknown times last", () => {
    const groups = purchaseGroups({
      purchases: [
        { item: null, timeSeconds: null },
        { item: null, timeSeconds: 600 },
        { item: null, timeSeconds: 120 }
      ],
      skillOrder: []
    });

    assert.deepEqual(
      groups.later.map((purchase) => purchase.clock),
      ["2:00", "10:00", "—"]
    );
    assert.deepEqual(groups.starting, []);
  });
});

describe("skillOrder", () => {
  it("lists levels in order and marks talents", () => {
    const skills = skillOrder(build());

    assert.deepEqual(
      skills.map((skill) => skill.level),
      [1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11]
    );
    assert.equal(skills[9].isTalent, true);
    assert.equal(skills[0].isTalent, false);
    // An unknown ability is not a talent unless the catalog says so.
    assert.equal(skills[10].isTalent, false);
    assert.equal(skills[10].ability?.name, null);
  });

  it("fills in missing levels after the previous one", () => {
    const skills = skillOrder({
      purchases: [],
      skillOrder: [
        { ability: null, level: 1 },
        { ability: null, level: 2 },
        { ability: null, level: null }
      ]
    });

    assert.deepEqual(
      skills.map((skill) => skill.level),
      [1, 2, 3]
    );
  });

  it("counts the points in each ability, talents left out", () => {
    const counts = abilityCounts(skillOrder(build()));

    assert.deepEqual(
      counts.map((entry) => [entry.ability?.name ?? null, entry.count]),
      [
        ["Mana Break", 4],
        ["Blink", 3],
        ["Counterspell", 1],
        ["Mana Void", 1],
        [null, 1]
      ]
    );
  });
});

describe("builds in a PARTIAL game", () => {
  it("has no build for any player", () => {
    const game = mapPublicGame(partialGameJson());
    assert.ok(game.players.every((player) => player.build === null));
    assert.equal(defaultBuildSlot(game.players), 0);
  });

  it("has no default slot without players", () => {
    assert.equal(defaultBuildSlot([]), null);
  });
});

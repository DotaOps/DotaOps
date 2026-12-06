import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { fullGameJson } from "./public-game-fixtures.ts";
import { mapPublicGame } from "./public-game-parse.ts";
import { itemSlots, playerBySlot, playersOfSide, sideTotals, sideWon } from "./public-game-scoreboard.ts";

describe("playersOfSide", () => {
  it("splits the players by side, by slot", () => {
    const game = mapPublicGame(fullGameJson());

    assert.deepEqual(
      playersOfSide(game.players, "RADIANT").map((player) => player.slot),
      [0, 1, 2, 3, 4]
    );
    assert.deepEqual(
      playersOfSide(game.players, "DIRE").map((player) => player.slot),
      [128, 129, 130, 131, 132]
    );
  });
});

describe("sideTotals", () => {
  it("sums each value over the side", () => {
    const game = mapPublicGame(fullGameJson());
    const totals = sideTotals(playersOfSide(game.players, "RADIANT"));

    assert.equal(totals.kills, 12 + 9 + 4 + 3 + 1);
    assert.equal(totals.deaths, 2 + 4 + 6 + 7 + 5);
    assert.equal(totals.assists, 8 + 14 + 17 + 21 + 19);
    assert.equal(totals.netWorth, 12000 + 13000 + 14000 + 15000 + 16000);
    assert.equal(totals.healing, 4200);
  });

  it("is null when a player's value is missing, never a partial sum or 0", () => {
    const json = fullGameJson();
    (json.players as Array<Record<string, unknown>>)[1].netWorth = null;
    const game = mapPublicGame(json);
    const totals = sideTotals(playersOfSide(game.players, "RADIANT"));

    assert.equal(totals.netWorth, null);
    assert.equal(totals.kills, 29);
  });

  it("is null for a side without players", () => {
    const totals = sideTotals([]);
    assert.equal(totals.kills, null);
  });
});

describe("itemSlots", () => {
  it("lists 6 main, 3 backpack and the neutral slot in order", () => {
    const game = mapPublicGame(fullGameJson());
    const slots = itemSlots(game.players[0].items);

    assert.ok(slots);
    assert.equal(slots.length, 10);
    assert.deepEqual(
      slots.map((slot) => slot.kind),
      ["main", "main", "main", "main", "main", "main", "backpack", "backpack", "backpack", "neutral"]
    );
    assert.equal(slots[0].item?.name, "Battle Fury");
    assert.equal(slots[4].item, null);
    assert.equal(slots[5].item?.id, 9999);
    assert.equal(slots[6].item?.name, "Tango");
    assert.equal(slots[9].item?.name, "Pupil's Gift");
    assert.equal(new Set(slots.map((slot) => slot.slotKey)).size, 10);
  });

  it("is null when the player has no items", () => {
    assert.equal(itemSlots(null), null);
  });
});

describe("sideWon", () => {
  it("follows the winner side", () => {
    const game = mapPublicGame(fullGameJson());

    assert.equal(sideWon(game, "RADIANT"), true);
    assert.equal(sideWon(game, "DIRE"), false);
  });

  it("falls back to the players' outcome, and is null when unknown", () => {
    const game = mapPublicGame(fullGameJson());
    const noWinner = { ...game, winnerSide: null };

    assert.equal(sideWon(noWinner, "RADIANT"), true);
    assert.equal(
      sideWon({ players: game.players.map((player) => ({ ...player, won: null })), winnerSide: null }, "DIRE"),
      null
    );
  });
});

describe("playerBySlot", () => {
  it("finds a player or returns null", () => {
    const game = mapPublicGame(fullGameJson());

    assert.equal(playerBySlot(game.players, 129)?.hero?.name, "Ember Spirit");
    assert.equal(playerBySlot(game.players, 77), null);
    assert.equal(playerBySlot(game.players, null), null);
  });
});

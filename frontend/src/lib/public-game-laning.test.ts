import assert from "node:assert/strict";
import { describe, it } from "node:test";

import type { GameLane } from "./public-game-data";
import { fullGameJson, unparsedGameJson } from "./public-game-fixtures.ts";
import { firstBlood, laneCards, laneOfPlayer, laneVerdictView, unlanedPlayers } from "./public-game-laning.ts";
import { mapPublicGame } from "./public-game-parse.ts";

function lane(patch: Partial<GameLane>): GameLane {
  return {
    direGold10: 3000,
    direSlots: [129],
    direXp10: 3000,
    goldDiff10: 0,
    lane: "MID",
    radiantGold10: 3000,
    radiantSlots: [1],
    radiantXp10: 3000,
    verdict: "EVEN",
    xpDiff10: 0,
    ...patch
  };
}

describe("laneVerdictView", () => {
  it("shows the API's verdict", () => {
    assert.deepEqual(laneVerdictView(lane({ verdict: "RADIANT" })), { label: "Radiant won", reason: null, tone: "radiant" });
    assert.deepEqual(laneVerdictView(lane({ verdict: "DIRE" })), { label: "Dire won", reason: null, tone: "dire" });
    assert.deepEqual(laneVerdictView(lane({ verdict: "EVEN" })), { label: "Even", reason: null, tone: "even" });
  });

  it("explains a missing verdict", () => {
    assert.equal(
      laneVerdictView(lane({ radiantSlots: [0, 4], verdict: null })).reason,
      "Uneven lane: 2 against 1."
    );
    assert.equal(laneVerdictView(lane({ direSlots: [], verdict: null })).reason, "Only Radiant played this lane.");
    assert.equal(laneVerdictView(lane({ radiantSlots: [], verdict: null })).reason, "Only Dire played this lane.");
    assert.equal(laneVerdictView(lane({ goldDiff10: null, verdict: null })).reason, "Gold at minute 10 is missing.");
    assert.equal(laneVerdictView(lane({ verdict: null })).label, "No verdict");
  });
});

describe("lane cards", () => {
  it("lists the lanes top, mid, bot with the heroes of each side", () => {
    const game = mapPublicGame(fullGameJson());
    assert.ok(game.laning);
    const cards = laneCards(game.laning, game.players);

    assert.deepEqual(
      cards.map((card) => card.title),
      ["Top lane", "Middle lane", "Bottom lane"]
    );
    assert.deepEqual(
      cards[0].dire.map((player) => player.hero?.name),
      ["Juggernaut", "Lion"]
    );
    assert.equal(cards[1].verdict.label, "Dire won");
    assert.equal(cards[2].verdict.reason, "Uneven lane: 2 against 1.");
  });

  it("lists junglers and roamers apart", () => {
    const game = mapPublicGame(fullGameJson());
    assert.ok(game.laning);
    const unlaned = unlanedPlayers(game.laning, game.players);

    assert.deepEqual(unlaned.radiant, []);
    assert.deepEqual(
      unlaned.dire.map((player) => player.hero?.name),
      ["Pudge"]
    );
  });

  it("finds a player's lane", () => {
    const game = mapPublicGame(fullGameJson());
    assert.ok(game.laning);

    assert.equal(laneOfPlayer(game.laning, 0), "BOT");
    assert.equal(laneOfPlayer(game.laning, 132), "TOP");
    assert.equal(laneOfPlayer(game.laning, 131), null);
  });
});

describe("firstBlood", () => {
  it("takes the time from the game and the player from the objective", () => {
    const game = mapPublicGame(fullGameJson());
    const view = firstBlood(game, game.objectives);

    assert.equal(view.seconds, 83);
    assert.equal(view.player?.hero?.name, "Invoker");
    assert.equal(view.sideText, "Radiant");
  });

  it("is empty for an unparsed game", () => {
    const json = unparsedGameJson();
    json.objectives = [];
    const game = mapPublicGame(json);
    const view = firstBlood(game, game.objectives);

    assert.deepEqual(view, { player: null, seconds: null, sideText: null });
  });
});

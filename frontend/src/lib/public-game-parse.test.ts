import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { fullGameJson, partialGameJson, unparsedGameJson } from "./public-game-fixtures.ts";
import { isValidDotaMatchId, mapPublicGame } from "./public-game-parse.ts";

describe("isValidDotaMatchId", () => {
  it("accepts 1 to 20 digits only", () => {
    assert.equal(isValidDotaMatchId("8412345678"), true);
    assert.equal(isValidDotaMatchId("1"), true);
    assert.equal(isValidDotaMatchId("1".repeat(20)), true);
    assert.equal(isValidDotaMatchId("1".repeat(21)), false);
    assert.equal(isValidDotaMatchId(""), false);
    assert.equal(isValidDotaMatchId("84a"), false);
    assert.equal(isValidDotaMatchId("-1"), false);
    assert.equal(isValidDotaMatchId("1 2"), false);
  });
});

describe("mapPublicGame", () => {
  it("maps a FULL game", () => {
    const game = mapPublicGame(fullGameJson());

    assert.equal(game.dotaMatchId, "8412345678");
    assert.equal(game.state, "FULL");
    assert.equal(game.parsed, true);
    assert.equal(game.players.length, 10);
    assert.deepEqual(
      game.players.map((player) => player.slot),
      [0, 1, 2, 3, 4, 128, 129, 130, 131, 132]
    );
    assert.equal(game.radiant.team?.name, "Team Radiant");
    assert.equal(game.dire.score, 29);
    assert.equal(game.winnerSide, "RADIANT");
    assert.deepEqual(game.patch, { id: 60, name: "7.41" });
    assert.equal(game.series?.games.length, 3);
    assert.equal(game.series?.games[2].dotaMatchId, null);
    assert.equal(game.series?.games[1].current, true);
    assert.equal(game.timeline?.radiantGoldAdv.length, 41);
    assert.equal(game.timeline?.kills.length, 7);
    assert.equal(game.laning?.lanes.length, 3);
    assert.deepEqual(game.laning?.unlaned, [131]);
  });

  it("keeps an unlinked player as player null", () => {
    const game = mapPublicGame(fullGameJson());
    const unlinked = game.players.find((player) => player.slot === 132);

    assert.equal(unlinked?.player, null);
    assert.equal(unlinked?.hero?.name, "Lion");
  });

  it("keeps exactly 6 main and 3 backpack slots, and unknown items with their id", () => {
    const game = mapPublicGame(fullGameJson());
    const items = game.players[0].items;

    assert.ok(items);
    assert.equal(items.main.length, 6);
    assert.equal(items.backpack.length, 3);
    assert.equal(items.main[4], null);
    assert.deepEqual(items.main[5], { cost: null, id: 9999, imageUrl: null, key: null, name: null });
    assert.equal(items.neutral?.name, "Pupil's Gift");
  });

  it("pads short and drops long item lists, and treats id 0 as an empty slot", () => {
    const json = fullGameJson();
    const players = json.players as Array<Record<string, unknown>>;
    players[0].items = {
      backpack: [{ cost: null, id: 0, imageUrl: null, key: null, name: null }],
      main: [null, null, null, null, null, null, { cost: 1, id: 1, imageUrl: null, key: "blink", name: "Blink Dagger" }]
    };

    const items = mapPublicGame(json).players[0].items;

    assert.ok(items);
    assert.equal(items.main.length, 6);
    assert.deepEqual(items.backpack, [null, null, null]);
    assert.equal(items.neutral, null);
  });

  it("orders the draft by order and keeps an unknown hero as hero null", () => {
    const json = fullGameJson();
    (json.draft as unknown[]).reverse();
    const game = mapPublicGame(json);

    assert.deepEqual(
      game.draft.map((entry) => entry.order),
      [0, 1, 7, 8, 9]
    );
    assert.equal(game.draft[1].hero, null);
    assert.equal(game.draft[1].dotaHeroId, 3);
  });

  it("maps a PARTIAL game: no timeline, no builds, no kills and deaths at 10", () => {
    const game = mapPublicGame(partialGameJson());

    assert.equal(game.state, "PARTIAL");
    assert.equal(game.timeline, null);
    assert.ok(game.players.every((player) => player.build === null));
    assert.ok(game.players.every((player) => player.laning?.kills10 === null && player.laning?.deaths10 === null));
    // Parsed V39 values stay.
    assert.equal(game.players[0].laning?.gold10, 3000);
    assert.ok(game.laning);
  });

  it("maps an unparsed game: no laning, empty draft, null advanced values (never 0)", () => {
    const game = mapPublicGame(unparsedGameJson());

    assert.equal(game.parsed, false);
    assert.equal(game.laning, null);
    assert.deepEqual(game.draft, []);
    assert.equal(game.players[0].position, null);
    assert.equal(game.players[0].vision?.observersPlaced, null);
    assert.equal(game.players[0].laning?.gold10, null);
    // Basic stats are still there.
    assert.equal(game.players[0].kills, 12);
  });

  it("turns values of the wrong type into null, not 0", () => {
    const json = fullGameJson();
    const players = json.players as Array<Record<string, unknown>>;
    players[0].kills = "many";
    players[0].netWorth = undefined;
    players[0].gpm = "512";
    const game = mapPublicGame(json);

    assert.equal(game.players[0].kills, null);
    assert.equal(game.players[0].netWorth, null);
    assert.equal(game.players[0].gpm, 512);
  });

  it("treats a curve with one bad entry as no curve", () => {
    const json = fullGameJson();
    (json.timeline as Record<string, unknown>).radiantXpAdv = [0, 100, null, 300];
    const game = mapPublicGame(json);

    assert.deepEqual(game.timeline?.radiantXpAdv, []);
    assert.equal(game.timeline?.radiantGoldAdv.length, 41);
  });

  it("maps the win probability line", () => {
    const line = mapPublicGame(fullGameJson()).timeline?.winProbability;

    assert.ok(line);
    assert.equal(line.modelVersion, "wp-2026-1");
    assert.equal(line.radiant.length, 41);
    assert.equal(line.radiant[0], 50.75);
    assert.equal(line.radiant[40], 99.15);
  });

  it("has no win probability when it is null or missing (a backend before phase 5)", () => {
    const empty = fullGameJson();
    (empty.timeline as Record<string, unknown>).winProbability = null;
    const missing = fullGameJson();
    delete (missing.timeline as Record<string, unknown>).winProbability;

    assert.equal(mapPublicGame(empty).timeline?.winProbability, null);
    assert.equal(mapPublicGame(missing).timeline?.winProbability, null);
    // The rest of the timeline is unaffected.
    assert.equal(mapPublicGame(missing).timeline?.radiantGoldAdv.length, 41);
  });

  it("turns bad win probability entries into gaps: not numbers, out of 0 to 100", () => {
    const json = fullGameJson();
    (json.timeline as Record<string, unknown>).winProbability = {
      modelVersion: "wp-2026-1",
      radiant: [50.62, null, "48.9", "many", -0.5, 100.01, Number.NaN, 0, 100, true, { value: 3 }]
    };
    const line = mapPublicGame(json).timeline?.winProbability;

    assert.deepEqual(line?.radiant, [50.62, null, 48.9, null, null, null, null, 0, 100, null, null]);
  });

  it("has no win probability when the object is malformed", () => {
    const cases: unknown[] = [
      "wp-2026-1",
      [50, 51],
      { modelVersion: "wp-2026-1" },
      { modelVersion: "wp-2026-1", radiant: "50,51" },
      { modelVersion: "wp-2026-1", radiant: [] },
      { modelVersion: "wp-2026-1", radiant: [null, "x", 140] },
      { radiant: [50, 51] },
      { modelVersion: "  ", radiant: [50, 51] },
      { modelVersion: 1, radiant: [50, 51] }
    ];

    for (const value of cases) {
      const json = fullGameJson();
      (json.timeline as Record<string, unknown>).winProbability = value;
      assert.equal(mapPublicGame(json).timeline?.winProbability, null, JSON.stringify(value));
    }
  });

  it("derives the side from the slot when the field is missing, and drops rows without a slot", () => {
    const json = fullGameJson();
    const players = json.players as Array<Record<string, unknown>>;
    delete players[6].side;
    delete players[7].slot;
    const game = mapPublicGame(json);

    assert.equal(game.players.length, 9);
    assert.equal(game.players.find((player) => player.slot === 129)?.side, "DIRE");
  });

  it("accepts a numeric match id and an empty team object", () => {
    const json = fullGameJson();
    json.dotaMatchId = 8412345678;
    (json.dire as Record<string, unknown>).team = {};
    const game = mapPublicGame(json);

    assert.equal(game.dotaMatchId, "8412345678");
    assert.equal(game.dire.team, null);
  });

  it("reads isPick, isTalent and isRoaming also without the is prefix", () => {
    const json = fullGameJson();
    const draft = json.draft as Array<Record<string, unknown>>;
    draft[2] = { ...draft[2], isPick: undefined, pick: true };
    draft[0] = { ...draft[0], isPick: undefined, pick: false };
    const players = json.players as Array<Record<string, unknown>>;
    players[8] = { ...players[8], isRoaming: undefined, roaming: true };
    const build = players[0].build as { skillOrder: Array<{ ability: Record<string, unknown> }> };
    build.skillOrder[9].ability = { ...build.skillOrder[9].ability, isTalent: undefined, talent: true };
    const game = mapPublicGame(json);

    assert.equal(game.draft[0].isPick, false);
    assert.equal(game.draft[2].isPick, true);
    assert.equal(game.players[8].isRoaming, true);
    assert.equal(game.players[0].build?.skillOrder[9].ability?.isTalent, true);
  });

  it("drops draft rows without a pick flag", () => {
    const json = fullGameJson();
    (json.draft as Array<Record<string, unknown>>)[1].isPick = "yes";
    assert.equal(mapPublicGame(json).draft.length, 4);
  });

  it("falls back to the data for an unknown state", () => {
    const full = fullGameJson();
    full.state = "SOMETHING";
    const partial = partialGameJson();
    partial.state = undefined;

    assert.equal(mapPublicGame(full).state, "FULL");
    assert.equal(mapPublicGame(partial).state, "PARTIAL");
  });

  it("rejects a response that is not a game", () => {
    assert.throws(() => mapPublicGame(null));
    assert.throws(() => mapPublicGame([]));
    assert.throws(() => mapPublicGame({ players: [] }));
  });
});

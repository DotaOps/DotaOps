import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  EMPTY_MANUAL_PLAYER,
  manualPlayerCreatePayload,
  manualPlayerInputFrom,
  manualPlayerPatch,
  validateManualPlayer
} from "./team-manual-players.ts";

const player = { displayName: "Ana Novak", nickname: "Ana", note: null };

describe("validateManualPlayer", () => {
  it("needs a name and keeps the backend's limits", () => {
    assert.deepEqual(validateManualPlayer(EMPTY_MANUAL_PLAYER), { displayName: "Enter the player's name." });
    assert.deepEqual(validateManualPlayer({ displayName: "  Ana ", nickname: "", note: "" }), {});

    const errors = validateManualPlayer({ displayName: "x".repeat(81), nickname: "y".repeat(81), note: "z".repeat(501) });
    assert.match(errors.displayName ?? "", /80/);
    assert.match(errors.nickname ?? "", /80/);
    assert.match(errors.note ?? "", /500/);
  });
});

describe("manualPlayerCreatePayload", () => {
  it("trims and sends empty optional fields as null", () => {
    assert.deepEqual(manualPlayerCreatePayload({ displayName: " Ana ", nickname: " ", note: " subs " }), {
      displayName: "Ana",
      nickname: null,
      note: "subs"
    });
  });
});

describe("manualPlayerPatch", () => {
  it("persists a manual player’s position and only sends changes", () => {
    const input = { ...manualPlayerInputFrom(player), role: "hard_support" as const };
    assert.equal(manualPlayerCreatePayload(input).role, "hard_support");
    assert.deepEqual(manualPlayerPatch(player, input), { role: "hard_support" });
    assert.deepEqual(manualPlayerPatch({ ...player, role: "hard_support" }, input), {});
  });

  it("is empty when nothing changed", () => {
    assert.deepEqual(manualPlayerPatch(player, manualPlayerInputFrom(player)), {});
    assert.deepEqual(manualPlayerPatch(player, { displayName: " Ana Novak ", nickname: "Ana ", note: "  " }), {});
  });

  it("sends only changed fields, and null to clear one", () => {
    assert.deepEqual(manualPlayerPatch(player, { displayName: "Ana Novak", nickname: "", note: "Weekends" }), {
      nickname: null,
      note: "Weekends"
    });
    assert.deepEqual(manualPlayerPatch(player, { displayName: "Ana K.", nickname: "Ana", note: "" }), {
      displayName: "Ana K."
    });
  });
});

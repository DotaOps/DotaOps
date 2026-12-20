import assert from "node:assert/strict";
import test from "node:test";

import { getDraftSupportedHeroIds, predictDraft } from "./draft-prediction.ts";

const radiant = [1, 2, 3, 4, 5];
const dire = [6, 7, 8, 9, 10];

test("estimates complete drafts made up of heroes from the current model", () => {
  const result = predictDraft({ teamAHeroIds: radiant, teamBHeroIds: dire });

  assert.ok(result.teamAWinProbability > 0 && result.teamAWinProbability < 1);
  assert.equal(result.teamAWinProbability + result.teamBWinProbability, 1);
});

test("the same lineup has the same chance viewed from either side", () => {
  const first = predictDraft({ teamAHeroIds: radiant, teamBHeroIds: dire, teamASide: "radiant" });
  const second = predictDraft({ teamAHeroIds: dire, teamBHeroIds: radiant, teamASide: "dire" });

  assert.ok(Math.abs(first.teamAWinProbability - second.teamBWinProbability) < 1e-12);
  assert.ok(Math.abs(first.teamBWinProbability - second.teamAWinProbability) < 1e-12);
});

test("rejects a hero outside the model instead of assigning the unknown feature", () => {
  const unsupportedId = 999_999;
  assert.equal(getDraftSupportedHeroIds().has(unsupportedId), false);
  const input = {
    teamAHeroIds: radiant,
    teamBHeroIds: [...dire.slice(1), unsupportedId]
  };

  assert.throws(() => predictDraft(input), /does not support hero IDs 999999/);
});

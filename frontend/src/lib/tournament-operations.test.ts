import assert from "node:assert/strict";
import test from "node:test";

import { bracketByes, finalScores, seriesWinner } from "./tournament-operations.ts";

test("odd, even and full brackets have the right number of automatic advances", () => {
  assert.deepEqual([2, 3, 4, 5, 6, 7, 8, 9, 127, 128].map(bracketByes), [0, 1, 0, 3, 2, 1, 0, 7, 1, 0]);
});

test("score shortcuts cover either winner and never submit a draw", () => {
  assert.deepEqual(finalScores(1), [[1, 0], [0, 1]]);
  assert.deepEqual(finalScores(3), [[2, 0], [2, 1], [1, 2], [0, 2]]);
  for (const bestOf of [1, 3, 5]) {
    for (const [a, b] of finalScores(bestOf)) {
      assert.equal(seriesWinner(bestOf, String(a), String(b)), a > b ? "A" : "B");
    }
  }
  for (const [a, b] of [["", "2"], ["1", "1"], ["2", "2"], ["2", "-1"], ["0.5", "2"], ["3", "0"]]) {
    assert.equal(seriesWinner(3, a, b), null);
  }
  assert.equal(seriesWinner(1, "2", "0"), null);
  assert.equal(seriesWinner(3, "1", "0"), null);
});

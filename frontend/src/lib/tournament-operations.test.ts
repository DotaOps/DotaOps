import assert from "node:assert/strict";
import test from "node:test";

import { bracketByes, finalScores, scheduleIssue, seriesWinner } from "./tournament-operations.ts";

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

test("scheduling allows adjacent windows, ignores disabled check-in and catches reversed dates", () => {
  const start = "2026-12-19T13:00";
  const earlier = "2026-12-19T12:00";
  const later = "2026-12-19T14:00";
  const form = {
    registrationOpensAt: earlier, registrationClosesAt: earlier, checkInEnabled: true,
    checkInOpensAt: earlier, checkInClosesAt: start, startsAt: start, endsAt: ""
  };
  assert.equal(scheduleIssue(form), null);
  assert.equal(scheduleIssue({ ...form, checkInEnabled: false, checkInClosesAt: later }), null);
  assert.match(scheduleIssue({ ...form, endsAt: earlier }) ?? "", /ends before/);
  assert.match(scheduleIssue({ ...form, registrationClosesAt: later }) ?? "", /Close registration/);
  assert.match(scheduleIssue({ ...form, registrationClosesAt: start }) ?? "", /Open check-in/);
  assert.match(scheduleIssue({ ...form, checkInClosesAt: later }) ?? "", /Close check-in/);
});

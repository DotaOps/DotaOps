import assert from "node:assert/strict";
import { it } from "node:test";

import { playingPositions, positionWarning } from "./team-positions.ts";

it("allows distinct playing positions for 1v1, 3v3 and 5v5", () => {
  const roster = playingPositions.map((role) => ({ role }));
  for (const size of [1, 3, 5]) assert.equal(positionWarning(roster.slice(-size)), null);
  assert.equal(positionWarning([{ role: "roamer" }, { role: "hard_support" }]), null);
});

it("requires a position and treats roamer as position four", () => {
  assert.ok(positionWarning([{ role: "roamer" }, { role: "support" }]));
  assert.ok(positionWarning([{ role: "mid" }, { role: "mid" }]));
  for (const role of ["coach", "substitute", null, undefined] as const) {
    assert.ok(positionWarning([{ role }]));
  }
});

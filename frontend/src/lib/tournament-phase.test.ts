import assert from "node:assert/strict";
import test from "node:test";

import { organizerCheckInPhase } from "./tournament-phase.ts";

const tournament = {
  status: "published",
  settings: { checkInEnabled: true },
  checkInOpensAt: "2026-07-14T12:00:00Z",
  checkInClosesAt: "2026-07-14T12:30:00Z"
};
const opens = Date.parse(tournament.checkInOpensAt);
const closes = Date.parse(tournament.checkInClosesAt);

test("the organizer can confirm attendance through both boundaries of the check-in window", () => {
  assert.equal(organizerCheckInPhase(opens - 1, tournament), "upcoming");
  assert.equal(organizerCheckInPhase(opens, tournament), "open");
  assert.equal(organizerCheckInPhase(closes, { ...tournament, status: "registration" }), "open");
  assert.equal(organizerCheckInPhase(closes + 1, tournament), "closed");
});

test("disabled check-in and inactive tournaments offer neither confirmation nor no-show actions", () => {
  for (const now of [opens, closes + 1]) {
    assert.equal(organizerCheckInPhase(now, { ...tournament, settings: { checkInEnabled: false } }), "inactive");
    for (const status of ["draft", "live", "finished", "archived"]) {
      assert.equal(organizerCheckInPhase(now, { ...tournament, status }), "inactive");
    }
  }
});

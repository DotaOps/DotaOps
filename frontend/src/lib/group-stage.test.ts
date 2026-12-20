import assert from "node:assert/strict";
import test from "node:test";

import { distributeTeams, fillGroups, fixtureCount, moveTeam, orderedTeams, stageProblem, swapSeeds } from "./group-stage.ts";

test("group playoffs include a lower decider when at least three teams play", () => {
  for (const [size, matches] of [[2, 1], [3, 3], [4, 5], [5, 7], [8, 13]]) {
    assert.equal(fixtureCount(distributeTeams(Array.from({ length: size }, (_, i) => String(i)), 1), true), matches);
  }
});

test("round robin uses one match per pair with no dummy team in odd fields", () => {
  for (const [size, matches] of [[2, 1], [3, 3], [5, 10], [16, 120], [128, 8128]]) {
    const ids = Array.from({ length: size }, (_, i) => String(i));
    assert.equal(fixtureCount(distributeTeams(ids, 1)), matches);
  }
});

test("seeds are spread evenly, including fields that do not divide into equal groups", () => {
  for (let size = 4; size <= 128; size++) {
    const ids = Array.from({ length: size }, (_, i) => String(i));
    for (let count = 2; count <= Math.floor(size / 2); count++) {
      const plan = distributeTeams(ids, count);
      const sizes = plan.map((group) => group.teamIds.length);
      assert.ok(Math.max(...sizes) - Math.min(...sizes) <= 1);
      assert.deepEqual(plan.map((group) => group.teamIds[0]), ids.slice(0, count));
      assert.equal(stageProblem(plan, ids, 4, 0), null);
    }
  }
});

test("moving, unassigning and restoring a team does not duplicate it or mutate saved groups", () => {
  const ids = ["a", "b", "c", "d", "e"];
  const saved = distributeTeams(ids, 2, ["West", "East"]);
  const moved = moveTeam(saved, "a", 1);
  assert.deepEqual(saved[0].teamIds, ["a", "d", "e"]);
  assert.deepEqual(moved[0].teamIds, ["d", "e"]);
  assert.deepEqual(moved[1], { name: "East", teamIds: ["b", "c", "a"] });
  assert.equal(fixtureCount(moved), 4);
  const removed = moveTeam(moved, "a", -1);
  assert.match(stageProblem(removed, ids, 4, 0)!, /Assign every/);
  assert.equal(stageProblem(moveTeam(removed, "a", 0), ids, 4, 0), null);
});

test("fill assigns new entries without disturbing a scheduled group or a manual placement", () => {
  const groups = [{ name: "A", teamIds: ["a"] }, { name: "B", teamIds: ["b"] }, { name: "C", teamIds: [] }];
  assert.deepEqual(fillGroups(groups, ["c", "d", "e"], [true, false, false]).map((group) => group.teamIds),
    [["a"], ["b", "d"], ["c", "e"]]);
  assert.deepEqual(groups[2].teamIds, []);
});

test("manual and automatic assignments preserve the editor key even during duplicate name edits", () => {
  const groups = [
    { key: "saved-a", name: "Group A", teamIds: ["a", "b"] },
    { key: "draft-1", name: "Group A", teamIds: ["c"] }
  ];
  const moved = moveTeam(groups, "b", 1);
  const filled = fillGroups(moved, ["d"], [false, false]);
  assert.deepEqual(filled.map((group) => group.key), ["saved-a", "draft-1"]);
  assert.deepEqual(filled.map((group) => group.teamIds), [["a", "d"], ["c", "b"]]);
  assert.deepEqual(groups[0].teamIds, ["a", "b"]);
});

test("fixtures need unique group names, complete check-in and at least two teams per group", () => {
  const ids = ["a", "b", "c", "d"];
  const groups = distributeTeams(ids, 2);
  assert.match(stageProblem(groups, ids, 4, 1)!, /attendance/);
  assert.match(stageProblem(groups, ids, 6, 0)!, /at least 6/);
  assert.match(stageProblem(moveTeam(groups, "a", 1), ids, 4, 0)!, /two teams/);
  assert.match(stageProblem(distributeTeams(ids, 2, ["a", " A "]), ids, 4, 0)!, /unique/);
});

test("the seed picker swaps two teams while retaining a complete order", () => {
  const seeds = orderedTeams([
    { teamId: "a", seedNumber: null, createdAt: "2026-01-02", teamName: "A" },
    { teamId: "b", seedNumber: 1, createdAt: "2026-01-03", teamName: "B" },
    { teamId: "c", seedNumber: null, createdAt: "2026-01-01", teamName: "C" }
  ]).map((team) => team.teamId);
  assert.deepEqual(seeds, ["b", "c", "a"]);
  assert.deepEqual(swapSeeds(seeds, 0, "a"), ["a", "c", "b"]);
  assert.deepEqual(swapSeeds(seeds, 0, "unknown"), seeds);
})

import assert from "node:assert/strict";
import { test } from "node:test";

import { TOURNAMENT_IMAGE_MAX_BYTES, tournamentImageProblem } from "./tournament-image.ts";

test("accepts png, jpeg and webp up to 5 MB", () => {
  for (const type of ["image/png", "image/jpeg", "image/webp"]) {
    assert.equal(tournamentImageProblem({ size: TOURNAMENT_IMAGE_MAX_BYTES, type }), null);
  }
});

test("refuses other types and larger files with a message", () => {
  assert.equal(tournamentImageProblem({ size: 1000, type: "image/gif" }), "Use a PNG, JPEG or WebP image.");
  assert.equal(tournamentImageProblem({ size: 1000, type: "" }), "Use a PNG, JPEG or WebP image.");
  assert.equal(
    tournamentImageProblem({ size: TOURNAMENT_IMAGE_MAX_BYTES + 1, type: "image/png" }),
    "The image must be 5 MB or smaller."
  );
});

import assert from "node:assert/strict";
import { readdirSync } from "node:fs";
import { describe, it } from "node:test";

import { LOCAL_HERO_ICON_NAMES } from "./local-hero-icons.ts";

const SUFFIX = " icon dota2 gameasset.png";

describe("LOCAL_HERO_ICON_NAMES", () => {
  it("lists exactly the bundled hero icons", () => {
    const files = readdirSync(new URL("../../public/dota2_hero_icons/", import.meta.url));

    assert.ok(files.every((file) => file.endsWith(SUFFIX)), "every bundled icon follows the naming pattern");
    assert.deepEqual(
      [...LOCAL_HERO_ICON_NAMES].toSorted((left, right) => left.localeCompare(right)),
      files.map((file) => file.slice(0, -SUFFIX.length)).toSorted((left, right) => left.localeCompare(right))
    );
  });
});

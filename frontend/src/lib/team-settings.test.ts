import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  changedTeamSettings,
  slugify,
  teamLogoFileError,
  teamSettingsFrom,
  validateTeamSettings
} from "./team-settings.ts";

const team = { description: "Weekend stack from Maribor.", name: "Drava Dragons", slug: "drava-dragons", tag: null };

describe("team settings", () => {
  it("starts the form from the team, with blanks for missing values", () => {
    assert.deepEqual(teamSettingsFrom(team), {
      description: "Weekend stack from Maribor.",
      name: "Drava Dragons",
      slug: "drava-dragons",
      tag: ""
    });
  });

  it("accepts a valid form", () => {
    assert.deepEqual(validateTeamSettings({ description: "", name: "Drava Dragons", slug: "drava-dragons-2", tag: "DRV" }), {});
  });

  it("explains each invalid field", () => {
    const errors = validateTeamSettings({
      description: "x".repeat(501),
      name: " D ",
      slug: "Drava_Dragons",
      tag: "x".repeat(17)
    });

    assert.deepEqual(Object.keys(errors).toSorted((left, right) => left.localeCompare(right)), ["description", "name", "slug", "tag"]);
    assert.match(errors.slug ?? "", /lowercase/);
    assert.match(validateTeamSettings({ ...teamSettingsFrom(team), slug: " " }).slug ?? "", /needs a slug/);
    assert.match(validateTeamSettings({ ...teamSettingsFrom(team), slug: "a--b" }).slug ?? "", /single hyphens/);
  });

  it("sends only what changed, trimmed, and clears a blanked tag or description", () => {
    assert.deepEqual(changedTeamSettings(team, teamSettingsFrom(team)), {});
    assert.deepEqual(
      changedTeamSettings(team, { description: "  ", name: " Drava Dragons ", slug: "drava", tag: " DRV " }),
      { description: null, slug: "drava", tag: "DRV" }
    );
  });

  it("suggests a slug from a name", () => {
    assert.equal(slugify("  Drava Dragons — Ženske 2026! "), "drava-dragons-zenske-2026");
    assert.equal(slugify("---"), "");
  });

  it("checks a logo file's type and size", () => {
    assert.equal(teamLogoFileError({ size: 1024, type: "image/png" }), null);
    assert.match(teamLogoFileError({ size: 1024, type: "image/gif" }) ?? "", /PNG, JPEG or WebP/);
    assert.match(teamLogoFileError({ size: 2 * 1024 * 1024 + 1, type: "image/webp" }) ?? "", /2 MB/);
  });
});

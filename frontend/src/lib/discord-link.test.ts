import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  discordLinkPill,
  discordLinkSummary,
  mapAuthorizationUrl,
  mapDiscordLink,
  readDiscordCallback
} from "./discord-link.ts";

describe("Discord link parser", () => {
  it("maps a linked account", () => {
    assert.deepEqual(
      mapDiscordLink({ available: true, displayName: "Čuki", linked: true, linkedAt: "2026-12-08T11:55:00Z" }),
      { available: true, displayName: "Čuki", linked: true, linkedAt: "2026-12-08T11:55:00Z" }
    );
  });

  it("shows no name or time for an account that is not linked", () => {
    assert.deepEqual(
      mapDiscordLink({ available: true, displayName: "left over", linked: false, linkedAt: "2026-12-08T11:55:00Z" }),
      { available: true, displayName: null, linked: false, linkedAt: null }
    );
  });

  it("reads anything else as not linked and unavailable", () => {
    for (const value of [null, undefined, "linked", [], { linked: "true", available: 1 }]) {
      assert.deepEqual(mapDiscordLink(value), { available: false, displayName: null, linked: false, linkedAt: null });
    }
  });
});

describe("Discord consent page address", () => {
  it("accepts an https address", () => {
    const url = "https://discord.com/oauth2/authorize?client_id=1&state=a.b";

    assert.equal(mapAuthorizationUrl({ authorizationUrl: url }), url);
  });

  it("refuses anything the browser should not be sent to", () => {
    for (const authorizationUrl of [
      "javascript:alert(1)",
      "http://discord.com/oauth2/authorize",
      "/oauth2/authorize",
      "data:text/html,<script>alert(1)</script>",
      "",
      null,
      42
    ]) {
      assert.equal(mapAuthorizationUrl({ authorizationUrl }), null);
    }
    assert.equal(mapAuthorizationUrl(null), null);
    assert.equal(mapAuthorizationUrl("https://discord.com/oauth2/authorize"), null);
  });
});

describe("Discord callback", () => {
  it("reads the code and state Discord returned", () => {
    assert.deepEqual(readDiscordCallback("?code=abc123&state=payload.signature"), {
      code: "abc123",
      kind: "code",
      state: "payload.signature"
    });
  });

  it("knows a cancelled consent from a broken link", () => {
    assert.deepEqual(readDiscordCallback("?error=access_denied&error_description=denied&state=a.b"), {
      kind: "cancelled"
    });
    assert.deepEqual(readDiscordCallback("?error=invalid_scope&state=a.b"), { kind: "invalid" });
  });

  it("refuses a link without a code or a state, or with one too long to be real", () => {
    for (const search of ["", "?code=abc", "?state=a.b", "?code=%20&state=a.b", `?code=${"c".repeat(513)}&state=a.b`]) {
      assert.deepEqual(readDiscordCallback(search), { kind: "invalid" });
    }
  });

  it("does not take a code when Discord also reports an error", () => {
    assert.deepEqual(readDiscordCallback("?code=abc&state=a.b&error=access_denied"), { kind: "cancelled" });
  });
});

describe("Discord row on the profile page", () => {
  const linked = { available: true, displayName: "Čuki", linked: true, linkedAt: "2026-12-08T11:55:00Z" };
  const notLinked = { available: true, displayName: null, linked: false, linkedAt: null };
  const unavailable = { available: false, displayName: null, linked: false, linkedAt: null };

  it("says where notifications go once an account is linked", () => {
    assert.equal(discordLinkSummary(linked), "Notifications go to Čuki as direct messages.");
    assert.equal(
      discordLinkSummary({ ...linked, displayName: null }),
      "Notifications go to your Discord account as direct messages."
    );
    assert.deepEqual(discordLinkPill(linked), { label: "Connected", ok: true });
  });

  it("says before linking that connecting joins the DotaOps server", () => {
    assert.match(discordLinkSummary(notLinked), /adds you to the DotaOps Discord server/);
    assert.deepEqual(discordLinkPill(notLinked), { label: "Not connected", ok: false });
  });

  it("says so when the server has no Discord bot", () => {
    assert.equal(discordLinkSummary(unavailable), "Discord notifications are not set up on this server.");
    assert.deepEqual(discordLinkPill(unavailable), { label: "Unavailable", ok: false });
  });

  it("keeps a linked account connected even when the bot is switched off", () => {
    assert.deepEqual(discordLinkPill({ ...linked, available: false }), { label: "Connected", ok: true });
  });

  it("shows that the link is still being read", () => {
    assert.equal(discordLinkSummary(null), "Checking your Discord link…");
    assert.deepEqual(discordLinkPill(null), { label: "Checking", ok: false });
  });
});

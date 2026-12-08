import assert from "node:assert/strict";
import { describe, it } from "node:test";
import { NextRequest } from "next/server.js";

import { STEAM_API_PATH, STEAM_FLOW_COOKIE, STEAM_LOGOUT_UNCONFIRMED, STEAM_SESSION_COOKIE } from "./steam-session.ts";
import { signOutSteam } from "./steam-session-response.ts";

function logoutRequest(cookie?: string) {
  return new NextRequest(`https://example.test${STEAM_API_PATH}/logout`, {
    method: "POST",
    headers: cookie ? { Cookie: `${STEAM_SESSION_COOKIE}=${cookie}` } : {}
  });
}

function assertCookiesCleared(response: Response) {
  const cookies = response.headers.getSetCookie();
  for (const [name, path] of [[STEAM_SESSION_COOKIE, "/"], [STEAM_FLOW_COOKIE, STEAM_API_PATH]]) {
    const cookie = cookies.find((value) => value.startsWith(`${name}=;`));
    assert.ok(cookie);
    for (const attribute of [`Path=${path}`, "Max-Age=0", "HttpOnly", "Secure", "SameSite=lax"]) {
      assert.ok(cookie.split("; ").includes(attribute));
    }
  }
  assert.equal(response.headers.get("Cache-Control"), "no-store");
}

describe("Steam logout", () => {
  it("clears the browser cookies and reports an unreachable backend", async () => {
    const response = await signOutSteam(logoutRequest("test-session"), async () => {
      throw new TypeError("fetch failed");
    });

    assert.equal(response.status, 503);
    assert.deepEqual(await response.json(), { code: STEAM_LOGOUT_UNCONFIRMED });
    assertCookiesCleared(response);
  });

  it("reports an unconfirmed revocation when the backend responds with an error", async () => {
    const response = await signOutSteam(logoutRequest("test-session"), async () => new Response(null, { status: 500 }));

    assert.equal(response.status, 503);
    assertCookiesCleared(response);
  });

  it("returns success when the backend confirms revocation", async () => {
    const response = await signOutSteam(logoutRequest("test-session"), async (cookie) => {
      assert.equal(cookie, "test-session");
      return new Response(null, { status: 200 });
    });

    assert.equal(response.status, 204);
    assertCookiesCleared(response);
  });

  it("succeeds without contacting the backend when there is no Steam session", async () => {
    const response = await signOutSteam(logoutRequest(), async () => assert.fail("Unexpected revocation request"));

    assert.equal(response.status, 204);
    assertCookiesCleared(response);
  });
});

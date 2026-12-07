import assert from "node:assert/strict";
import { test } from "node:test";

import { sessionCookieOptions } from "./persistence.ts";

test("login without Remember uses a session cookie even after a refresh", () => {
  const options = sessionCookieOptions({ path: "/", sameSite: "lax", maxAge: 86400 }, false);

  assert.equal(options.maxAge, undefined);
  assert.equal(options.expires, undefined);
  assert.equal(options.path, "/");
  assert.equal(options.sameSite, "lax");
});

test("Remember preserves expiration and sign-out can always delete the cookie", () => {
  assert.equal(sessionCookieOptions({ maxAge: 86400 }, true).maxAge, 86400);
  assert.equal(sessionCookieOptions({ maxAge: 0 }, false).maxAge, 0);
});

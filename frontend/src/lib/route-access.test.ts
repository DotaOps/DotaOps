import assert from "node:assert/strict";
import test from "node:test";

import { safeLocalRedirectPath } from "./route-access.ts";

test("keeps local redirect paths with query parameters and fragments", () => {
  assert.equal(safeLocalRedirectPath("/stats?tab=matches#latest"), "/stats?tab=matches#latest");
  assert.equal(safeLocalRedirectPath("profile"), "/profile");
});

test("uses the fallback for external destinations and login loops", () => {
  assert.equal(safeLocalRedirectPath("https://example.com/stats"), "/dashboard");
  assert.equal(safeLocalRedirectPath("//example.com/stats"), "/dashboard");
  assert.equal(safeLocalRedirectPath("/login?next=/stats", "/"), "/");
  assert.equal(safeLocalRedirectPath("/portal-entry"), "/dashboard");
});

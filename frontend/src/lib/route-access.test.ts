import assert from "node:assert/strict";
import test from "node:test";

import { authFormHref, loginHref, replacePageQuery, safeLocalRedirectPath } from "./route-access.ts";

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

test("sign-in returns to the selected tournament section and preserves its filters", () => {
  const next = "/organizator?tournamentId=123&slug=cup&view=bracket#round-2";
  const login = new URL(loginHref(next), "https://dotaops.invalid");
  assert.equal(safeLocalRedirectPath(login.searchParams.get("next")), next);
});

test("rejects normalized invalid paths and auth redirects with fragments or trailing slashes", () => {
  for (const path of ["/login#form", "/register?next=/stats", "/login/", "/portal-entry/#intro", "/a/..//other"]) {
    assert.equal(safeLocalRedirectPath(path), "/dashboard");
  }
});

test("moving between the email login and registration forms keeps the local destination", () => {
  assert.equal(authFormHref("register", "/turnirji/cup"), "/register?next=%2Fturnirji%2Fcup");
  assert.equal(authFormHref("login", "/login#form"), "/login");
  assert.equal(authFormHref("register", "https://example.com/"), "/register");
});

test("filter updates keep the section anchor and cannot overwrite a later navigation", () => {
  const writes: string[] = [];
  const previous = Object.getOwnPropertyDescriptor(globalThis, "window");
  Object.defineProperty(globalThis, "window", {
    configurable: true,
    value: {
      location: { pathname: "/stats", hash: "#teams" },
      history: { replaceState: (_state: unknown, _title: string, href: string) => writes.push(href) }
    }
  });
  try {
    replacePageQuery("/stats", "tab=teams");
    replacePageQuery("/analitika", "tab=heroes");
    assert.deepEqual(writes, ["/stats?tab=teams#teams"]);
  } finally {
    if (previous) Object.defineProperty(globalThis, "window", previous);
    else Reflect.deleteProperty(globalThis, "window");
  }
});

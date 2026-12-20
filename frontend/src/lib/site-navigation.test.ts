import assert from "node:assert/strict";
import { readFileSync, readdirSync } from "node:fs";
import { join, relative, sep } from "node:path";
import test from "node:test";
import { fileURLToPath } from "node:url";
import ts from "typescript";

import { manageTournamentHref, NEW_TOURNAMENT_HREF, publicTournamentHref } from "./organizer-links.ts";
import { publicGamePath } from "./public-games-model.ts";
import { publicSeriesPath } from "./public-series-format.ts";
import { heroPagePath, playerPagePath, teamPagePath } from "./public-stats-paths.ts";
import { routeAccessForPath } from "./route-access.ts";

const source = fileURLToPath(new URL("../", import.meta.url));
const files = readdirSync(source, { recursive: true, encoding: "utf8" }).map((name) => join(source, name));
const routes = files.filter((file) => file.endsWith(sep + "page.tsx")).map((page) => {
  const segments = relative(join(source, "app"), page).split(sep).slice(0, -1);
  return segments.filter((part) => !part.startsWith("("));
});

function checkRoute(href: string, origin: string) {
  const { pathname } = new URL(href, "https://dotaops.invalid");
  const parts = pathname.split("/").filter(Boolean);
  const known = routes.some((route) => route.length === parts.length && route.every(
    (part, i) => part.startsWith("[") || part === parts[i]
  ));
  assert.ok(known, `${origin} links to a missing page: ${href}`);
}

test("internal navigation literals in components, menus and redirects resolve to app pages", () => {
  for (const file of files) {
    if (!/\.tsx?$/.test(file) || file.endsWith(".test.ts")) continue;
    const tree = ts.createSourceFile(file, readFileSync(file, "utf8"), ts.ScriptTarget.Latest, true);

    function visit(node: ts.Node) {
      let target: ts.Node | undefined;
      if ((ts.isJsxAttribute(node) || ts.isPropertyAssignment(node)) && node.name.getText() === "href") {
        target = node.initializer;
      }
      if (ts.isCallExpression(node) && ["router.push", "router.replace", "redirect", "window.location.replace"].includes(node.expression.getText())) {
        target = node.arguments[0];
      }
      if (target && ts.isJsxExpression(target)) target = target.expression;
      if (target && ts.isStringLiteralLike(target) && target.text.startsWith("/")) {
        checkRoute(target.text, relative(source, file));
      }
      ts.forEachChild(node, visit);
    }

    visit(tree);
  }
});

test("generated detail pages resolve with the right access level", () => {
  const id = "11111111-1111-4111-8111-111111111111";
  const publicPages = [
    publicTournamentHref("winter-cup", "bracket"), publicGamePath("1234567890"),
    publicSeriesPath(id), playerPagePath(id), heroPagePath("axe"), teamPagePath("dragons")
  ];
  for (const href of publicPages) {
    assert.ok(href);
    checkRoute(href, "public links");
    assert.equal(routeAccessForPath(href.split("?")[0]), "public-content");
  }
  for (const href of [manageTournamentHref(id, "winter-cup", "teams"), NEW_TOURNAMENT_HREF]) {
    checkRoute(href, "organizer links");
    assert.equal(routeAccessForPath(href.split("?")[0]), "organizer");
  }
  for (const href of ["/dashboard", "/profile", "/obvestila", "/ekipe", "/analitika", "/analitika/igre/1234567890"]) {
    checkRoute(href, "signed-in links");
    assert.equal(routeAccessForPath(href), "auth");
  }
  checkRoute("/admin/audit", "admin links");
  assert.equal(routeAccessForPath("/admin/audit"), "admin");
});

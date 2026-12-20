import assert from "node:assert/strict";
import test from "node:test";

import {
  defaultOrganizerTab, manageTournamentHref, NEW_TOURNAMENT_HREF, organizerHref,
  publicTournamentHref, resolveOrganizerTournament, tabFromParam, tournamentViewUrl
} from "./organizer-links.ts";

const id = "11111111-1111-4111-8111-111111111111";
const slug = "winter-cup";

test("changing a group, tab or filter keeps the tournament identity and unrelated URL state", () => {
  const href = "https://dotaops.invalid" + organizerHref({ id, slug }, "matches") + "#top";
  const selected = tournamentViewUrl(href, { stage: "A & B", view: "bracket" });
  assert.equal(selected.searchParams.get("stage"), "A & B");
  const all = tournamentViewUrl(selected.href, { stage: null });
  assert.equal(all.pathname + all.search + all.hash, organizerHref({ id, slug }, "bracket") + "#top");
  const list = tournamentViewUrl("https://dotaops.invalid/turnirji?filter=live", { filter: null });
  assert.equal(list.search, "");
});

test("Manage tournament resolves the ID even if the cached list was empty or a slug was reused", async () => {
  const fresh = { id, slug: "renamed" };
  const href = new URL(manageTournamentHref(id, slug, "analytics"), "https://dotaops.invalid");
  assert.equal(href.pathname, "/organizator");
  assert.equal(href.searchParams.get("view"), null);
  const selected = await resolveOrganizerTournament(
    href.searchParams.get("tournamentId"), href.searchParams.get("slug"),
    async (key) => { assert.equal(key, id); return fresh; },
    async () => assert.fail("direct links must not wait for a list")
  );
  assert.equal(selected, fresh);
});

test("inaccessible ID never resolves an unrelated tournament by slug", async () => {
  await assert.rejects(resolveOrganizerTournament(id, slug,
    async () => { throw new Error("forbidden"); },
    async () => [{ slug }]
  ), /forbidden/);
  const unexpected = async () => assert.fail("invalid IDs are not API paths");
  assert.equal(await resolveOrganizerTournament("../other", slug, unexpected, unexpected), null);
});

test("legacy slug-only links resolve against the authorized list", async () => {
  const get = async () => assert.fail("no ID supplied");
  const list = async () => [{ slug: "other" }, { slug }];
  assert.deepEqual(await resolveOrganizerTournament(null, slug, get, list), { slug });
  assert.equal(await resolveOrganizerTournament(null, "missing", get, list), null);
});

test("sections respect staff permissions, lifecycle and earlier bookmarks", () => {
  assert.equal(defaultOrganizerTab("live", "organizer"), "matches");
  assert.equal(defaultOrganizerTab("registration", "owner"), "registrations");
  assert.equal(defaultOrganizerTab("finished", "organizer"), "bracket");
  assert.equal(defaultOrganizerTab("archived", "owner"), "bracket");
  assert.equal(defaultOrganizerTab("draft", "referee"), "matches");
  assert.equal(defaultOrganizerTab("live", "analyst"), "analytics");
  assert.equal(tabFromParam("groups"), "bracket");
  assert.equal(tabFromParam("match-controls"), "matches");
  assert.equal(tabFromParam("staff"), "settings");
  assert.equal(tabFromParam("unknown"), null);
});

test("brackets round-trip and path segments cannot introduce extra parameters", () => {
  assert.equal(publicTournamentHref(slug, "bracket"), "/turnirji/winter-cup?view=bracket");
  assert.equal(publicTournamentHref(slug, "registrations"), "/turnirji/winter-cup?view=teams");
  assert.equal(publicTournamentHref("cup/a?#"), "/turnirji/cup%2Fa%3F%23");
  for (const view of ["bracket", "standings"]) {
    assert.equal(manageTournamentHref(id, slug, view), organizerHref({ id, slug }, "bracket"));
  }
  assert.equal(organizerHref({ id, slug: "a&new=1" }), `/organizator?tournamentId=${id}&slug=a%26new%3D1`);
  assert.equal(NEW_TOURNAMENT_HREF, "/organizator?new=1");
});

test("only match detail links retain the selected game", () => {
  const match = organizerHref({ id }, "matches", "round 2");
  assert.equal(match, `/organizator?tournamentId=${id}&view=matches&matchId=round+2`);
  assert.equal(organizerHref({ id }, "bracket", "round 2"), `/organizator?tournamentId=${id}&view=bracket`);
});

test("opening a group keeps its bracket selected on both sides of Manage tournament", () => {
  const stage = "G2 · Europe & Asia";
  const publicPage = new URL(publicTournamentHref(slug, "bracket", stage), "https://dotaops.invalid");
  const manage = new URL(manageTournamentHref(id, slug, "bracket", publicPage.searchParams.get("stage")), publicPage);
  assert.equal(manage.searchParams.get("stage"), stage);
  assert.equal(manage.searchParams.get("view"), "bracket");
  assert.equal(manage.searchParams.get("tournamentId"), id);
});

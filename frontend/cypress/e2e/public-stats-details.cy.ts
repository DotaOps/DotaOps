/// <reference types="cypress" />

/**
 * The public hero, player and team pages /stats/heroes/[slug], /stats/players/[profileId] and /stats/teams/[slug] as a
 * guest (public analytics plan §9): reached from the first row of their /stats table, the tournament scope a table link
 * carries, the not-found pages, and no sideways scroll on a player page.
 *
 * Rows and ids are found on the page or through the public API, never hardcoded. The API base is the frontend's
 * NEXT_PUBLIC_API_URL; pass it as `--env API_URL=<backend>/api` (default: the README's http://localhost:8080/api).
 */

const DEFAULT_API_URL = "http://localhost:8080/api";
/** The Next.js dev server compiles a route on its first visit. */
const FIRST_LOAD = 120_000;
/** Data loaded in the browser. */
const LOAD = 30_000;

const KINDS = [
  { back: "Hero stats", backHref: "/stats", kind: "hero", path: "/stats/heroes/", section: "hero stats", tab: "heroes" },
  {
    back: "Player stats",
    backHref: "/stats?tab=players",
    kind: "player",
    path: "/stats/players/",
    section: "player stats",
    tab: "players"
  },
  { back: "Team stats", backHref: "/stats?tab=teams", kind: "team", path: "/stats/teams/", section: "team stats", tab: "teams" }
] as const;

type Kind = (typeof KINDS)[number];

const MISSING = [
  {
    kind: "hero",
    path: "/stats/heroes/cypress-no-such-hero",
    table: "Hero stats",
    tableHref: "/stats",
    text: "This hero has no public games.",
    title: "Hero not found · DotaOps"
  },
  {
    kind: "player",
    path: "/stats/players/00000000-0000-4000-8000-00000000c0de",
    table: "Player stats",
    tableHref: "/stats?tab=players",
    text: "This player has no public page.",
    title: "Player not found · DotaOps"
  },
  {
    kind: "team",
    path: "/stats/teams/cypress-no-such-team",
    table: "Team stats",
    tableHref: "/stats?tab=teams",
    text: "This team has no public page.",
    title: "Team not found · DotaOps"
  }
] as const;

const VIEWPORTS = [
  [375, 812],
  [1440, 900]
] as const;

interface Tournament {
  id: string;
  title: string;
}

function apiUrl(): Cypress.Chainable<string> {
  return cy.env(["API_URL"]).then((env) => String(env.API_URL || DEFAULT_API_URL).replace(/\/+$/, ""));
}

/**
 * Waits until React has hydrated the element: the server-rendered markup is visible before that, and a change of a
 * select then does nothing. React keeps the props of a hydrated element under a `__reactProps$…` key.
 */
function hydrated(selector: string) {
  return cy.get(selector, { timeout: FIRST_LOAD }).should(($element) => {
    expect(Object.keys($element[0]).some((key) => key.startsWith("__reactProps$")), "hydrated").to.eq(true);
  });
}

/** The first name link of a loaded /stats table that leads to a page of this kind. */
function firstRowLink(kind: Kind) {
  return cy
    .get(`section[aria-label="${kind.section}"][aria-busy="false"] tbody a[href^="${kind.path}"]`, { timeout: LOAD })
    .first();
}

/** Click the rank, outside the link, and check that the row keeps its destination and filters. */
function openRowPage(kind: Kind) {
  firstRowLink(kind).then(($link) => {
    const href = String($link.attr("href"));
    const name = $link.text().trim();
    const [pathname, query = ""] = href.split("?");

    expect(name, "row name").not.to.eq("");
    cy.wrap($link).closest("tr").find("td.st-rank").click();
    cy.location("pathname", { timeout: FIRST_LOAD }).should("eq", pathname);
    cy.location("search").should("eq", query ? `?${query}` : "");
    // The row's text may hold a logo's initials before the name.
    cy.get("h1", { timeout: FIRST_LOAD }).should(($title) => {
      const title = $title.text().trim();
      expect(title, "page title").not.to.eq("");
      expect(name.endsWith(title), `"${name}" ends with the page title "${title}"`).to.eq(true);
    });
  });
}

/** The page's Games section lists games that link to their game pages. */
function expectGamesList() {
  cy.get("section#games").within(() => {
    cy.contains("h2", /^Games$/).should("be.visible");
    cy.get("table tbody tr", { timeout: LOAD }).should("have.length.greaterThan", 0);
    cy.get('tbody a[href^="/stats/matches/"]').first().should("have.attr", "href").and("match", /^\/stats\/matches\/\d+$/);
  });
}

/** The scope bar names the tournament and its select holds it. */
function expectTournamentScope(tournament: Tournament) {
  cy.get('section[aria-label="Scope"]').within(() => {
    cy.contains("label", "Tournament").find("select").should("have.value", tournament.id);
    cy.contains(tournament.title).should("be.visible");
  });
}

function expectNoSidewaysScroll(where: string) {
  cy.document().should((doc) => {
    const { clientWidth, scrollWidth } = doc.documentElement;
    expect(scrollWidth, `${where}: scrollWidth <= clientWidth (${clientWidth})`).to.be.at.most(clientWidth);
  });
}

describe("public hero, player and team pages (guest)", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  for (const kind of KINDS) {
    it(`opens the ${kind.kind} page from the first row of the ${kind.back} table, with its title and games`, () => {
      cy.visit(kind.tab === "heroes" ? "/stats" : `/stats?tab=${kind.tab}`, { timeout: FIRST_LOAD });
      openRowPage(kind);

      cy.contains("DotaOps access control").should("not.exist");
      cy.contains('nav[aria-label="Breadcrumb"] a', kind.back).should("have.attr", "href", kind.backHref);
      cy.get('section[aria-label="Scope"]').should("contain.text", "All public tournament games");
      expectGamesList();
    });
  }

  it("carries the tournament of a filtered table row into the page's scope", () => {
    // The tournament of the newest public game has rows in every table.
    apiUrl()
      .then((api) => cy.request<{ data: { items: Array<{ tournament: Tournament | null }> } }>(`${api}/public/games?size=1`))
      .then((response) => {
        const tournament = response.body.data.items[0]?.tournament;
        expect(tournament, "tournament of the newest public game").to.have.property("id");
        return cy.wrap(tournament as Tournament);
      })
      .then((tournament) => {
        const scope = `tournamentId=${tournament.id}`;

        // Heroes: the filter is picked on the page.
        cy.intercept({ method: "GET", pathname: /\/public\/stats\/heroes$/, query: { tournamentId: tournament.id } }).as(
          "scopedHeroes"
        );
        cy.visit("/stats", { timeout: FIRST_LOAD });
        // The filter bar's first select is the tournament.
        hydrated("select");
        cy.contains("label", "Tournament").find("select").select(tournament.id);
        cy.location("search").should("eq", `?${scope}`);
        cy.wait("@scopedHeroes", { timeout: LOAD }).its("response.statusCode").should("eq", 200);
        firstRowLink(KINDS[0]).should("have.attr", "href").and("match", new RegExp(`\\?${scope}$`));
        openRowPage(KINDS[0]);
        expectTournamentScope(tournament);
        expectGamesList();

        // Players and teams: the same filter from a shared /stats link.
        for (const kind of KINDS.slice(1)) {
          cy.visit(`/stats?tab=${kind.tab}&${scope}`, { timeout: FIRST_LOAD });
          firstRowLink(kind).should("have.attr", "href").and("match", new RegExp(`\\?${scope}$`));
          openRowPage(kind);
          expectTournamentScope(tournament);
          expectGamesList();
        }
      });
  });

  for (const missing of MISSING) {
    it(`shows the not-found page with HTTP 404 for an unknown ${missing.kind}`, () => {
      cy.request({ failOnStatusCode: false, timeout: FIRST_LOAD, url: missing.path }).its("status").should("eq", 404);

      cy.visit(missing.path, { failOnStatusCode: false, timeout: FIRST_LOAD });
      cy.contains(missing.text).should("be.visible");
      cy.contains("a", missing.table).should("have.attr", "href", missing.tableHref);
      cy.contains("a", "Public games").should("have.attr", "href", "/stats?tab=matches");
      cy.title().should("eq", missing.title);
    });
  }

  for (const [width, height] of VIEWPORTS) {
    it(`never scrolls sideways on a player page at ${width}x${height}`, () => {
      // The player with the most public games.
      apiUrl()
        .then((api) =>
          cy.request<{ data: { items: Array<{ profileId: string | null }> } }>(
            `${api}/public/stats/players?sort=games&direction=desc&size=1`
          )
        )
        .then((response) => {
          const profileId = response.body.data.items[0]?.profileId;
          expect(profileId, "profile id of the top player").to.be.a("string");

          cy.viewport(width, height);
          cy.visit(`/stats/players/${profileId}`, { timeout: FIRST_LOAD });
          cy.get("h1", { timeout: FIRST_LOAD }).invoke("text").should("not.be.empty");
          expectGamesList();
          expectNoSidewaysScroll("player page");
        });
    });
  }
});

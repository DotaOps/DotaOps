/// <reference types="cypress" />

/**
 * The public game page /stats/matches/[dotaMatchId] as a guest (public analytics plan §9): reached from the Matches tab
 * of /stats, its header, sections, win chance strip and per-minute table, the not-found page, and no sideways scroll.
 *
 * Games are found on the page or through the public API, never hardcoded. The API base is the frontend's
 * NEXT_PUBLIC_API_URL; pass it as `--env API_URL=<backend>/api` (default: the README's http://localhost:8080/api).
 */

const DEFAULT_API_URL = "http://localhost:8080/api";
/** The Next.js dev server compiles a route on its first visit. */
const FIRST_LOAD = 120_000;
/** Data loaded in the browser. */
const LOAD = 30_000;
/** The size of the first page of the Matches tab (DEFAULT_GAMES_PAGE_SIZE). */
const MATCHES_PAGE_SIZE = 25;
/** No public game has this Dota match id. */
const MISSING_GAME_PATH = "/stats/matches/1";

const SECTIONS = [
  { id: "draft", nav: "Draft", title: "Draft" },
  { id: "scoreboard", nav: "Scoreboard", title: "Scoreboard" },
  { id: "timeline", nav: "Timeline", title: "Timeline" },
  { id: "laning", nav: "Laning", title: "Laning" },
  { id: "builds", nav: "Builds", title: "Builds" },
  { id: "vision", nav: "Vision", title: "Vision and support" }
] as const;

const VIEWPORTS = [
  [375, 812],
  [1440, 900]
] as const;

interface ListedGame {
  dotaMatchId: string;
  parsed: boolean | null;
}

interface GameDetail {
  state: string;
  timeline: { winProbability: { modelVersion: string } | null } | null;
}

interface WinChanceGame {
  id: string;
  modelVersion: string;
}

function apiUrl(): Cypress.Chainable<string> {
  return cy.env(["API_URL"]).then((env) => String(env.API_URL || DEFAULT_API_URL).replace(/\/+$/, ""));
}

/** The first of `ids` whose game is FULL and has a win chance line (docs/reference/public-analytics-api.md §12, §20). */
function firstWithWinChance(api: string, ids: readonly string[]): Cypress.Chainable<WinChanceGame> {
  if (ids.length === 0) {
    throw new Error(`No parsed game with a win chance line on the first page of /stats?tab=matches (${api}).`);
  }

  const [id, ...rest] = ids;

  return cy.request<{ data: GameDetail }>({ log: false, url: `${api}/public/games/${id}` }).then((response) => {
    const line = response.body.data.state === "FULL" ? response.body.data.timeline?.winProbability : null;

    return line ? cy.wrap<WinChanceGame>({ id, modelVersion: line.modelVersion }) : firstWithWinChance(api, rest);
  });
}

/**
 * Waits until React has hydrated the element: the server-rendered markup is visible before that, and a click on a
 * row then does nothing. React keeps the props of a hydrated element under a `__reactProps$…` key.
 */
function hydrated(selector: string) {
  return cy.get(selector, { timeout: FIRST_LOAD }).should(($element) => {
    expect(Object.keys($element[0]).some((key) => key.startsWith("__reactProps$")), "hydrated").to.eq(true);
  });
}

function gameRows() {
  return cy.get('section[aria-label="Games"] table tbody tr', { timeout: LOAD }).should("have.length.greaterThan", 0);
}

/** The header names both teams, each with its side, and the section menu leads to all six sections. */
function expectGameLayout() {
  cy.get("h1", { timeout: FIRST_LOAD })
    .invoke("text")
    .should("match", /^\S.* vs \S.*$/);
  cy.get("header .gm-result .gm-team").should("have.length", 2);
  cy.get("header .gm-result .gm-team")
    .eq(0)
    .should("contain.text", "Radiant")
    .find(".gm-team-name")
    .invoke("text")
    .should("not.be.empty");
  cy.get("header .gm-result .gm-team")
    .eq(1)
    .should("contain.text", "Dire")
    .find(".gm-team-name")
    .invoke("text")
    .should("not.be.empty");

  for (const section of SECTIONS) {
    cy.contains('nav[aria-label="Sections of the game"] a', new RegExp(`^${section.nav}$`)).should(
      "have.attr",
      "href",
      `#${section.id}`
    );
    cy.get(`section#${section.id}`).find("h2").should("have.text", section.title);
  }
}

function expectNoSidewaysScroll(where: string) {
  cy.document().should((doc) => {
    const { clientWidth, scrollWidth } = doc.documentElement;
    expect(scrollWidth, `${where}: scrollWidth <= clientWidth (${clientWidth})`).to.be.at.most(clientWidth);
  });
}

describe("public game page (guest)", () => {
  let winChanceGame: WinChanceGame;

  before(() => {
    apiUrl()
      .then((api) =>
        cy
          .request<{ data: { items: ListedGame[] } }>(`${api}/public/games?page=0&size=${MATCHES_PAGE_SIZE}`)
          .then((response) =>
            firstWithWinChance(
              api,
              response.body.data.items.filter((game) => game.parsed).map((game) => game.dotaMatchId)
            )
          )
      )
      .then((found) => {
        winChanceGame = found;
      });
  });

  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("opens the first row of the Matches tab with both teams in the header and every section", () => {
    cy.visit("/stats?tab=matches", { timeout: FIRST_LOAD });
    gameRows().first().as("firstGame");
    hydrated('section[aria-label="Games"] table tbody tr');

    cy.get("@firstGame")
      .find('a[href^="/stats/matches/"]')
      .invoke("attr", "href")
      .then((href) => {
        expect(href).to.match(/^\/stats\/matches\/\d+$/);
        const dotaMatchId = String(href).split("/").pop();

        // A click anywhere on the row (here its date) opens the game, not only the score link.
        cy.get("@firstGame").find("td").first().click();
        cy.location("pathname", { timeout: FIRST_LOAD }).should("eq", href);
        cy.contains("header dt", "Match ID", { timeout: FIRST_LOAD }).next("dd").should("have.text", dotaMatchId);
      });

    cy.contains("DotaOps access control").should("not.exist");
    expectGameLayout();
  });

  it("shows the win chance strip under the lead chart and opens the per-minute table", () => {
    const href = `/stats/matches/${winChanceGame.id}`;

    cy.visit("/stats?tab=matches", { timeout: FIRST_LOAD });
    gameRows();
    cy.get(`section[aria-label="Games"] a[href="${href}"]`).click();
    cy.location("pathname", { timeout: FIRST_LOAD }).should("eq", href);
    expectGameLayout();

    cy.get("section#timeline").within(() => {
      cy.contains("Not parsed").should("not.exist");
      cy.get(".gm-wp-label").should("have.text", "Win chance").and("be.visible");
      cy.contains(winChanceGame.modelVersion).should("not.exist");
      cy.contains("not a Valve or OpenDota value").should("not.exist");
      cy.get('button[aria-label*="DotaOps estimate"]').should("be.visible");

      // The lead chart (described by its summary), then the strip (labelled as a DotaOps estimate) under it.
      cy.get('svg[role="img"][aria-describedby]').should("have.length", 1).as("leadChart");
      cy.get('svg[role="img"][aria-label*="estimated by DotaOps"]').should("have.length", 1).as("winChance");
      cy.get("@leadChart").then(($lead) => {
        cy.get("@winChance").should(($strip) => {
          const lead = $lead[0].getBoundingClientRect();
          const strip = $strip[0].getBoundingClientRect();
          expect(strip.height, "strip height").to.be.greaterThan(0);
          expect(strip.top, "strip starts under the lead chart").to.be.at.least(lead.bottom - 1);
        });
      });

      cy.contains("details summary", "per minute as a table").as("perMinuteToggle");
      cy.get("@perMinuteToggle").parent("details").should("not.have.attr", "open");
      cy.get("@perMinuteToggle").click();
      cy.get("@perMinuteToggle").parent("details").should("have.attr", "open");
      cy.get("@perMinuteToggle")
        .parent("details")
        .find("table")
        .should("be.visible")
        .within(() => {
          cy.contains("th", "Minute").should("be.visible");
          cy.contains("th", "Gold lead (Radiant)").should("be.visible");
          cy.contains("th", "XP lead (Radiant)").should("be.visible");
          cy.contains("th", "Radiant win %").should("be.visible");
          cy.get("tbody tr").should("have.length.greaterThan", 1);
          cy.get("tbody tr").first().find("th").should("have.text", "0:00");
          cy.get("tbody tr")
            .first()
            .find("td")
            .last()
            .invoke("text")
            .should("match", /^(<0\.1|>99\.9|\d{1,2}\.\d)$/);
        });
    });
  });

  it("shows the not-found page with HTTP 404 for an unknown Dota match id", () => {
    cy.request({ failOnStatusCode: false, timeout: FIRST_LOAD, url: MISSING_GAME_PATH }).its("status").should("eq", 404);

    cy.visit(MISSING_GAME_PATH, { failOnStatusCode: false, timeout: FIRST_LOAD });
    cy.contains("This game is not public or does not exist.").should("be.visible");
    cy.contains("a", "Browse the stats").should("have.attr", "href", "/stats");
    cy.title().should("eq", "Game not found · DotaOps");
  });

  for (const [width, height] of VIEWPORTS) {
    it(`never scrolls sideways at ${width}x${height}, with the per-minute table open`, () => {
      cy.viewport(width, height);
      cy.visit(`/stats/matches/${winChanceGame.id}`, { timeout: FIRST_LOAD });
      expectGameLayout();
      cy.get('section#timeline svg[role="img"][aria-label*="estimated by DotaOps"]').should("be.visible");
      expectNoSidewaysScroll("game page");

      cy.contains("section#timeline details summary", "per minute as a table").click();
      cy.get("section#timeline details table").should("be.visible");
      expectNoSidewaysScroll("game page, per-minute table open");
    });
  }
});

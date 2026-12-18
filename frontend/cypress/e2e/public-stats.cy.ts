/// <reference types="cypress" />

/**
 * /stats as a guest (public analytics plan §9): the Heroes, Players, Teams and Matches tabs, the tab and the sort in
 * the URL, and no sideways scroll. Rows are found on the page, never hardcoded, so the spec runs on any database with
 * the replayed season. Needs only the frontend: `--config baseUrl=<frontend origin>`.
 */

/** The Next.js dev server compiles a route on its first visit. */
const FIRST_LOAD = 120_000;
/** A table loaded in the browser after a tab, sort or filter change. */
const LOAD = 30_000;

const TABLES = [
  { label: "Heroes", link: "/stats/heroes/", section: "hero stats", tab: "heroes" },
  { label: "Players", link: "/stats/players/", section: "player stats", tab: "players" },
  { label: "Teams", link: "/stats/teams/", section: "team stats", tab: "teams" }
] as const;

const VIEWPORTS = [
  [375, 812],
  [1440, 900]
] as const;

/**
 * Waits until React has hydrated the element: the server-rendered markup is visible before that, and a click on a
 * button then does nothing. React keeps the props of a hydrated element under a `__reactProps$…` key.
 */
function hydrated(selector: string) {
  return cy.get(selector, { timeout: FIRST_LOAD }).should(($element) => {
    expect(Object.keys($element[0]).some((key) => key.startsWith("__reactProps$")), "hydrated").to.eq(true);
  });
}

function openTab(label: string) {
  cy.contains('[role="tablist"][aria-label="Stats tables"] [role="tab"]', new RegExp(`^${label}$`)).click();
  cy.contains('[role="tab"][aria-selected="true"]', new RegExp(`^${label}$`)).should("exist");
}

/** The table of a tab has rows, and its names link to their pages. */
function expectTableRows(section: string, link: string) {
  cy.get(`section[aria-label="${section}"] table tbody tr`, { timeout: LOAD }).should("have.length.greaterThan", 0);
  cy.get(`section[aria-label="${section}"] tbody a[href^="${link}"]`).should("have.length.greaterThan", 0);
}

/** The Matches tab lists games; each row's score links to the game page. */
function expectGameRows() {
  cy.get('section[aria-label="Games"] table tbody tr', { timeout: LOAD })
    .should("have.length.greaterThan", 0)
    .first()
    .find('a[href^="/stats/matches/"]')
    .should("have.attr", "href")
    .and("match", /^\/stats\/matches\/\d+$/);
  cy.contains('nav[aria-label="Pages of games"] > span', /^[\d,]+–[\d,]+ of [\d,]+ games?\b/).should("be.visible");
  cy.get('section[aria-label="Games"] thead').should("contain.text", "Radiant").and("contain.text", "Dire");
}

/** The rows are ordered by the numbers in the column under `header`; a dash (no value) is left out. */
function expectSortedBy(section: string, header: string, direction: "asc" | "desc") {
  cy.get(`section[aria-label="${section}"][aria-busy="false"] table`, { timeout: LOAD }).should(($table) => {
    const headers = $table
      .find("thead th")
      .toArray()
      .map((th) => th.textContent?.trim() ?? "");
    const column = headers.indexOf(header);
    expect(column, `column "${header}"`).to.be.greaterThan(-1);

    const values = $table
      .find("tbody tr")
      .toArray()
      .map((row) => Number.parseFloat(row.children[column]?.textContent ?? ""))
      .filter((value) => !Number.isNaN(value));
    const sorted = [...values].sort((a, b) => (direction === "asc" ? a - b : b - a));

    expect(values.length, "rows with a value").to.be.greaterThan(1);
    expect(values, `${header} ${direction}`).to.deep.equal(sorted);
  });
}

function expectNoSidewaysScroll(where: string) {
  cy.document().should((doc) => {
    const { clientWidth, scrollWidth } = doc.documentElement;
    expect(scrollWidth, `${where}: scrollWidth <= clientWidth (${clientWidth})`).to.be.at.most(clientWidth);
  });
}

describe("public stats tables (guest)", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("opens /stats without a login redirect and shows the Heroes table", () => {
    cy.request({ followRedirect: false, timeout: FIRST_LOAD, url: "/stats" }).its("status").should("eq", 200);

    cy.visit("/stats", { timeout: FIRST_LOAD });
    cy.location("pathname").should("eq", "/stats");
    cy.contains("h1", /^Stats$/).should("be.visible");
    cy.contains("DotaOps access control").should("not.exist");
    cy.contains('[role="tab"][aria-selected="true"]', /^Heroes$/).should("exist");
    expectTableRows("hero stats", "/stats/heroes/");
  });

  it("shows a table with rows on every tab and keeps the tab in the URL", () => {
    cy.visit("/stats", { timeout: FIRST_LOAD });
    expectTableRows("hero stats", "/stats/heroes/");
    hydrated('[role="tablist"][aria-label="Stats tables"] [role="tab"]');

    for (const table of TABLES.slice(1)) {
      openTab(table.label);
      cy.location("search").should("eq", `?tab=${table.tab}`);
      expectTableRows(table.section, table.link);
    }

    openTab("Matches");
    cy.location("search").should("eq", "?tab=matches");
    expectGameRows();

    // The default tab is left out of the URL.
    openTab("Heroes");
    cy.location("search").should("eq", "");
    expectTableRows("hero stats", "/stats/heroes/");
  });

  it("opens the tab of a shared link", () => {
    cy.visit("/stats?tab=matches", { timeout: FIRST_LOAD });
    cy.contains('[role="tab"][aria-selected="true"]', /^Matches$/).should("exist");
    expectGameRows();

    cy.visit("/stats?tab=teams", { timeout: FIRST_LOAD });
    cy.contains('[role="tab"][aria-selected="true"]', /^Teams$/).should("exist");
    expectTableRows("team stats", "/stats/teams/");
  });

  it("writes a column sort to the URL, reorders the rows and keeps the sort on reload", () => {
    cy.intercept({ method: "GET", pathname: /\/public\/stats\/heroes$/, query: { sort: "winRate" } }).as("sortedHeroes");

    cy.visit("/stats", { timeout: FIRST_LOAD });
    expectTableRows("hero stats", "/stats/heroes/");
    hydrated('section[aria-label="hero stats"] th button');

    cy.contains('section[aria-label="hero stats"] th button', /^Win %$/).click();
    cy.location("search").should("eq", "?sort=winRate&direction=desc");
    cy.wait("@sortedHeroes", { timeout: LOAD }).its("response.statusCode").should("eq", 200);
    cy.contains('section[aria-label="hero stats"] th[aria-sort="descending"]', /^Win %$/).should("exist");
    expectSortedBy("hero stats", "Win %", "desc");

    // The same column again flips the direction.
    cy.contains('section[aria-label="hero stats"] th button', /^Win %$/).click();
    cy.location("search").should("eq", "?sort=winRate&direction=asc");
    cy.wait("@sortedHeroes", { timeout: LOAD }).its("response.statusCode").should("eq", 200);
    cy.contains('section[aria-label="hero stats"] th[aria-sort="ascending"]', /^Win %$/).should("exist");
    expectSortedBy("hero stats", "Win %", "asc");

    cy.reload();
    cy.location("search").should("eq", "?sort=winRate&direction=asc");
    cy.contains('section[aria-label="hero stats"] th[aria-sort="ascending"]', /^Win %$/, { timeout: FIRST_LOAD }).should(
      "exist"
    );
    expectSortedBy("hero stats", "Win %", "asc");
  });

  for (const [width, height] of VIEWPORTS) {
    it(`never scrolls sideways at ${width}x${height}, on any tab`, () => {
      cy.viewport(width, height);
      cy.visit("/stats", { timeout: FIRST_LOAD });
      expectTableRows("hero stats", "/stats/heroes/");
      expectNoSidewaysScroll("Heroes");
      hydrated('[role="tablist"][aria-label="Stats tables"] [role="tab"]');

      for (const table of TABLES.slice(1)) {
        openTab(table.label);
        expectTableRows(table.section, table.link);
        expectNoSidewaysScroll(table.label);
      }

      openTab("Matches");
      expectGameRows();
      expectNoSidewaysScroll("Matches");
    });
  }
});

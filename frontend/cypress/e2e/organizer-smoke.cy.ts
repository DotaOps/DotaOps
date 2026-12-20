/// <reference types="cypress" />

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoOrganizerEmail = String(Cypress.env("DEMO_ORGANIZER_EMAIL"));

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

describe("organizer auth smoke", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("logs in as the seeded demo organizer and opens organizer pages", () => {
    login(demoOrganizerEmail);

    cy.visit("/dashboard");
    cy.get("body").should("contain.text", "DotaOps");
    cy.contains("h1", "Dashboard").should("be.visible");
    // Organizers run tournaments and get no analytics (6 December 2026): no link to it anywhere on the page.
    cy.get('a[href="/analitika"]').should("not.exist");

    cy.visit("/organizator");
    cy.location("pathname").should("eq", "/organizator");
    cy.get("body").should("be.visible");

    cy.visit("/analitika");
    cy.contains("Analytics are for player accounts.", { timeout: 20_000 }).should("be.visible");
    cy.contains("a", "Open organizer").should("have.attr", "href", "/organizator");
  });
  it("opens the right organizer from public Analytics, even without a cached list", () => {
    login(demoOrganizerEmail);
    const slug = "ljubljana-summer-circuit-2026";
    const path = "/turnirji/" + slug;
    const timeout = 30_000;

    cy.visit(path);
    cy.contains('[role="tab"]', /^Analytics$/, { timeout }).click();
    cy.location("search").should("include", "view=analytics");
    cy.intercept("GET", "**/api/organizer/tournaments?*", { body: { data: { items: [] } } });
    cy.contains("a", /^Manage tournament$/, { timeout }).then(($link) => {
      const expected = new URL(($link[0] as HTMLAnchorElement).href);
      const id = expected.searchParams.get("tournamentId");
      expect(id).to.match(/^[a-f0-9-]{36}$/i);
      cy.wrap($link).click();
      cy.location("pathname", { timeout }).should("eq", "/organizator");
      cy.location("search").should("include", "tournamentId=" + id);
      cy.contains("h1", "Ljubljana Summer Circuit 2026", { timeout }).should("be.visible");
      cy.contains('[role="tab"]', /^Matches$/).should("have.attr", "aria-selected", "true");
    });

    cy.go("back");
    cy.location("pathname", { timeout }).should("eq", path);
    cy.contains('[role="tab"]', /^Analytics$/, { timeout }).should("have.attr", "aria-selected", "true");
    cy.go("forward");
    cy.contains('[role="tab"]', /^Groups & bracket$/, { timeout }).click();
    cy.location("search").should("include", "view=bracket");
    cy.reload();
    cy.contains('[role="tab"]', /^Groups & bracket$/, { timeout }).should("have.attr", "aria-selected", "true");
  });
});

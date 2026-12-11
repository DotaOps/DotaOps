/// <reference types="cypress" />

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

describe("login handoff", () => {
  it("leaves the login page straight after sign-in, without the old portal animation", () => {
    cy.clearCookies();
    cy.clearLocalStorage();
    cy.visit("/login");
    cy.get('input[type="email"]').type(demoPlayerEmail);
    cy.get('input[type="password"]').type(demoPassword, { log: false });
    cy.contains("button", /^Login$/).click();
    cy.get(".login-portal-handoff").should("not.exist");
    // The old animation held the page for at least 5.2 s; now the redirect starts as soon as sign-in succeeds.
    cy.location("pathname", { timeout: 10_000 }).should("not.eq", "/login");
  });
});

describe("player auth smoke", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("logs in as the seeded demo player and opens core player pages", () => {
    login(demoPlayerEmail);

    cy.visit("/dashboard");
    cy.get("body").should("contain.text", "DotaOps");

    cy.visit("/ekipe");
    cy.location("pathname").should("eq", "/ekipe");
    cy.get("body").should("be.visible");

    cy.visit("/analitika");
    cy.location("pathname").should("eq", "/analitika");
    cy.get("body").should("be.visible");
  });
});

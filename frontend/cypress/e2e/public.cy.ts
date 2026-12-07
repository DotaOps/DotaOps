/// <reference types="cypress" />

describe("public smoke", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("loads public homepage and public navigation targets", () => {
    cy.visit("/");
    cy.contains("DotaOps").should("be.visible");

    cy.visit("/turnirji");
    cy.location("pathname").should("eq", "/turnirji");
    cy.get("body").should("be.visible");

    cy.visit("/login");
    cy.location("pathname").should("eq", "/login");
    cy.contains(/login to dotaops/i).should("be.visible");
    cy.get('input[type="email"]').should("be.visible");
    cy.get('input[type="password"]').should("be.visible");
    cy.contains("a", "Sign in with Steam").should("be.visible");

    cy.visit("/register");
    cy.location("pathname").should("eq", "/register");
    cy.contains(/^Player$/).should("be.visible");
    cy.contains(/^Organizer$/).should("be.visible");
    cy.contains(/^Team Captain$/).should("not.exist");
  });

  it("returns an HTTP 404 and the tournament not-found view for an unknown slug", () => {
    const url = "/turnirji/dotaops-missing-tournament-e2e";
    cy.request({ url, failOnStatusCode: false }).its("status").should("eq", 404);
    cy.visit(url, { failOnStatusCode: false });
    cy.contains("Tournament not found").should("be.visible");
    cy.contains("a", "Tournaments").should("have.attr", "href", "/turnirji");
  });
});

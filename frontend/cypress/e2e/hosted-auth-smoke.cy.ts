/// <reference types="cypress" />

const destinations = {
  organizer: "/organizator",
  player: "/ekipe"
} as const;

describe("hosted email sign-in", () => {
  for (const role of ["organizer", "player"] as const) {
    it(`signs in as the dedicated ${role} and opens its workspace`, () => {
      const emailKey = `HOSTED_${role.toUpperCase()}_EMAIL`;
      const passwordKey = `HOSTED_${role.toUpperCase()}_PASSWORD`;
      const path = destinations[role];

      cy.env([emailKey, passwordKey]).then((credentials) => {
        const email = credentials[emailKey];
        const password = credentials[passwordKey];
        if (typeof email !== "string" || !email || typeof password !== "string" || !password) {
          throw new Error(`Configure CYPRESS_${emailKey} and CYPRESS_${passwordKey} for the hosted smoke.`);
        }

        cy.visit("/login");
        cy.get('input[type="email"]')
          .should(($input) => {
            expect(Object.keys($input[0]).some((key) => key.startsWith("__reactProps$")), "hydrated").to.eq(true);
          })
          .type(email, { log: false, parseSpecialCharSequences: false });
        cy.get('input[type="password"]').type(password, { log: false, parseSpecialCharSequences: false });
        cy.contains("button", /^Login$/).click();
      });

      cy.window({ timeout: 45_000 }).should((win) => {
        expect(Boolean(win.document.querySelector('.au-form [role="alert"]')), "sign-in error").to.eq(false);
        expect(win.location.pathname).to.eq("/dashboard");
      });
      cy.location("search").should("eq", `?role=${role}`);
      cy.visit(path);
      cy.location("pathname").should("eq", path);
      if (role === "organizer") {
        cy.contains("a", /^New tournament$/, { timeout: 30_000 })
          .should("be.visible")
          .and("have.attr", "href", "/organizator?new=1");
        cy.contains("a", /^New tournament$/).click();
        cy.location("search").should("eq", "?new=1");
        cy.contains("h1", /^New tournament$/).should("be.visible");
        cy.contains("a", /^All tournaments$/).click();
        cy.location("search").should("eq", "");
        cy.contains("h1", /^Organizer$/).should("be.visible");
      } else {
        cy.contains("button", /^Edit team$/).should("be.visible");
      }
    });
  }
});

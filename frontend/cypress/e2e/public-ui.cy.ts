/// <reference types="cypress" />

describe("header", () => {
  // The landing page draws its own header; the other pages get the app shell's. Both must be the same size (#206).
  function headerBox(path: string) {
    cy.visit(path);
    return cy.get("header.pb-header").first().then(($header) => $header[0].getBoundingClientRect());
  }

  for (const [label, width, height] of [["desktop", 1440, 900], ["mobile", 375, 812]] as const) {
    it(`keeps the same height and padding on the landing page and inside the app (${label})`, () => {
      cy.viewport(width, height);
      headerBox("/").then((landing) => {
        cy.get("header.pb-header").first().then(($landing) => {
          const landingPadding = getComputedStyle($landing[0]).paddingLeft;

          for (const path of ["/turnirji", "/stats"]) {
            headerBox(path).then((inner) => {
              expect(inner.height, `${path} header height`).to.be.closeTo(landing.height, 0.5);
              expect(inner.width, `${path} header width`).to.be.closeTo(landing.width, 0.5);
            });
            cy.get("header.pb-header").first().should(($inner) => {
              expect(getComputedStyle($inner[0]).paddingLeft, `${path} header padding`).to.eq(landingPadding);
            });
          }
        });
      });
    });
  }
});

describe("public draft and stats controls", () => {
  it("moves tab focus before selecting the stats panel with the keyboard", () => {
    cy.visit("/stats");
    const tabs = '[aria-label="Stats tables"] [role="tab"]';
    cy.contains(tabs, /^Heroes$/)
      .should(($tab) => {
        expect(Object.keys($tab[0]).some((key) => key.startsWith("__reactProps$")), "hydrated").to.eq(true);
      })
      .focus();

    cy.press(Cypress.Keyboard.Keys.RIGHT);
    cy.focused().should("have.text", "Players").and("have.attr", "aria-selected", "false");
    cy.get(`${tabs}[tabindex="0"]`).should("have.length", 1).and("have.text", "Players");
    cy.location("search").should("eq", "");

    cy.press(Cypress.Keyboard.Keys.HOME);
    cy.focused().should("have.text", "Heroes");
    cy.press(Cypress.Keyboard.Keys.LEFT);
    cy.focused().should("have.text", "Matches");
    cy.press(Cypress.Keyboard.Keys.ENTER);
    cy.location("search").should("eq", "?tab=matches");
    cy.focused().should("have.attr", "aria-selected", "true");
    cy.get('#stats-panel-matches[aria-labelledby="stats-tab-matches"]').should("be.visible");
    cy.get("#stats-panel-heroes").should("not.be.visible");
  });

  it("explains model coverage during search and renders empty slots without buttons", () => {
    cy.visit("/draft-simulation");
    cy.get('[aria-label="Draft"] .ds-slot.is-empty').should("have.length", 10);
    cy.get('[aria-label="Draft"] .ds-slots button').should("not.exist");
    cy.get('#draft-hero-coverage').should("contain.text", "This model version supports");
    cy.get(".ds-result").should("not.contain.text", "Model v");
    cy.get('[aria-label="Search heroes"]')
      .should("have.attr", "aria-describedby", "draft-hero-coverage")
      .type("no-such-dota-hero");
    cy.contains('[role="status"]', "No hero matches").should("be.visible");

    cy.contains('[aria-label="Draft"] button', "Team B").click().should("have.attr", "aria-pressed", "true");
    cy.get('[aria-label="Search heroes"]').clear().type("Axe");
    cy.contains("button.ds-tile", /^Axe$/).click();
    cy.get('button[aria-label="Remove Axe"]').should("exist").click();
    cy.get('[aria-label="Draft"] .ds-slot.is-empty').should("have.length", 10);
  });

  it("allows a full draft with Hoodwink and waits for a supported roster before requesting an estimate", () => {
    cy.intercept("POST", "/api/draft-simulation/predict").as("prediction");
    cy.visit("/draft-simulation");

    const pick = (name: string) => {
      cy.get('[aria-label="Search heroes"]').clear().type(name);
      cy.contains("button.ds-tile .ds-tile-name", new RegExp(`^${name}$`)).closest("button").click();
    };

    cy.get('[aria-label="Search heroes"]').type("Hoodwink");
    cy.contains("button.ds-tile", "Hoodwink").should("contain.text", "No prediction").click();
    cy.contains("Prediction unavailable").should("be.visible");
    cy.contains("This model cannot estimate drafts that include Hoodwink.").should("be.visible");

    for (const hero of [
      "Anti-Mage", "Bane", "Bloodseeker", "Crystal Maiden", "Drow Ranger", "Earthshaker", "Juggernaut", "Mirana", "Shadow Fiend"
    ]) {
      pick(hero);
    }

    cy.get(".ds-slot.is-empty").should("not.exist");
    cy.get("@prediction.all").should("have.length", 0);
    cy.get("button[aria-label='Remove Hoodwink']").click();
    pick("Axe");

    cy.wait("@prediction").its("response.statusCode").should("eq", 200);
    cy.get('.ds-split[aria-label$="% win estimate"]').should("be.visible");
  });
});

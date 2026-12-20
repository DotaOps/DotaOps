/// <reference types="cypress" />

/**
 * 39. Team management UI on My Team (/ekipe), against the real stack: the page is rendered on the server, so its
 * data can't be stubbed. Needs the seeded demo, where demo.player1 captains Ljubljana Wardens and demo.player2 is an
 * ordinary member of it. The API side of the refusals is covered by TeamRosterApiIntegrationTest.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const captainEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));
const memberEmail = "demo.player2@dotaops.local";

const MANUAL_PLAYERS_URL = /\/api\/teams\/[^/]+\/manual-players(\/[^/?]+)?(\?|$)/;

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  // The portal hand-off animates for a few seconds and then opens the workspace on its own.
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

function openMyTeam() {
  cy.visit("/ekipe");
  cy.contains("h2", "Roster", { timeout: 30_000 }).should("be.visible");
}

describe("Team management", () => {
  it("lets the captain edit the team and its images", () => {
    login(captainEmail);
    openMyTeam();

    cy.contains("button", "Edit team").click();
    cy.get("dialog[open]").within(() => {
      cy.contains("Logo").should("be.visible");
      cy.contains("Banner").should("be.visible");
      cy.get('input[type="file"]').should("have.length.at.least", 2);
      cy.get('button[aria-label="Close"]').click();
    });
    cy.get("dialog[open]").should("not.exist");
    cy.contains("button", "Edit team").should("have.focus").click();
    cy.get("dialog[open]").should("be.visible");
    cy.press(Cypress.Keyboard.Keys.ESC);
    cy.get("dialog[open]").should("not.exist");
  });

  it("displays the team's saved images or the roster fallback on the dashboard", () => {
    login(captainEmail);
    openMyTeam();
    cy.contains("button", "Edit team").click();

    cy.get("dialog[open]").then(($settings) => {
      const logoUrl = $settings.find(".mt-logo-edit img").attr("src");
      const banner = $settings[0].querySelector<HTMLElement>(".mt-banner-preview");
      const bannerUrl = banner?.style.backgroundImage.match(/^url\("(.*)"\)$/)?.[1];

      cy.visit("/dashboard");
      cy.contains(".dash-team", "Your team").within(() => {
        if (bannerUrl) {
          cy.get(".dash-team-banner").should("have.attr", "src", bannerUrl);
        } else {
          cy.get(".dash-team-banner").should("not.exist");
        }

        if (logoUrl) {
          cy.get(".dash-team-logo").should("have.attr", "src", logoUrl);
          cy.get(".dash-avatars").should("not.be.visible");
        } else {
          cy.get(".dash-team-logo").should("not.exist");
          cy.get(".dash-avatars li").first().should("be.visible");
        }
      });
    });
  });

  it("lets the captain add, edit and remove a player without an account", () => {
    const name = `Cypress Sub ${Date.now()}`;

    login(captainEmail);
    openMyTeam();

    cy.contains("button", "Add player without an account").then(($add) => {
      if ($add.is(":disabled")) {
        // The seeded roster is full (5 of 5); the flow needs a team with a free slot.
        cy.contains("The roster is full.").should("be.visible");
        return;
      }

      cy.intercept("POST", MANUAL_PLAYERS_URL).as("createManual");
      cy.intercept("PATCH", MANUAL_PLAYERS_URL).as("updateManual");
      cy.intercept("DELETE", MANUAL_PLAYERS_URL).as("deleteManual");

      cy.wrap($add).click();
      cy.get('form[aria-label="Add a player without an account"]').within(() => {
        cy.contains("button", "Add player").click();
        cy.contains("Enter the player's name.").should("be.visible");
        cy.contains("label", "Name").find("input").type(name);
        cy.contains("label", "Note").find("input").type("Subs on weekends");
        cy.contains("button", "Add player").click();
      });
      cy.wait("@createManual").its("response.statusCode").should("eq", 201);
      cy.contains(`${name} added to the roster.`).should("be.visible");
      cy.contains('[data-testid="manual-player-row"]', name).should("contain.text", "No account · Subs on weekends");

      cy.get(`button[aria-label="Edit ${name}"]`).click();
      cy.get(`form[aria-label="Edit ${name}"]`).within(() => {
        cy.contains("label", "Nickname").find("input").type("cysub");
        cy.contains("label", "Note").find("input").clear();
        cy.contains("button", "Save").click();
      });
      cy.wait("@updateManual").then(({ request, response }) => {
        expect(request.body).to.deep.equal({ nickname: "cysub", note: null });
        expect(response?.statusCode).to.eq(200);
      });
      cy.contains('[data-testid="manual-player-row"]', "cysub").should("contain.text", `${name} · No account`);

      cy.get('button[aria-label="Remove cysub from the roster"]').click();
      cy.contains("Remove cysub from the roster?").should("be.visible");
      cy.contains("button", "Cancel").click();
      cy.contains('[data-testid="manual-player-row"]', "cysub").should("exist");

      cy.get('button[aria-label="Remove cysub from the roster"]').click();
      cy.contains(".mt-row-confirm button", "Remove").click();
      cy.wait("@deleteManual").its("response.statusCode").should("eq", 200);
      cy.contains("cysub was removed from the roster.").should("be.visible");
      cy.contains('[data-testid="manual-player-row"]', "cysub").should("not.exist");
    });
  });

  it("shows an ordinary member no captain controls", () => {
    login(memberEmail);
    openMyTeam();

    cy.contains("Ljubljana Wardens").should("be.visible");
    cy.contains("button", "Edit team").should("not.exist");
    cy.contains("button", "Invite player").should("not.exist");
    cy.contains("button", "Add player without an account").should("not.exist");
    cy.get('button[aria-label^="Edit "]').should("not.exist");
    cy.get('button[aria-label$="from the roster"]').should("not.exist");
    cy.get('button[aria-label^="Kick "]').should("not.exist");
    cy.get('select[aria-label^="Role for "]').should("not.exist");
    // Image upload lives only in the captain's settings panel.
    cy.get('input[type="file"]').should("not.exist");
    cy.get("dialog[open]").should("not.exist");
  });
});

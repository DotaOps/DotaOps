/// <reference types="cypress" />

/**
 * "Import my recent matches" on the player's analytics overview (plan section 3.2). The /me/match-imports API is
 * stubbed with a small in-memory fake, so the flow runs without the worker or OpenDota. Needs the seeded demo player.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

type FakeOwnImport = {
  completedAt: string | null;
  createdAt: string;
  detail: "full" | "basic" | "waiting_for_parse" | null;
  dotaMatchId: string;
  errorCode: string | null;
  gameStartedAt: string | null;
  id: string;
  parseOutcome: string | null;
  status: "QUEUED" | "PROCESSING" | "READY" | "ERROR";
};

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

function row(index: number, status: FakeOwnImport["status"], detail: FakeOwnImport["detail"]): FakeOwnImport {
  return {
    completedAt: status === "READY" ? new Date().toISOString() : null,
    createdAt: new Date().toISOString(),
    detail,
    dotaMatchId: `81000000${index}`,
    errorCode: status === "ERROR" ? "MATCH_NOT_FOUND" : null,
    gameStartedAt: new Date(Date.now() - index * 3_600_000).toISOString(),
    id: `00000000-0000-4000-8000-00000000000${index}`,
    parseOutcome: null,
    status
  };
}

describe("player own match imports", () => {
  let rows: FakeOwnImport[];
  let found: number;

  beforeEach(() => {
    rows = [];
    found = 3;
    cy.clearCookies();
    cy.clearLocalStorage();

    cy.intercept("GET", "**/api/me/match-imports", (request) => {
      request.reply({ data: rows });
    }).as("listImports");
    cy.intercept("GET", "**/api/me/analytics/history*", (request) => {
      const games = rows.filter((entry) => entry.status === "READY").map((entry) => ({
        dotaMatchId: entry.dotaMatchId, matchGameId: entry.id, parsed: true, won: true
      }));
      request.reply({ data: { page: 0, size: 20, total: games.length, withDetails: games.length, games } });
    });
    cy.intercept("POST", "**/api/me/match-imports/recent", (request) => {
      if (found > 0) {
        rows = [row(1, "QUEUED", "waiting_for_parse"), row(2, "READY", "full"), row(3, "ERROR", null)];
      }
      request.reply({ statusCode: 202, body: { data: { alreadyImported: 0, found, queued: found, requeued: 0 } } });
    }).as("importRecent");
  });

  it("queues recent games and shows how much of each game is available", () => {
    login(demoPlayerEmail);
    cy.visit("/analitika");

    cy.contains("No saved games yet.", { timeout: 30_000 }).should("be.visible");
    cy.contains("button", "Import my recent matches").click();
    cy.wait("@importRecent");

    cy.contains("Found 3 recent games. 3 queued for import.").should("be.visible");
    cy.contains("Match 810000001").should("be.visible");
    cy.contains("Waiting for OpenDota to parse the replay.").should("be.visible");
    cy.contains("li", "Match 810000002").should("contain", "Full stats");
    cy.contains("OpenDota doesn't have this game.").should("be.visible");
  });

  it("explains how to expose match data when OpenDota lists no games", () => {
    found = 0;
    login(demoPlayerEmail);
    cy.visit("/analitika");
    // The header is rendered on the server; wait until the page has loaded the imports in the browser before clicking.
    cy.wait("@listImports", { timeout: 30_000 });

    cy.contains("button", "Import my recent matches").click();
    cy.wait("@importRecent");

    cy.contains("OpenDota shows no public games for your account.").should("be.visible");
    cy.contains("Expose Public Match Data").should("be.visible");
  });
});

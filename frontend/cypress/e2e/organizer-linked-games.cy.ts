/// <reference types="cypress" />

/**
 * Organizer import UI for games linked to a series (#157). The organizer's own tournament list is real; the
 * matches list and the /games API are stubbed with a small in-memory fake, so every import state can be shown
 * without the worker or OpenDota. Needs a seeded organizer with at least one tournament.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoOrganizerEmail = String(Cypress.env("DEMO_ORGANIZER_EMAIL"));

const matchId = "11111111-1111-4111-8111-111111111111";
const teamA = { id: "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa", name: "Radiant Rascals" };
const teamB = { id: "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb", name: "Dire Wolves" };

type FakeImport = {
  attemptCount: number;
  errorCode: string | null;
  errorMessage: string | null;
  id: string;
  nextAttemptAt: string | null;
  status: "QUEUED" | "PROCESSING" | "READY" | "ERROR";
  updatedAt: string;
};

type FakeGame = {
  direTeamId: string | null;
  dotaMatchId: string;
  durationSeconds: number | null;
  gameId: string;
  gameNumber: number;
  matchId: string;
  matchImport: FakeImport;
  radiantTeamId: string | null;
  sideSource: string | null;
  startedAt: string | null;
  status: string;
  winnerTeamId: string | null;
};

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

function queued(id: string): FakeImport {
  return {
    attemptCount: 0,
    errorCode: null,
    errorMessage: null,
    id,
    nextAttemptAt: null,
    status: "QUEUED",
    updatedAt: new Date().toISOString()
  };
}

function game(gameNumber: number, dotaMatchId: string): FakeGame {
  return {
    direTeamId: null,
    dotaMatchId,
    durationSeconds: null,
    gameId: `00000000-0000-4000-8000-00000000000${gameNumber}`,
    gameNumber,
    matchId,
    matchImport: queued(`99999999-0000-4000-8000-00000000000${gameNumber}`),
    radiantTeamId: null,
    sideSource: null,
    startedAt: null,
    status: "scheduled",
    winnerTeamId: null
  };
}

describe("organizer linked games", () => {
  let games: FakeGame[];

  beforeEach(() => {
    games = [];
    cy.clearCookies();
    cy.clearLocalStorage();

    cy.intercept("GET", "**/api/public/stats/filters", {
      body: { data: { teams: [{ ...teamA, slug: "radiant-rascals" }], tournaments: [], patches: [], heroes: [] } }
    });

    cy.intercept("GET", "**/api/organizer/tournaments/*/matches", (request) => {
      const tournamentId = request.url.split("/organizer/tournaments/")[1].split("/")[0];
      request.reply({
        data: [
          {
            bestOf: 3,
            id: matchId,
            roundName: "Grand final",
            roundNumber: 1,
            scoreA: 0,
            scoreB: 0,
            status: "scheduled",
            teamAId: teamA.id,
            teamAName: teamA.name,
            teamBId: teamB.id,
            teamBName: teamB.name,
            tournamentId
          }
        ]
      });
    }).as("matches");

    cy.intercept("GET", `**/api/organizer/matches/${matchId}/games`, (request) => {
      request.reply({ data: games });
    }).as("listGames");

    cy.intercept("POST", `**/api/organizer/matches/${matchId}/games`, (request) => {
      const body = request.body as { dotaMatchId: string; gameNumber: number | null; radiantTeamId: string | null };

      if (games.some((item) => item.dotaMatchId === body.dotaMatchId)) {
        request.reply({ statusCode: 409, body: { message: "This OpenDota game is already linked as game 1." } });
        return;
      }

      const created = game(body.gameNumber ?? games.length + 1, body.dotaMatchId);
      games.push(created);
      request.reply({ statusCode: 201, body: { data: created } });
    }).as("linkGame");

    cy.intercept("POST", `**/api/organizer/matches/${matchId}/games/series`, (request) => {
      const ids = (request.body as { dotaMatchIds: string[] }).dotaMatchIds;
      const highest = games.reduce((max, item) => Math.max(max, item.gameNumber), 0);
      const created = ids.map((id, index) => game(highest + index + 1, id));
      games.push(...created);
      request.reply({ statusCode: 201, body: { data: created } });
    }).as("linkSeries");

    cy.intercept("PUT", `**/api/organizer/matches/${matchId}/games/*/sides`, (request) => {
      const gameNumber = Number(request.url.split("/games/")[1].split("/")[0]);
      const target = games.find((item) => item.gameNumber === gameNumber);
      const radiantTeamId = (request.body as { radiantTeamId: string }).radiantTeamId;

      if (target) {
        target.radiantTeamId = radiantTeamId;
        target.direTeamId = radiantTeamId === teamA.id ? teamB.id : teamA.id;
        target.sideSource = "organizer";
        target.matchImport = queued(target.matchImport.id);
      }

      request.reply({ body: { data: target } });
    }).as("pickSides");

    cy.intercept("DELETE", `**/api/organizer/matches/${matchId}/games/*`, (request) => {
      const gameNumber = Number(request.url.split("/games/")[1]);
      games = games.filter((item) => item.gameNumber !== gameNumber);
      request.reply({ statusCode: 204 });
    }).as("unlink");

    cy.intercept("POST", "**/api/match-imports/*/retry", (request) => {
      const importId = request.url.split("/match-imports/")[1].split("/")[0];
      const target = games.find((item) => item.matchImport.id === importId);

      if (target) {
        target.matchImport = queued(importId);
      }

      request.reply({ body: { data: { dotaMatchId: target?.dotaMatchId ?? "", events: [], id: importId, status: "queued" } } });
    }).as("retry");
  });

  it("links games, follows their imports, picks sides, retries and unlinks", () => {
    login(demoOrganizerEmail);

    cy.visit("/organizator");
    cy.get('a[href*="tournamentId="]', { timeout: 20_000 })
      .first()
      .invoke("attr", "href")
      .then((href) => {
        cy.visit(String(href).replace(/view=[a-z-]+/, "view=matches"));
      });

    cy.wait("@matches");
    cy.contains('.org-match-summary a[target="_blank"]', teamA.name)
      .should("have.attr", "href", "/stats/teams/radiant-rascals");
    cy.contains(".org-match-summary", teamA.name).find(".org-match-toggle").click();
    cy.wait("@listGames");
    cy.contains("No games linked yet.").should("be.visible");

    // One game: client-side validation first, then a link with an explicit game number.
    cy.get('input[aria-label="Dota match ID"]').first().type("12ab");
    cy.contains("Match IDs are digits only.").should("be.visible");
    cy.contains("button", "Link game").should("be.disabled");
    cy.get('input[aria-label="Dota match ID"]').first().clear().type("7891234567");
    cy.contains("button", "Link game").click();
    cy.wait("@linkGame").its("request.body").should("deep.include", { dotaMatchId: "7891234567", gameNumber: 1 });
    cy.contains("li.org-game", "Game 1").within(() => {
      cy.contains("Queued");
      cy.contains("Waiting for the import worker");
    });

    // A 409 from the backend is shown as its human message.
    cy.get('input[aria-label="Dota match ID"]').first().type("7891234567");
    cy.contains("button", "Link game").click();
    cy.wait("@linkGame");
    cy.contains('[role="alert"]', "already linked as game 1").should("be.visible");

    // Several games: duplicates are caught before the request.
    cy.contains('[role="tab"]', "Several games").click();
    cy.get('textarea[aria-label="Dota match IDs in playing order"]').type("7891230002\n7891230002");
    cy.contains("Match 7891230002 is listed twice.").should("be.visible");
    cy.get('textarea[aria-label="Dota match IDs in playing order"]').clear().type("7891230002\n7891230003");
    cy.contains("Becomes games 2, 3").should("be.visible");
    cy.contains("button", "Link 2 games").click();
    cy.wait("@linkSeries").its("request.body.dotaMatchIds").should("deep.equal", ["7891230002", "7891230003"]);
    cy.contains("3 of 3 linked to OpenDota").should("be.visible");
    cy.get('input[aria-label="Dota match ID"]').should("not.exist");

    // The worker finishes: game 1 imported, game 2 needs sides, game 3 hit an OpenDota error.
    cy.then(() => {
      games[0].matchImport.status = "READY";
      games[0].radiantTeamId = teamA.id;
      games[0].direTeamId = teamB.id;
      games[0].winnerTeamId = teamA.id;
      games[0].sideSource = "roster";
      games[0].durationSeconds = 2531;
      games[1].matchImport = {
        ...games[1].matchImport,
        errorCode: "SIDE_RESOLUTION_FAILED",
        errorMessage: "internal resolver text",
        status: "ERROR"
      };
      games[2].matchImport = {
        ...games[2].matchImport,
        errorCode: "PROVIDER_UNAVAILABLE",
        errorMessage: "OpenDota HTTP 503 body",
        status: "ERROR"
      };
    });

    // Polling (every 4 s while an import is queued) picks the changes up.
    cy.contains("li.org-game", "Game 1", { timeout: 12_000 }).within(() => {
      cy.contains("Imported");
      cy.contains(`Radiant ${teamA.name}`);
      cy.contains("from the registered rosters");
      cy.contains(`${teamA.name} won`);
      cy.contains("42:11");
    });
    cy.contains("li.org-game", "Game 2").within(() => {
      cy.contains("Failed");
      cy.contains("couldn't tell which team played Radiant");
      cy.root().should("not.contain", "SIDE_RESOLUTION_FAILED").and("not.contain", "internal resolver text");
      cy.contains("button", teamB.name).click();
    });
    cy.wait("@pickSides").its("request.body").should("deep.equal", { radiantTeamId: teamB.id });
    cy.contains("li.org-game", "Game 2").within(() => {
      cy.contains("Queued");
      cy.contains("picked by an organizer");
    });

    cy.contains("li.org-game", "Game 3").within(() => {
      cy.contains("OpenDota is temporarily unavailable.");
      cy.root().should("not.contain", "PROVIDER_UNAVAILABLE").and("not.contain", "503");
      cy.contains("button", "Retry").click();
    });
    cy.wait("@retry");
    cy.contains("li.org-game", "Game 3").contains("Queued");

    // Unlink asks first, then frees the game for a new link.
    cy.contains("li.org-game", "Game 3").within(() => {
      cy.contains("button", /^Unlink$/).click();
      cy.contains("Its imported player stats are removed too.");
      cy.contains("button", "Unlink game").click();
    });
    cy.wait("@unlink");
    cy.contains("2 of 3 linked to OpenDota").should("be.visible");
    cy.get('select[aria-label="Game number"]').should("have.value", "3");
  });
});

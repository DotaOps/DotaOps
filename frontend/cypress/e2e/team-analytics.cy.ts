/// <reference types="cypress" />

/**
 * Team Analytics V1 (#169) on the player's Team tab. `/me/team/analytics` (which team) and `/teams/{id}/analytics`
 * (the numbers) are stubbed to the contract in docs/reference/team-analytics-api.md. Needs the seeded demo player.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

const TEAM_ID = "11111111-1111-4111-8111-111111111111";
const CURRENT_TEAM_URL = /\/api\/me\/team\/analytics(\?|$)/;
const TEAM_ANALYTICS_URL = /\/api\/teams\/11111111-1111-4111-8111-111111111111\/analytics(\?|$)/;

type Json = Record<string, unknown>;

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.contains("button", /^Skip$/, { timeout: 20_000 }).click({ force: true });
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

function teamAnalytics(state: "EMPTY" | "OK", overrides: Json = {}): Json {
  const empty = state === "EMPTY";

  return {
    asOf: "2026-12-04T17:00:00Z",
    coverage: {
      games: empty ? 0 : 21, incompleteGames: 0, missingPlayedAt: 0, series: empty ? 0 : 8, unknownOutcome: 0,
      unlinkedPlayerRows: 0
    },
    form: empty
      ? { games: 0, losses: 0, results: [], winRate: null, wins: 0 }
      : { games: 10, losses: 6, results: ["L", "L", "W", "W", "L", "L", "L", "W", "W", "L"], winRate: 40, wins: 4 },
    heroPool: empty
      ? []
      : [{ dotaHeroId: 123, games: 10, heroId: "hero-1", iconUrl: null, losses: 4, name: "Hoodwink", players: 2, winRate: 60, wins: 6 }],
    minimumSample: 5,
    players: empty
      ? []
      : [
          {
            avgGpm: 520, avgXpm: 610, currentMember: true, displayName: "Boxi", firstPlayedAt: null, games: 21, heroes: 9,
            kda: 3.4, lastPlayedAt: "2026-09-14T18:00:00Z", losses: 10, profileId: "p-1", winRate: 52.38, wins: 11
          },
          {
            avgGpm: 480, avgXpm: 590, currentMember: false, displayName: "Nisha", firstPlayedAt: null, games: 21, heroes: 8,
            kda: 4.1, lastPlayedAt: "2026-09-14T18:00:00Z", losses: 10, profileId: "p-2", winRate: 52.38, wins: 11
          }
        ],
    scope: { access: "member", from: null, heroId: null, to: null, tournamentId: null },
    series: empty
      ? []
      : [
          {
            bestOf: 3, gamesInScope: 3, gamesWon: 2, matchId: "match-1", opponentId: "team-2", opponentName: "Team Falcons",
            playedAt: "2026-09-12T18:00:00Z", result: "WON", roundName: "Upper bracket", scoreAgainst: 1, scoreFor: 2,
            tournamentId: "t-1", tournamentName: "The International 2026"
          }
        ],
    state,
    summary: empty
      ? {
          avgDurationSeconds: null, avgTeamDeaths: null, avgTeamKills: null, games: 0, losses: 0, seriesLost: 0,
          seriesPlayed: 0, seriesWinRate: null, seriesWon: 0, winRate: null, wins: 0
        }
      : {
          avgDurationSeconds: 2634, avgTeamDeaths: 24.1, avgTeamKills: 25.3, games: 21, losses: 10, seriesLost: 3,
          seriesPlayed: 8, seriesWinRate: 62.5, seriesWon: 5, winRate: 52.38, wins: 11
        },
    team: { id: TEAM_ID, logoUrl: null, name: "Team Liquid", tag: "TL" },
    tournaments: [],
    ...overrides
  };
}

describe("team analytics", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
    cy.intercept("GET", CURRENT_TEAM_URL, {
      body: {
        data: {
          recentTeamMatches: [],
          rosterPerformance: [],
          team: { captainNickname: null, captainProfileId: null, id: TEAM_ID, name: "Team Liquid", slug: "team-liquid", tag: "TL" },
          teamSummary: []
        }
      }
    }).as("currentTeam");
    cy.intercept("GET", /\/api\/me\/match-imports(\?|$)/, { body: { data: [] } });
  });

  it("shows the team's numbers and marks players who have left", () => {
    cy.intercept("GET", TEAM_ANALYTICS_URL, { body: { data: teamAnalytics("OK") } }).as("teamAnalytics");
    login(demoPlayerEmail);
    cy.visit("/analitika?tab=team");

    cy.wait("@teamAnalytics", { timeout: 30_000 });
    cy.contains("Team Liquid (TL)").should("be.visible");
    cy.get('[data-testid="team-analytics-stats"]').should("contain", "21").and("contain", "52.4%").and("contain", "5–3");
    cy.get('[data-testid="team-form-strip"] li').should("have.length", 10);
    cy.get('[data-testid="team-players"]').contains("tr", "Nisha").should("contain", "Former");
    cy.get('[data-testid="team-players"]').contains("tr", "Boxi").should("not.contain", "Former");
    cy.get('[data-testid="team-hero-pool"]').should("contain", "Hoodwink");
    cy.get('[data-testid="team-series"]').should("contain", "vs Team Falcons 2–1").and("contain", "Won");
  });

  it("says which games are left out of a partial picture", () => {
    const partial = teamAnalytics("OK", {
      coverage: { games: 21, incompleteGames: 2, missingPlayedAt: 0, series: 8, unknownOutcome: 1, unlinkedPlayerRows: 0 },
      state: "PARTIAL"
    });
    cy.intercept("GET", TEAM_ANALYTICS_URL, { body: { data: partial } }).as("teamAnalytics");
    login(demoPlayerEmail);
    cy.visit("/analitika?tab=team");

    cy.wait("@teamAnalytics", { timeout: 30_000 });
    cy.contains("Some games are left out.")
      .parent()
      .should("contain", "1 game has no result yet")
      .and("contain", "2 games are missing player data");
  });

  it("sends the time and tournament filters and shows an empty state", () => {
    const tournamentId = "22222222-2222-4222-8222-222222222222";
    cy.intercept("GET", TEAM_ANALYTICS_URL, { body: { data: teamAnalytics("EMPTY") } }).as("teamAnalytics");
    login(demoPlayerEmail);
    cy.visit(`/analitika?tab=team&tournamentId=${tournamentId}`);

    cy.wait("@teamAnalytics", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.get("tournamentId")).to.eq(tournamentId);
    });
    cy.get('[data-testid="team-analytics-empty"]').should("contain", "No team games for the selected filters.");
  });

  it("explains a refused request and retries", () => {
    let calls = 0;
    cy.intercept("GET", TEAM_ANALYTICS_URL, (request) => {
      calls += 1;
      request.reply(
        calls === 1
          ? { body: { code: "FORBIDDEN", message: "x", status: 403 }, statusCode: 403 }
          : { body: { data: teamAnalytics("OK") } }
      );
    }).as("teamAnalytics");
    login(demoPlayerEmail);
    cy.visit("/analitika?tab=team");

    cy.contains("You can only see analytics for your own team", { timeout: 30_000 }).should("be.visible");
    cy.contains("button", "Try again").click();
    cy.get('[data-testid="team-analytics-stats"]').should("contain", "21");
  });
});

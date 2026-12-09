/// <reference types="cypress" />

/**
 * Benchmarks (#165): the personal panel on the overview and the "Benchmarks by position" panel on the Team tab.
 * Both endpoints are stubbed to the contract in docs/reference/analytics-benchmarks.md. Needs the seeded demo player.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

const TEAM_ID = "11111111-1111-4111-8111-111111111111";
const PERSONAL_URL = /\/api\/me\/analytics\/benchmarks(\?|$)/;
const TEAM_ANALYTICS_URL = /\/api\/teams\/11111111-1111-4111-8111-111111111111\/analytics(\?|$)/;
const TEAM_BENCHMARKS_URL = /\/api\/teams\/11111111-1111-4111-8111-111111111111\/benchmarks(\?|$)/;

type Json = Record<string, unknown>;

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.contains("button", /^Skip$/, { timeout: 20_000 }).click({ force: true });
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

function personalBenchmarks(state: "EMPTY" | "OK"): Json {
  const metric = (key: string, games: number, percentile: number | null, medianValue: number | null) => ({
    games,
    key,
    medianValue,
    percentile,
    state: percentile === null ? "INSUFFICIENT_DATA" : "OK"
  });

  return {
    asOf: "2026-12-04T20:00:00Z",
    cohort: "All players on the same hero, as computed by OpenDota at import time",
    gamesInWindow: state === "EMPTY" ? 0 : 20,
    gamesWithoutBenchmarks: state === "EMPTY" ? 0 : 3,
    metrics:
      state === "EMPTY"
        ? []
        : [metric("gold_per_min", 20, 72, 612), metric("deaths_per_min", 20, 63, 0.14), metric("tower_damage", 3, null, 1099)],
    minimumGames: 5,
    state,
    window: 20
  };
}

function teamMetric(key: string, value: number, percentile: number | null, cohortMedian: number | null, higherIsBetter = true) {
  return {
    cohortMedian,
    cohortSize: 16,
    games: 21,
    higherIsBetter,
    key,
    percentile,
    state: percentile === null ? "INSUFFICIENT_DATA" : "OK",
    value
  };
}

const teamBenchmarks: Json = {
  asOf: "2026-12-04T20:00:00Z",
  cohort: "Players at the same position in The International 2026 with at least 5 games",
  minimumCohort: 8,
  minimumGames: 5,
  players: [
    {
      currentMember: true,
      displayName: "m1CKe",
      games: 21,
      metrics: [teamMetric("gold_per_min", 717.8, 34, 744.47), teamMetric("deaths_per_min", 0.09, 34, 0.08, false)],
      position: 1,
      profileId: "p-1"
    },
    {
      currentMember: false,
      displayName: "Nisha",
      games: 21,
      metrics: [teamMetric("gold_per_min", 638.66, 59, 635.54), teamMetric("deaths_per_min", 0.11, null, null, false)],
      position: 2,
      profileId: "p-2"
    }
  ],
  scope: { access: "member", from: null, to: null, tournamentId: null, tournamentName: "The International 2026" },
  team: { id: TEAM_ID, name: "Team Liquid" }
};

const teamAnalytics: Json = {
  asOf: "2026-12-04T17:00:00Z",
  coverage: { games: 21, missingPlayedAt: 0, series: 8, unknownOutcome: 0, unlinkedPlayerRows: 0 },
  form: { games: 1, losses: 0, results: ["W"], winRate: 100, wins: 1 },
  heroPool: [],
  minimumSample: 5,
  players: [],
  scope: { access: "member", from: null, heroId: null, to: null, tournamentId: null },
  series: [],
  state: "OK",
  summary: {
    avgDurationSeconds: 2634, avgTeamDeaths: 24.1, avgTeamKills: 25.3, games: 21, losses: 10, seriesLost: 3,
    seriesPlayed: 8, seriesWinRate: 62.5, seriesWon: 5, winRate: 52.38, wins: 11
  },
  team: { id: TEAM_ID, logoUrl: null, name: "Team Liquid", tag: "TL" },
  tournaments: []
};

describe("benchmarks", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
    cy.intercept("GET", /\/api\/me\/match-imports(\?|$)/, { body: { data: [] } });
  });

  it("shows the personal percentiles, a not-enough-data row and switches the window", () => {
    cy.intercept("GET", PERSONAL_URL, { body: { data: personalBenchmarks("OK") } }).as("personal");
    login(demoPlayerEmail);
    cy.visit("/analitika");

    cy.wait("@personal", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.get("window")).to.eq("20");
    });
    cy.get('[data-testid="personal-benchmarks"]').contains("tr", "GPM").should("contain", "612").and("contain", "72%");
    cy.get('[data-testid="personal-benchmarks"]').contains("tr", "Deaths / min").should("contain", "63%");
    cy.get('[data-testid="personal-benchmarks"]')
      .contains("tr", "Tower damage")
      .should("contain", "Not enough data (3 of 5 games)")
      .and("contain", "1,099");
    cy.get('[data-testid="personal-benchmarks-sample"]').should("contain", "20 games used").and("contain", "3 older");

    cy.contains("button", "Last 50").click();
    cy.wait("@personal").then((call) => {
      expect(new URL(call.request.url).searchParams.get("window")).to.eq("50");
    });
  });

  it("explains an empty personal benchmark", () => {
    cy.intercept("GET", PERSONAL_URL, { body: { data: personalBenchmarks("EMPTY") } }).as("personal");
    login(demoPlayerEmail);
    cy.visit("/analitika");

    cy.wait("@personal", { timeout: 30_000 });
    cy.get('[data-testid="personal-benchmarks-empty"]').should("contain", "None of your games has benchmarks yet.");
  });

  it("ranks the team's players by position and keeps small groups without a percentile", () => {
    cy.intercept("GET", /\/api\/me\/team\/analytics(\?|$)/, {
      body: {
        data: {
          recentTeamMatches: [],
          rosterPerformance: [],
          team: { captainNickname: null, captainProfileId: null, id: TEAM_ID, name: "Team Liquid", slug: "team-liquid", tag: "TL" },
          teamSummary: []
        }
      }
    });
    cy.intercept("GET", TEAM_ANALYTICS_URL, { body: { data: teamAnalytics } }).as("teamAnalytics");
    cy.intercept("GET", TEAM_BENCHMARKS_URL, { body: { data: teamBenchmarks } }).as("teamBenchmarks");
    login(demoPlayerEmail);
    cy.visit("/analitika?tab=team");

    cy.wait("@teamBenchmarks", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.has("heroId")).to.eq(false);
    });
    cy.get('[data-testid="team-benchmarks-cohort"]').should("contain", "The International 2026");
    cy.get('[data-testid="team-benchmarks"]').contains("tr", "m1CKe").should("contain", "carries").and("contain", "34%");
    cy.get('[data-testid="team-benchmarks"]').contains("tr", "m1CKe").should("contain", "of 16 carries");
    cy.get('[data-testid="team-benchmarks"]').contains("tr", "Nisha").should("contain", "Former").and("contain", "59%");

    cy.contains("label", "Metric").find("select").select("deaths_per_min");
    cy.get('[data-testid="team-benchmarks"]').contains("tr", "Nisha").should("contain", "Not enough data");
    cy.get('[data-testid="team-benchmarks"]').contains("tr", "m1CKe").should("contain", "34%");
  });
});

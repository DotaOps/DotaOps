/// <reference types="cypress" />

/**
 * Insight feed (35. Implementiraj confidence-aware Insight Feed): the Insights tab of /analitika and the panel above
 * Team Analytics. The feeds are stubbed to the contract in docs/reference/insights.md. Needs the seeded demo player.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

const TEAM_ID = "11111111-1111-4111-8111-111111111111";
const HERO_ID = "22222222-2222-4222-8222-222222222222";
const PERSONAL_URL = /\/api\/me\/analytics\/insights\/v2(\?|$)/;
const TEAM_INSIGHTS_URL = /\/api\/teams\/11111111-1111-4111-8111-111111111111\/insights(\?|$)/;

type Json = Record<string, unknown>;

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

const personalFeed: Json = {
  asOf: "2026-12-08T12:00:00Z",
  confidenceMethod: "confidence-v1",
  insights: [
    {
      baseline: { from: "2026-11-01T10:00:00Z", games: 15, label: "Your 15 games before them", to: "2026-11-20T10:00:00Z", value: 40.0 },
      confidence: {
        comparisons: 5,
        completenessFactor: 1.0,
        level: "HIGH",
        requiredZ: 2.33,
        sampleFactor: 1.0,
        score: 0.94,
        stabilityFactor: 0.94,
        test: "two-proportion",
        z: 3.21
      },
      coverage: { gamesInScope: 30, gamesWithValue: 30, ratio: 1.0 },
      delta: 33.3,
      direction: "HIGHER",
      id: "personal.recent-form:winRate:self",
      link: { id: null, slug: null, target: "PERSONAL_OVERVIEW" },
      metric: { key: "winRate", label: "Win rate", unit: "percent" },
      rule: { id: "personal.recent-form", version: 1 },
      sample: { baselineGames: 15, full: 15, games: 15, minimum: 5, standaloneGames: 4 },
      statement: "You won 11 of your last 15 games (73%), compared with 40% in the 15 games before them.",
      subject: { iconUrl: null, id: null, name: "You", slug: null, type: "SELF" },
      value: 73.3,
      window: { from: "2026-11-21T10:00:00Z", to: "2026-12-07T10:00:00Z" }
    },
    {
      baseline: { from: null, games: 25, label: "Your 25 games on other heroes", to: null, value: 2.1 },
      confidence: {
        comparisons: 4,
        completenessFactor: 1.0,
        level: "MEDIUM",
        requiredZ: 2.24,
        sampleFactor: 0.33,
        score: 0.33,
        stabilityFactor: 1.0,
        test: "welch",
        z: 4.1
      },
      coverage: { gamesInScope: 30, gamesWithValue: 30, ratio: 1.0 },
      delta: 2.4,
      direction: "HIGHER",
      id: `personal.hero-vs-rest:kda:${HERO_ID}`,
      link: { id: HERO_ID, slug: "lion", target: "PERSONAL_HERO" },
      metric: { key: "kda", label: "KDA", unit: "ratio" },
      rule: { id: "personal.hero-vs-rest", version: 1 },
      sample: { baselineGames: 25, full: 15, games: 5, minimum: 5, standaloneGames: null },
      statement: "You averaged a KDA of 4.50 over 5 games on Lion, compared with 2.10 in your 25 games on other heroes.",
      subject: { iconUrl: null, id: HERO_ID, name: "Lion", slug: "lion", type: "HERO" },
      value: 4.5,
      window: null
    }
  ],
  notEvaluated: [],
  population: { excludedGames: 2, firstPlayedAt: "2026-11-01T10:00:00Z", games: 30, lastPlayedAt: "2026-12-07T10:00:00Z", standaloneGames: 4 },
  ruleSet: "insights-v1",
  scope: { access: "self", id: "p-1", linkage: "profile-linked", name: "Demo", slug: null, type: "PERSONAL" },
  withheld: [
    {
      coverage: { gamesInScope: 30, gamesWithValue: 30, ratio: 1.0 },
      id: "personal.recent-form:gpm:self",
      metric: { key: "gpm", label: "GPM", unit: "per_minute" },
      reason: "DIFFERENCE_NOT_STABLE",
      requiredZ: 2.33,
      rule: { id: "personal.recent-form", version: 1 },
      sample: { baselineGames: 15, full: 15, games: 15, minimum: 5, standaloneGames: 4 },
      score: null,
      subject: { iconUrl: null, id: null, name: "You", slug: null, type: "SELF" },
      z: 1.42
    }
  ]
};

const teamFeed: Json = {
  asOf: "2026-12-08T12:00:00Z",
  confidenceMethod: "confidence-v1",
  insights: [],
  notEvaluated: [
    {
      detail: "The duration split needs 5 games of 40 minutes or longer and 5 shorter games.",
      games: 21,
      minimum: 5,
      reason: "NOT_ENOUGH_GAMES",
      rule: { id: "team.duration-split", version: 1 }
    }
  ],
  population: { excludedGames: 0, firstPlayedAt: "2026-11-01T10:00:00Z", games: 21, lastPlayedAt: "2026-12-07T10:00:00Z", standaloneGames: null },
  ruleSet: "insights-v1",
  scope: { access: "member", id: TEAM_ID, linkage: "application-linked", name: "Team Liquid", slug: "team-liquid", type: "TEAM" },
  withheld: []
};

const teamAnalytics: Json = {
  asOf: "2026-12-08T12:00:00Z",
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

describe("insight feed", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
    cy.intercept("GET", /\/api\/me\/match-imports(\?|$)/, { body: { data: [] } });
  });

  it("shows the personal insights with their evidence, the held-back list and follows the filters", () => {
    cy.intercept("GET", PERSONAL_URL, { body: { data: personalFeed } }).as("personal");
    login(demoPlayerEmail);
    cy.visit("/analitika?tab=insights");

    cy.wait("@personal", { timeout: 30_000 });
    cy.get('[data-testid="insight-population"]').should("contain", "Based on 30 games (4 without tournament context)");
    cy.get('[data-testid="insight"]').should("have.length", 2);
    cy.get('[data-testid="insight"]')
      .first()
      .should("contain", "High confidence")
      .and("contain", "You won 11 of your last 15 games (73%)")
      .and("contain", "73.3%")
      .and("contain", "+33.3 pp")
      .and("contain", "15 games against 15");
    cy.get('[data-testid="insight"]').first().contains("summary", "How sure is this?").click();
    cy.get('[data-testid="insight"]')
      .first()
      .should("contain", "unlikely to be chance")
      .and("not.contain", "|z|")
      .and("not.contain", "Confidence score");
    cy.get('[data-testid="insight"]')
      .eq(1)
      .should("contain", "Medium confidence")
      .find("a")
      .should("have.attr", "href", `/analitika?tab=heroes&selectedHeroId=${HERO_ID}`);
    cy.get('[data-testid="insight-withheld"]').contains("summary", "Needs more games (1)").click();
    cy.get('[data-testid="insight-withheld"]')
      .should("contain", "GPM — Not enough recent games to spot a clear pattern")
      .and("not.contain", "|z|");
    cy.get('[data-testid="insight-feed"]')
      .should("contain", "Key trends and standout patterns from your matches.")
      .and("not.contain", "confidence check")
      .and("not.contain", "insights-v1")
      .and("not.contain", "confidence-v1");

    cy.get("[data-testid='insight']").each((card) => {
      expect(card.text()).not.to.match(/\b(because|due to|caus\w*|led to|better|worse|should)\b/i);
    });

    cy.get('[data-testid="analytics-filter-bar"]').contains("label", "Time").find("select").select("30d");
    cy.wait("@personal").then((call) => {
      expect(new URL(call.request.url).searchParams.has("from")).to.eq(true);
    });
  });

  it("says when nothing passed the check and lists the rules not checked yet on the team", () => {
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
    cy.intercept("GET", /\/api\/teams\/11111111-1111-4111-8111-111111111111\/analytics(\?|$)/, { body: { data: teamAnalytics } });
    cy.intercept("GET", /\/api\/teams\/11111111-1111-4111-8111-111111111111\/benchmarks(\?|$)/, {
      body: { data: { asOf: null, cohort: "", minimumCohort: 8, minimumGames: 5, players: [], scope: {}, team: { id: TEAM_ID, name: "Team Liquid" } } }
    });
    cy.intercept("GET", TEAM_INSIGHTS_URL, { body: { data: teamFeed } }).as("teamInsights");
    login(demoPlayerEmail);
    cy.visit("/analitika?tab=team");

    cy.wait("@teamInsights", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.has("heroId")).to.eq(false);
    });
    cy.get('[data-testid="insight-empty"]')
      .should("contain", "Not enough match data yet")
      .and("contain", "Play or import more games");
    cy.get('[data-testid="insight-not-evaluated"]')
      .should("contain", "Long and short games")
      .and("contain", "Not enough games yet");
    cy.get("#team-analytics").should("exist");
  });

  it("offers a retry when the feed fails", () => {
    cy.intercept("GET", PERSONAL_URL, { statusCode: 500, body: {} }).as("personal");
    login(demoPlayerEmail);
    cy.visit("/analitika?tab=insights");

    cy.wait("@personal", { timeout: 30_000 });
    cy.contains('[role="alert"]', "Insights couldn't be loaded.").should("exist");
    cy.intercept("GET", PERSONAL_URL, { body: { data: personalFeed } }).as("retry");
    cy.contains("button", "Try again").click();
    cy.wait("@retry");
    cy.get('[data-testid="insight"]').should("have.length", 2);
  });
});

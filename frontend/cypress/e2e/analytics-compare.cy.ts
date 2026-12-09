/// <reference types="cypress" />

/**
 * Compare V2 (#167): Player Compare and Team Compare keep A and B as two separate series, show the scope both sides
 * use, each side's own sample, and clear empty and small-sample states.
 *
 * The player tests stub the lookups and `/api/analytics/compare/players` to the contract in
 * docs/reference/backend-analytics-api.md. The team tests run in the admin drilldown (organizers get no analytics since
 * 6 December 2026), so they need CYPRESS_DEMO_ADMIN_EMAIL and a tournament with analysed games (the replayed 2026 season
 * works) and skip themselves without it; one of them stubs `/api/analytics/compare/teams` for the empty state.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));
const demoAdminEmail = String(Cypress.env("DEMO_ADMIN_EMAIL") ?? "");

const COMPARE_PLAYERS_URL = /\/api\/analytics\/compare\/players(\?|$)/;
const COMPARE_TEAMS_URL = /\/api\/analytics\/compare\/teams(\?|$)/;
const TEAM_ID = "7e7e7e7e-0000-4000-8000-000000000001";
const PLAYER_A = "a1a1a1a1-0000-4000-8000-000000000001";
const PLAYER_B = "b2b2b2b2-0000-4000-8000-000000000002";

type Json = Record<string, unknown>;
type Status = "COMPARABLE" | "INSUFFICIENT_DATA" | "NOT_COMPARABLE" | "EMPTY";

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.contains("button", /^Skip$/, { timeout: 20_000 }).click({ force: true });
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

function side(series: "A" | "B", name: string, games: number): Json {
  return {
    eligibleGames: games,
    id: series === "A" ? PLAYER_A : PLAYER_B,
    minimumGames: 5,
    missingHeroRows: 0,
    name,
    series,
    state: games === 0 ? "EMPTY" : games < 5 ? "INSUFFICIENT_DATA" : "OK",
    unknownOutcomeGames: series === "A" ? 1 : 0
  };
}

function headline(name: string, games: number, gpm: number): Json {
  return {
    avgAssists: 9, avgDeaths: 4, avgDenies: 6, avgGpm: gpm, avgHeroDamage: 21000, avgHeroHealing: 0, avgKills: 7,
    avgLastHits: 210, avgNetWorth: 18000, avgTowerDamage: 2400, avgXpm: 640, displayName: name, gamesPlayed: games,
    kda: 4, losses: 2, profileId: name, winRate: 60, wins: games - 2
  };
}

function hero(heroName: string, matches: number): Json {
  return { avgKda: 4.2, heroId: `hero-${heroName}`, heroName, losses: 1, matches, winRate: 50, wins: matches - 1 };
}

function playerComparison(status: Status, gamesA: number, gamesB: number): Json {
  const messages: Record<Status, string> = {
    COMPARABLE: "Both sides have enough games.",
    EMPTY: "Neither side has games in this scope.",
    INSUFFICIENT_DATA: "At least one side has fewer than 5 games, so differences are not reliable yet.",
    NOT_COMPARABLE: "Bora has no games in this scope."
  };

  return {
    enrichedMatchHistory: [],
    filters: { accessScope: "protected", limit: 10, teamId: TEAM_ID },
    headlineComparison: {
      delta: { avgDeaths: 0, avgGpm: 60, gamesPlayed: gamesA - gamesB, kda: 0, winRate: 0 },
      profileA: gamesA > 0 ? headline("Ana", gamesA, 620) : null,
      profileB: gamesB > 0 ? headline("Bora", gamesB, 560) : null
    },
    playerA: null,
    playerB: null,
    players: [],
    profileAHeroDetails: gamesA > 0 ? [hero("Anti-Mage", 6), hero("Juggernaut", 3)] : [],
    profileAId: PLAYER_A,
    profileBHeroDetails: gamesB > 0 ? [hero("Lion", 4)] : [],
    profileBId: PLAYER_B,
    recentMatches: [],
    sharedHeroComparisons: [],
    summary: {
      message: messages[status],
      scope: {
        accessScope: "protected",
        description: "Only games played for your shared team.",
        kind: "SHARED_TEAM",
        teamId: TEAM_ID,
        tournamentId: null
      },
      sideA: side("A", "Ana", gamesA),
      sideB: side("B", "Bora", gamesB),
      status
    },
    warnings: []
  };
}

function stubPlayerLookups() {
  cy.intercept("GET", /\/api\/me\/lookups\/teams(\?|$)/, {
    body: { data: [{ name: "Night Owls", tag: "NO", teamId: TEAM_ID }] }
  }).as("teams");
  cy.intercept("GET", new RegExp(`/api/teams/${TEAM_ID}/lookups/players`), {
    body: {
      data: [
        { displayName: "Ana", profileId: PLAYER_A },
        { displayName: "Bora", profileId: PLAYER_B }
      ]
    }
  }).as("roster");
  cy.intercept("GET", /\/api\/me\/team\/analytics(\?|$)/, {
    body: { data: { recentTeamMatches: [], rosterPerformance: [], team: null, teamSummary: [] } }
  });
}

/** Opens Compare and picks Ana as Player A and Bora as Player B from the teammate quick picks. */
function openAndPick() {
  cy.visit("/analitika?tab=compare");
  cy.get('[aria-label="Quick picks for Player A"]', { timeout: 30_000 }).contains("button", "Ana").click();
  cy.get('[aria-label="Quick picks for Player B"]').contains("button", "Bora").click();
}

describe("player compare", () => {
  beforeEach(() => {
    login(demoPlayerEmail);
    stubPlayerLookups();
  });

  it("refreshes the selected pair and clears an in-flight comparison immediately", () => {
    cy.intercept("GET", COMPARE_PLAYERS_URL, { body: { data: playerComparison("COMPARABLE", 12, 9) } }).as("compare");
    openAndPick();
    cy.wait("@compare");
    cy.get('[data-testid="comparison-summary"]').should("be.visible");

    cy.intercept("GET", COMPARE_PLAYERS_URL, {
      body: { data: playerComparison("COMPARABLE", 12, 9) },
      delay: 500
    }).as("refreshComparison");
    cy.contains("button", /^Refresh$/).click();
    cy.contains("Comparing players…").should("be.visible");
    cy.get('button[aria-label="Clear Player B"]').click();
    cy.get('[data-testid="player-comparison-hint"]').should("contain", "Pick Player B");
    cy.contains("Comparing players…").should("not.exist");
    cy.get('[data-testid="comparison-summary"]').should("not.exist");
  });

  it("keeps the two players apart and shows the scope and each sample", () => {
    cy.intercept("GET", COMPARE_PLAYERS_URL, { body: { data: playerComparison("COMPARABLE", 12, 9) } }).as("compare");
    openAndPick();
    cy.wait("@compare", { timeout: 30_000 });

    cy.get('[data-testid="comparison-summary"]').should("have.attr", "data-status", "COMPARABLE");
    cy.get('[data-testid="comparison-scope"]').should("contain.text", "Shared team").and("contain.text", "shared team");
    cy.get('[data-testid="comparison-side-a"]').should("contain.text", "Ana").and("contain.text", "12 games")
      .and("contain.text", "1 game without a result left out");
    cy.get('[data-testid="comparison-side-b"]').should("contain.text", "Bora").and("contain.text", "9 games");

    cy.get('[data-testid="player-comparison-metrics"] thead').within(() => {
      cy.get(".cmp-a").should("contain.text", "Ana");
      cy.get(".cmp-b").should("contain.text", "Bora");
      cy.contains("th", "A − B");
    });
    cy.get('[data-testid="player-comparison-metrics"]').contains("tr", "GPM").within(() => {
      cy.get("td").eq(0).should("have.text", "620");
      cy.get("td").eq(1).should("have.text", "560");
      cy.get("td").eq(2).should("have.text", "+60").and("have.class", "cmp-lead-a");
    });

    // Each hero pool lists only that player's heroes.
    cy.get('[data-testid="player-hero-pool-a"]').should("contain.text", "Anti-Mage").and("not.contain.text", "Lion");
    cy.get('[data-testid="player-hero-pool-b"]').should("contain.text", "Lion").and("not.contain.text", "Anti-Mage");
  });

  it("shows the numbers with a small-sample note when a side is below the minimum", () => {
    cy.intercept("GET", COMPARE_PLAYERS_URL, { body: { data: playerComparison("INSUFFICIENT_DATA", 12, 3) } }).as("compare");
    openAndPick();
    cy.wait("@compare", { timeout: 30_000 });

    cy.get('[data-testid="comparison-insufficient"]').should("contain.text", "Small sample");
    cy.get('[data-testid="comparison-side-b"]').should("have.attr", "data-state", "INSUFFICIENT_DATA")
      .and("contain.text", "At least 5 games");
    cy.get('[data-testid="player-comparison-metrics"]').should("be.visible");
  });

  it("shows a clear empty state when one side has no games in the shared scope", () => {
    cy.intercept("GET", COMPARE_PLAYERS_URL, { body: { data: playerComparison("NOT_COMPARABLE", 12, 0) } }).as("compare");
    openAndPick();
    cy.wait("@compare", { timeout: 30_000 });

    cy.get('[data-testid="comparison-summary"]').should("have.attr", "data-status", "NOT_COMPARABLE")
      .and("contain.text", "Bora has no games in this scope.");
    cy.get('[data-testid="comparison-side-b"]').should("have.attr", "data-state", "EMPTY");
    cy.get('[data-testid="player-comparison-metrics"]').should("not.exist");
    cy.get('[data-testid="player-hero-pool-a"]').should("not.exist");
  });

  it("waits for Player B and swaps the two players", () => {
    cy.intercept("GET", COMPARE_PLAYERS_URL, { body: { data: playerComparison("COMPARABLE", 12, 9) } }).as("compare");
    cy.visit("/analitika?tab=compare");
    cy.get('[data-testid="player-comparison-hint"]', { timeout: 30_000 }).should("contain.text", "Pick Player B");
    cy.get('[aria-label="Quick picks for Player A"]').contains("button", "Ana").click();
    cy.get('[aria-label="Quick picks for Player B"]').contains("button", "Bora").click();
    cy.wait("@compare").then((call) => {
      const params = new URL(call.request.url).searchParams;
      expect(params.get("profileAId")).to.eq(PLAYER_A);
      expect(params.get("profileBId")).to.eq(PLAYER_B);
      expect(params.has("teamId")).to.eq(false);
    });

    cy.get('button[aria-label="Swap players"]').click();
    cy.wait("@compare").then((call) => {
      const params = new URL(call.request.url).searchParams;
      expect(params.get("profileAId")).to.eq(PLAYER_B);
      expect(params.get("profileBId")).to.eq(PLAYER_A);
    });
  });

  it("shows the server's refusal instead of any data", () => {
    cy.intercept("GET", COMPARE_PLAYERS_URL, {
      body: { error: { code: "FORBIDDEN", message: "You cannot compare these players." } },
      statusCode: 403
    }).as("compare");
    openAndPick();
    cy.wait("@compare", { timeout: 30_000 });

    cy.contains('[role="alert"]', "The comparison couldn't be loaded.").should("be.visible");
    cy.get('[data-testid="comparison-summary"]').should("not.exist");
  });
});

describe("admin team compare", () => {
  before(function () {
    if (!demoAdminEmail) {
      this.skip();
    }
  });

  beforeEach(() => {
    login(demoAdminEmail);
  });

  function openDrilldown() {
    cy.visit("/analitika?tab=drilldown");
    cy.get(".analytics-drilldown-form select option", { timeout: 30_000 }).should("have.length.greaterThan", 1);
    cy.get(".analytics-drilldown-form button[type=submit]").click();
    cy.get('[data-testid="team-comparison"]', { timeout: 60_000 }).scrollIntoView();
  }

  it("refreshes Team Compare in the same tournament with the selected teams", () => {
    cy.intercept("GET", COMPARE_TEAMS_URL).as("compareTeams");
    openDrilldown();
    cy.wait("@compareTeams");
    cy.contains('[aria-label="Analytics sections"] [role="tab"]', /^Compare$/).click();
    cy.wait("@compareTeams").then(({ request }) => {
      const scope = request.query;
      cy.contains("button", /^Refresh$/).click();
      cy.wait("@compareTeams").its("request.query").should("deep.equal", scope);
    });
  });

  it("compares two real teams with separate hero series and own denominators", () => {
    cy.intercept("GET", COMPARE_TEAMS_URL).as("compareTeams");
    openDrilldown();
    cy.wait("@compareTeams", { timeout: 60_000 }).its("response.statusCode").should("eq", 200);

    cy.get('[data-testid="comparison-summary"]').should("be.visible");
    cy.get('[data-testid="comparison-scope"]').should("contain.text", "Admin");
    cy.get('[data-testid="comparison-side-a"]').invoke("text").should("match", /\d+ games?/);

    cy.get('[data-testid="team-compare-a"]').find("option:selected").invoke("text").then((teamA) => {
      cy.get('[data-testid="team-compare-b"]').find("option:selected").invoke("text").then((teamB) => {
        cy.get('[data-testid="team-comparison-metrics"] thead .cmp-a').should("contain.text", teamA);
        cy.get('[data-testid="team-comparison-metrics"] thead .cmp-b').should("contain.text", teamB);
        cy.get('[data-testid="team-hero-pool-a"]').should("contain.text", teamA);
        cy.get('[data-testid="team-hero-pool-b"]').should("contain.text", teamB);
      });
    });

    // Every row of a pool belongs to one team; the two pools never share a team id.
    cy.get('[data-testid="team-hero-pool-a"] tbody tr').should("have.length.greaterThan", 0).then((rowsA) => {
      const idsA = new Set([...rowsA].map((row) => row.getAttribute("data-team-id")));
      expect(idsA.size).to.eq(1);
      cy.get('[data-testid="team-hero-pool-b"] tbody tr').then((rowsB) => {
        const idsB = new Set([...rowsB].map((row) => row.getAttribute("data-team-id")));
        expect(idsB.size).to.eq(1);
        expect([...idsA][0]).not.to.eq([...idsB][0]);
      });
    });
    cy.get('[data-testid="team-hero-comparison"]').should("contain.text", "of").and("contain.text", "Picked");
    cy.get('[data-testid="team-comparison"]').screenshot("team-compare-real-data", { overwrite: true });
  });

  it("shows a clear empty state when the teams have no games in the scope", () => {
    cy.intercept("GET", COMPARE_TEAMS_URL, (request) => {
      request.continue((response) => {
        const data = (response.body as { data: Json }).data;
        const summary = data.summary as Json;
        response.body = {
          data: {
            ...data,
            delta: null,
            heroComparisons: [],
            summary: {
              ...summary,
              message: "Neither side has games in this scope.",
              sideA: { ...(summary.sideA as Json), eligibleGames: 0, state: "EMPTY" },
              sideB: { ...(summary.sideB as Json), eligibleGames: 0, state: "EMPTY" },
              status: "EMPTY"
            },
            teamAHeroes: [],
            teamBHeroes: []
          }
        };
      });
    }).as("compareTeams");
    openDrilldown();
    cy.wait("@compareTeams", { timeout: 60_000 });

    cy.get('[data-testid="comparison-summary"]').should("have.attr", "data-status", "EMPTY")
      .and("contain.text", "No games for either side in this scope.");
    cy.get('[data-testid="team-comparison-metrics"]').should("not.exist");
    cy.get('[data-testid="team-hero-comparison"]').should("not.exist");
  });
});

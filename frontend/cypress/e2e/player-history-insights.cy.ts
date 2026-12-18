/// <reference types="cypress" />

// A Steam session and OpenDota history are stubbed so no real player or provider is needed.
describe("full history on personal Insights", () => {
  let games: number;

  beforeEach(() => {
    games = 0;
    cy.intercept("GET", "**/api/steam/session", {
      body: { data: { id: "00000000-0000-4000-8000-000000000001", nickname: "History player", role: "player" } }
    });
    cy.intercept("GET", "**/api/steam/backend/me/match-imports", { body: { data: [] } });
    cy.intercept("GET", "**/api/steam/backend/me/analytics/history*", (req) => {
      const page = Number(req.query.page);
      const rows = Array.from({ length: Math.min(20, games - page * 20) }, (_, index) => {
        const n = page * 20 + index;
        return {
          dotaMatchId: String(9000001234 - n), matchGameId: n > 0 && n <= 55 ? `game-${n}` : null,
          heroName: "Razor", won: n % 2 === 0, kills: 9, deaths: 4, assists: 12, durationSeconds: 2400,
          gpm: 482, xpm: 601, side: "RADIANT",
          playedAt: "2026-12-16T17:20:00Z"
        };
      });
      req.reply({ data: { page, size: 20, total: games, withDetails: Math.min(55, games), games: rows } });
    }).as("saved");
    cy.intercept("GET", "**/api/steam/backend/me/analytics/snapshot*", (req) => {
      req.reply({ data: {
        state: games ? "OK" : "EMPTY",
        summary: { games, kda: 3.25, avgGpm: 482, avgXpm: 601, winRate: 54 },
        recentMatches: games ? [
          { dotaMatchId: "9000001234", matchGameId: null, context: "standalone", parsed: false },
          { dotaMatchId: "9000001233", matchGameId: "game-2", context: "standalone", parsed: true }
        ] : []
      } });
    });
    cy.intercept("GET", "**/api/steam/backend/me/analytics/insights/v2*", (req) => {
      req.reply({ data: {
        scope: { type: "PERSONAL" }, population: { games, standaloneGames: games },
        insights: [], withheld: [], notEvaluated: []
      } });
    }).as("feed");
    cy.intercept("GET", "**/api/steam/backend/me/analytics/form*", { body: { data: { state: "EMPTY" } } });
    cy.intercept("GET", "**/api/steam/backend/me/analytics/benchmarks*", { body: { data: {} } });
  });

  it("refreshes the feed and summary immediately and keeps history games without a detailed match", () => {
    cy.intercept("POST", "**/api/steam/backend/me/match-imports/history", (req) => {
      games = 1200;
      req.reply({ data: { imported: games, skipped: 2 } });
    }).as("history");
    cy.visit("/analitika?tab=insights");
    cy.get('[data-testid="insight-population"]', { timeout: 30000 }).should("contain", "Based on 0 games");
    cy.contains("button", "Import full history").click();
    cy.wait("@history");
    cy.contains("output", "Synced personal stats for 1,200 games. Skipped 2").should("be.visible");
    cy.get('[data-testid="insight-population"]').should("contain", "Based on 1200 games");
    cy.get('[data-testid="personal-summary"]').should("contain", "3.25").and("contain", "482");
    cy.contains("button", /^Me$/).click();
    cy.contains('[data-testid="personal-recent-match"]', "9000001234").find("a").should("not.exist");
    cy.contains("a", "9000001233").should("have.attr", "href", "/analitika/igre/9000001233");
  });

  it("shows facts from 253 games even without a confirmed trend and keeps the filters usable on mobile", () => {
    games = 253;
    cy.viewport(390, 844);
    cy.intercept("GET", "**/api/steam/backend/me/analytics/insights/v2*", { body: { data: {
      scope: { type: "PERSONAL" }, population: { games, standaloneGames: games },
      personalStats: {
        datedGames: games, heroesPlayed: 73, currentStreak: 2, longestWinStreak: 7,
        recentWins: [true, true, false, false, true, false, true, false, true, true, true, false, true, true, false],
        recent: { record: { games: 15, wins: 9 }, avgKda: 3.2, avgGpm: 482, avgXpm: 601, avgDeaths: 5.3 },
        previous: { record: { games: 15, wins: 7 }, avgKda: 2.8, avgGpm: 450, avgXpm: 581, avgDeaths: 6.4 },
        mostPlayed: [{ id: "h1", name: "Razor", record: { games: 27, wins: 16 } }],
        shortGames: { games: 143, wins: 76 }, longGames: { games: 110, wins: 61 }
      },
      insights: [], withheld: [{
        id: "gpm", reason: "DIFFERENCE_NOT_STABLE", metric: { key: "gpm", label: "Gold per minute", unit: "per_minute" },
        rule: { id: "personal.recent-form", version: 1 }
      }]
    } } });
    cy.visit("/analitika?tab=insights&range=90d");
    cy.get('[data-testid="personal-highlights"]', { timeout: 30000 }).should("contain", "9W 6L")
      .and("contain", "7W 8L").and("contain", "Razor").and("contain", "2-game win streak")
      .and("contain", "76W 67L").and("contain", "61W 49L");
    cy.contains("a", "Razor").should("have.attr", "href", "/analitika?tab=heroes&range=90d&selectedHeroId=h1");
    cy.get('[data-testid="insight-empty"]').should("not.exist");
    cy.contains("summary", "Unconfirmed comparisons (1)").click();
    cy.contains("The difference could be down to chance").should("be.visible");
    cy.document().then(({ documentElement }) => {
      expect(documentElement.scrollWidth).to.be.at.most(documentElement.clientWidth);
    });
  });

  it("reloads saved games on full import and shows older pages without inventing match links", () => {
    cy.intercept("POST", "**/api/steam/backend/me/match-imports/history", (req) => {
      games = 253;
      req.reply({ data: { imported: games, skipped: 0 } });
    });
    cy.visit("/analitika");
    cy.wait("@saved", { timeout: 30000 });
    cy.contains("No saved games yet").should("be.visible");
    cy.contains("button", "Import full history").click();
    cy.get('[data-testid="history-total"]').should("contain", "253 saved games")
      .and("contain", "55 with match details").and("contain", "198 with personal stats only");
    cy.get('[data-testid="saved-games"] li').should("have.length", 20).first().should("contain", "9/4/12")
      .and("contain", "Radiant · 482 GPM · 601 XPM")
      .and("contain", "Match 9000001234").find("a").should("not.exist");
    cy.get('[data-testid="saved-games"] a').first().should("have.attr", "href", "/analitika/igre/9000001233");
    cy.contains('nav[aria-label="Saved games"] button', "Next").click();
    cy.get('[data-testid="saved-games"] li').first().should("contain", "Match 9000001214");
    cy.contains('nav[aria-label="Saved games"] button', "Previous").click();
    cy.get('[data-testid="saved-games"] li').first().should("contain", "Match 9000001234");
    cy.reload();
    cy.get('[data-testid="history-total"]').should("contain", "253 saved games");
  });

  it("keeps recent imports separate and expands the list of detailed matches", () => {
    const matches = Array.from({ length: 6 }, (_, index) => ({
      id: `import-${index}`,
      dotaMatchId: String(9000001234 - index),
      status: index === 5 ? "error" : "ready"
    }));
    cy.intercept("GET", "**/api/steam/backend/me/match-imports", { body: { data: matches } });
    cy.intercept("POST", "**/api/steam/backend/me/match-imports/recent", {
      body: { data: { found: 5, queued: 0, requeued: 0, alreadyImported: 5 } }
    }).as("recent");
    cy.visit("/analitika");
    cy.contains("button", "Import my recent matches", { timeout: 30000 }).click();
    cy.wait("@recent");
    cy.contains("output", "Found 5 recent games. Nothing new to import. 5 already imported.").should("be.visible");
    cy.contains("a", "Match 9000001234").should("have.attr", "href", "/analitika/igre/9000001234");
    cy.contains("Match 9000001229").should("not.exist");
    cy.contains("button", "Show all 6").click();
    cy.contains("li", "Match 9000001229").should("contain", "Failed").find("a").should("not.exist");
    cy.contains("button", "Show fewer").click();
    cy.contains("Match 9000001229").should("not.exist");
  });

  it("distinguishes a private account from an unavailable provider and allows retry", () => {
    cy.viewport(390, 844);
    cy.intercept("POST", "**/api/steam/backend/me/match-imports/history", { body: { data: { imported: 0, skipped: 0 } } });
    cy.intercept({ method: "POST", url: "**/api/steam/backend/me/match-imports/history", times: 1 }, {
      statusCode: 503,
      body: {}
    });
    cy.visit("/analitika?tab=insights");
    cy.wait("@feed", { timeout: 30000 });
    cy.contains("button", "Import full history").click();
    cy.contains("OpenDota is temporarily unavailable").should("be.visible");
    cy.contains("button", "Import full history").click();
    cy.contains("output", "Expose Public Match Data").should("be.visible");
    cy.document().then(({ documentElement }) => {
      expect(documentElement.scrollWidth).to.be.at.most(documentElement.clientWidth);
    });
  });

  it("opens personal Insights from the player profile", () => {
    cy.visit("/profile");
    cy.contains("a", "My Insights", { timeout: 30000 }).click();
    cy.location("search").should("contain", "tab=insights");
    cy.contains("button", "Import full history").should("be.visible");
  });
});

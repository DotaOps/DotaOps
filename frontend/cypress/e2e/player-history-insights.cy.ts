/// <reference types="cypress" />

function progressSeries(games: number, wins: number[]) {
  const groups = wins.map((won, i) => {
    const size = Math.floor(games / wins.length) + Number(i < games % wins.length);
    const sample = (value: number) => ({ games: size, value });
    const day = new Date(Date.UTC(2026, 9, 1 + i * 6));
    const last = i === wins.length - 1;
    return {
      games: size, wins: won, from: day.toISOString(), to: new Date(day.getTime() + 4 * 86400000).toISOString(),
      deathsPerTen: sample(last ? 1.15 : 1.65), lastHitsPerMinute: sample(last ? 4.1 : 5.2),
      gpm: sample(420 + i * 5), xpm: sample(540 + i * 6), kda: sample(2 + i / 10),
      takedownsPerTen: sample(4.5)
    };
  });
  const months = [9, 10, 11].flatMap((month) => {
    const bucket = groups.filter((group) => new Date(group.from).getUTCMonth() === month);
    if (!bucket.length) return [];
    return [{
      from: bucket[0].from, to: bucket[bucket.length - 1].to,
      games: bucket.reduce((sum, group) => sum + group.games, 0),
      wins: bucket.reduce((sum, group) => sum + group.wins, 0)
    }];
  });
  return { groups, months };
}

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
        personalStats: games ? { shortGames: { games, wins: Math.floor(games / 2) } } : null,
        insights: [], withheld: [], notEvaluated: []
      } });
    }).as("feed");
    cy.intercept("GET", "**/api/steam/backend/me/analytics/form*", { body: { data: { state: "EMPTY" } } });
    cy.intercept("GET", "**/api/steam/backend/me/analytics/benchmarks*", { body: { data: {} } });
  });

  it("refreshes Insights immediately, keeping the summary and history on Me", () => {
    cy.intercept("POST", "**/api/steam/backend/me/match-imports/history", (req) => {
      games = 1200;
      req.reply({ data: { imported: games, skipped: 2 } });
    }).as("history");
    cy.visit("/analitika?tab=insights");
    cy.get('[data-testid="insight-empty"]', { timeout: 30000 }).should("have.text", "Insights not available here.");
    cy.contains("button", "Import full history").click();
    cy.wait("@history");
    cy.contains("output", "Synced personal stats for 1,200 games. Skipped 2").should("be.visible");
    cy.get('[data-testid="insight-population"]').should("contain", "Based on 1200 games");
    cy.get('[data-testid="personal-summary"]').should("not.exist");
    cy.contains("button", /^Me$/).click();
    cy.get('[data-testid="personal-summary"]').should("contain", "3.25").and("contain", "482");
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
        progress: progressSeries(253, [8, 11, 9, 14, 10, 12, 8, 15, 13, 11, 12, 14]),
        heroComparisons: ["Razor", "Nyx Assassin", "Juggernaut", "Slardar", "Night Stalker", "Bounty Hunter"].map((name, i) => {
          const heroGames = [27, 25, 16, 10, 7, 5][i];
          const wins = [16, 12, 10, 5, 2, 4][i];
          return {
            id: `h${i + 1}`, name, games: heroGames, otherGames: games - heroGames,
            winRate: 100 * wins / heroGames, otherWinRate: 100 * (137 - wins) / (games - heroGames),
            avgKda: [3.51, 2.26, 4.1, 2.52, 2.82, 3.74][i], otherAvgKda: 3.01
          };
        }),
        mostPlayed: [
          { id: "h1", name: "Razor", record: { games: 27, wins: 16 }, progress: progressSeries(27, [3, 2, 4, 3, 4]) },
          { id: "h2", name: "Nyx Assassin", record: { games: 25, wins: 12 }, progress: progressSeries(25, [2, 4, 3, 1, 2]) },
          { id: "h3", name: "Juggernaut", record: { games: 16, wins: 10 }, progress: progressSeries(16, [3, 4, 3]) }
        ],
        shortGames: { games: 143, wins: 76 }, longGames: { games: 110, wins: 61 }
      },
      insights: [], notEvaluated: [{ rule: { id: "personal.duration-split", version: 1 }, reason: "NOT_ENOUGH_GAMES" }],
      withheld: [{
        id: "gpm", reason: "DIFFERENCE_NOT_STABLE", metric: { key: "gpm", label: "Gold per minute", unit: "per_minute" },
        rule: { id: "personal.recent-form", version: 1 }
      }]
    } } });
    cy.visit("/analitika?tab=insights&range=90d");
    cy.get('[data-testid="progress-chart"]', { timeout: 30000 }).should("contain", "66.7%")
      .and("contain", "+9.5 percentage points vs previous group");
    cy.get('[data-testid="practice-plan"]').should("contain", "Keep it up · Deaths / 10 min")
      .and("contain", "Next focus · Last hits / min");
    cy.get('.ip-plot path[data-trend="improved"]').should("have.length", 6);
    cy.get('.ip-plot path[data-trend="declined"]').should("have.length", 5);
    cy.contains(".ip-metrics button", "Deaths / 10 min").click();
    cy.get('.ip-plot path[data-trend="steady"]').should("have.length", 10);
    cy.get('.ip-plot path[data-trend="improved"]').should("have.length", 1);
    cy.get('.ip-readout [data-trend="improved"]').should("contain", "-0.50");
    cy.contains(".ip-metrics button", "Win rate").click();
    cy.get(".ip-point").should("have.length", 12).first().focus();
    cy.get('[data-testid="progress-chart"]').should("contain", "8W 14L");
    cy.contains("button", "Razor").click();
    cy.get(".ip-point").should("have.length", 5);
    cy.get('[data-testid="progress-chart"]').should("contain", "4W 1L");
    cy.contains(".ip-metrics button", "GPM").click();
    cy.get('[data-testid="progress-chart"]').should("contain", "440");
    cy.contains("button", "By month").click();
    cy.get(".ip-point").should("have.length", 1);
    cy.get('[data-testid="progress-chart"]').should("contain", "16W 11L");
    cy.contains(".ip-metrics button", "GPM").should("not.exist");
    cy.contains(".ip-metrics button", "Win rate").should("have.attr", "aria-pressed", "true");
    cy.contains("No recorded values").should("not.exist");
    cy.contains("button", "Next focus").click();
    cy.contains("button", "Match groups").should("have.attr", "aria-pressed", "true");
    cy.get('[data-testid="progress-chart"]').should("contain", "4.10");
    cy.get(".ip-point").first().focus();
    cy.get('[data-testid="progress-chart"]').should("contain", "5.20");
    cy.contains("button", "Next focus").click();
    cy.get('[data-testid="progress-chart"]').should("contain", "-1.10 vs previous group");
    cy.get('[data-testid="personal-highlights"]', { timeout: 30000 }).should("contain", "9W 6L")
      .and("contain", "7W 8L").and("contain", "Razor").and("contain", "2-game win streak")
      .and("contain", "76W 67L").and("contain", "61W 49L");
    cy.get('.ins-form [data-trend="improved"]').should("contain", "+13.3 pp");
    cy.get('[data-testid="hero-comparisons"] li').should("have.length", 5);
    cy.contains(".ip-comparison", "Razor").should("contain", "27 games vs 226").and("contain", "+0.50")
      .find("a").should("have.attr", "href", "/analitika?tab=heroes&range=90d&selectedHeroId=h1");
    cy.contains("button", "Show all 6 heroes").click();
    cy.contains(".ip-comparison", "Bounty Hunter").should("contain", "80.0%");
    cy.contains("button", "Show fewer heroes").click();
    cy.get('[data-testid="hero-comparisons"] li').should("have.length", 5);
    cy.get('[data-testid="insight-empty"]').should("not.exist");
    cy.get('[data-testid="personal-summary"], [data-testid="insight-not-evaluated"], [data-testid="insight-withheld"]').should("not.exist");
    cy.contains("The difference could be down to chance").should("not.exist");
    cy.document().then(({ documentElement }) => {
      expect(documentElement.scrollWidth).to.be.at.most(documentElement.clientWidth);
    });
  });

  it("shows a short history with no diagnostic lists, missing metrics or practice placeholders", () => {
    games = 3;
    cy.intercept("GET", "**/api/steam/backend/me/analytics/insights/v2*", { body: { data: {
      scope: { type: "PERSONAL" }, population: { games },
      personalStats: { progress: { groups: [{ games, wins: 1, from: "2026-03-01", to: "2026-03-02" }] } },
      notEvaluated: [{ rule: { id: "personal.recent-form", version: 1 }, reason: "NOT_ENOUGH_GAMES" }]
    } } });
    cy.visit("/analitika?tab=insights");
    cy.get('[data-testid="progress-chart"]', { timeout: 30000 }).should("contain", "33.3%");
    cy.get(".ip-metrics button").should("have.length", 1).and("contain", "Win rate");
    cy.contains("button", "By month").should("not.exist");
    cy.get('[data-testid="insight-not-evaluated"], [data-testid="practice-plan"], [data-testid="hero-comparisons"]').should("not.exist");
    cy.contains(/Practice comparisons need|Not checked yet|No statistically reliable/).should("not.exist");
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
    cy.get('[data-testid="saved-games"] li').first().find(".an-history-hero").click();
    cy.location("pathname").should("eq", "/analitika");
    cy.get('[data-testid="saved-games"] li').eq(1).find(".an-history-hero").click();
    cy.location("pathname").should("eq", "/analitika/igre/9000001233");
  });

  it("shows a single saved game list, retaining pending and failed work without duplicate ready games", () => {
    games = 25;
    const matches = Array.from({ length: 6 }, (_, index) => ({
      id: `import-${index}`,
      dotaMatchId: String(9000001233 - index),
      status: index === 5 ? "error" : "ready"
    }));
    matches.push({ id: "new", dotaMatchId: "9000008888", status: "queued" });
    cy.intercept("GET", "**/api/steam/backend/me/match-imports", { body: { data: matches } });
    cy.intercept("POST", "**/api/steam/backend/me/match-imports/recent", {
      body: { data: { found: 5, queued: 0, requeued: 0, alreadyImported: 5 } }
    }).as("recent");
    cy.visit("/analitika");
    cy.contains("button", "Import my recent matches", { timeout: 30000 }).click();
    cy.wait("@recent");
    cy.contains("output", "Found 5 recent games. Nothing new to import. 5 already imported.").should("be.visible");
    cy.contains("Match detail requests").should("not.exist");
    cy.contains("li", "Match 9000008888").should("contain", "Queued");
    cy.contains("li", "Match 9000001228").should("contain", "Details failed");
    cy.get('.an-imports a[href="/analitika/igre/9000001233"]').should("have.length", 1);
  });

  it("refreshes the saved list when a different detail is ready and the queue size stays the same", () => {
    games = 1;
    cy.intercept("GET", "**/api/steam/backend/me/match-imports", (req) => {
      req.reply({ data: [{ id: "latest", dotaMatchId: games === 1 ? "9000001111" : "9000001233", status: "ready" }] });
    }).as("jobs");
    cy.intercept("POST", "**/api/steam/backend/me/match-imports/recent", (req) => {
      games = 2;
      req.reply({ data: { found: 1, queued: 1, requeued: 0, alreadyImported: 0 } });
    });
    cy.visit("/analitika");
    cy.wait("@jobs");
    cy.get('[data-testid="history-total"]').should("contain", "1 saved game");
    cy.contains("button", "Import my recent matches").click();
    cy.get('[data-testid="history-total"]').should("contain", "2 saved games");
    cy.get('.an-imports a[href="/analitika/igre/9000001233"]').should("have.length", 1);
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

/// <reference types="cypress" />

/**
 * The player's Analytics page: the Me tab (phase 3: #162, #163, #164), tab links and the filter bar.
 * `/me/analytics/snapshot` and `/me/analytics/form` are stubbed to the contract in docs/personal-analytics-snapshot-api.md,
 * so most tests run without imported games. Me is rendered on the server for a direct visit, where `cy.intercept` can't
 * reach, so the stubbed tests open Team first and switch to Me in the browser. Needs the seeded demo player.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

const SNAPSHOT_URL = /\/api\/me\/analytics\/snapshot(\?|$)/;
const FORM_URL = /\/api\/me\/analytics\/form(\?|$)/;
const LEGACY_PERSONAL_URL = /\/api\/me\/analytics(\?|$)/;
const HEROES_URL = /\/api\/me\/analytics\/heroes(\?|$)/;
const TABS = '[aria-label="Analytics sections"] [role="tab"]';
// The header subtitle carries the snapshot's game count ("42 games · as of …").
const SUBTITLE = ".ui-page-subtitle";

type State = "EMPTY" | "INSUFFICIENT_DATA" | "PARTIAL" | "OK";
type Json = Record<string, unknown>;

const noFilters = { from: null, heroId: null, teamId: null, to: null, tournamentId: null };

/** One row of the Heroes list, enough for the page to know the hero has games. */
function heroRow(heroId: string): Json {
  return { heroId, heroName: "Test Hero", losses: 1, matches: 3, winRate: 66.7, wins: 2 };
}

function snapshot(state: State, games: number, overrides: Json = {}): Json {
  const empty = games === 0;

  return {
    asOf: "2026-12-04T17:00:00Z",
    coverage: {
      applicationLinkedGames: empty ? 0 : games - 2,
      eligibleGames: games,
      excluded: { missingHero: state === "PARTIAL" ? 2 : 0, missingPlayedAt: 0, unknownOutcome: state === "PARTIAL" ? 1 : 0 },
      imports: { failed: state === "PARTIAL" ? 1 : 0, pending: state === "PARTIAL" ? 3 : 0 },
      parsedGames: empty ? 0 : games - 1,
      standaloneGames: empty ? 0 : 2,
      unparsedGames: empty ? 0 : 1
    },
    filters: noFilters,
    heroes: empty
      ? []
      : [{ dotaHeroId: 1, games, heroId: "hero-1", iconUrl: null, kda: 5.1, losses: 1, name: "Anti-Mage", winRate: 66.67, wins: games - 1 }],
    minimumSample: 5,
    recentMatches: empty
      ? []
      : [
          {
            assists: 7, context: "standalone", deaths: 2, dotaMatchId: "8960991322", durationSeconds: 2140, gpm: 640,
            heroIconUrl: null, heroId: "hero-1", heroName: "Anti-Mage", kills: 9, matchGameId: "game-1", parsed: false,
            playedAt: "2026-12-03T21:40:00Z", side: "RADIANT", teamName: null, tournamentName: null, won: true, xpm: 702
          },
          {
            assists: 11, context: "application", deaths: 5, dotaMatchId: "8960991000", durationSeconds: 2500, gpm: 480,
            heroIconUrl: null, heroId: "hero-1", heroName: "Anti-Mage", kills: 4, matchGameId: "game-2", parsed: true,
            playedAt: "2026-12-02T20:00:00Z", side: "DIRE", teamName: "Night Owls", tournamentName: "Winter Cup", won: false,
            xpm: 560
          }
        ],
    state,
    summary: empty
      ? { avgAssists: null, avgDeaths: null, avgGpm: null, avgHeroDamage: null, avgKills: null, avgXpm: null, games: 0, kda: null, losses: 0, winRate: null, wins: 0 }
      : { avgAssists: 11.02, avgDeaths: 4.12, avgGpm: 512.4, avgHeroDamage: 21544.2, avgKills: 7.31, avgXpm: 598.1, games, kda: 4.45, losses: 1, winRate: 59.52, wins: games - 1 },
    timeContext: empty
      ? { firstPlayedAt: null, lastPlayedAt: null }
      : { firstPlayedAt: "2026-05-13T10:02:00Z", lastPlayedAt: "2026-12-03T21:40:00Z" },
    ...overrides
  };
}

function slice(results: ("W" | "L")[]): Json {
  const wins = results.filter((result) => result === "W").length;
  const games = results.length;

  return {
    avgGpm: games ? 530.2 : null,
    avgXpm: games ? 610 : null,
    firstPlayedAt: games ? "2026-12-01T18:00:00Z" : null,
    games,
    kda: games ? 4.8 : null,
    lastPlayedAt: games ? "2026-12-03T21:40:00Z" : null,
    losses: games - wins,
    results,
    winRate: games ? Number(((wins / games) * 100).toFixed(2)) : null,
    wins
  };
}

function splitRow(key: string, games: number, minimumSample = 5): Json {
  return { games, insufficient: games < minimumSample, kda: games ? 4.4 : null, key, losses: Math.floor(games / 2), winRate: games ? 50 : null, wins: Math.ceil(games / 2) };
}

function form(state: State, totalGames: number): Json {
  const many = totalGames >= 20;
  const current5: ("W" | "L")[] = many ? ["W", "L", "W", "W", "L"] : (["W", "L", "W"] as ("W" | "L")[]).slice(0, totalGames);

  return {
    asOf: "2026-12-04T17:00:00Z",
    filters: noFilters,
    minimumSample: 5,
    splits: {
      context: [splitRow("application", Math.max(0, totalGames - 2)), splitRow("standalone", Math.min(2, totalGames))],
      side: [splitRow("RADIANT", Math.ceil(totalGames / 2)), splitRow("DIRE", Math.floor(totalGames / 2))],
      sideUnknownGames: 0
    },
    state,
    totalGames,
    windows: [5, 10, 20].map((size) => ({
      comparable: many && size <= 10,
      complete: many || totalGames >= size,
      current: slice(many ? (size === 5 ? current5 : Array.from({ length: size }, (_, index) => (index % 3 ? "W" : "L"))) : current5),
      previous: slice(many && size <= 10 ? (size === 5 ? ["L", "W", "L", "W", "L"] : Array.from({ length: size }, () => "L")) : []),
      size
    }))
  };
}

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.contains("button", /^Skip$/, { timeout: 20_000 }).click({ force: true });
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

function stubTeamAndImports() {
  cy.intercept("GET", /\/api\/me\/team\/analytics(\?|$)/, {
    body: { data: { recentTeamMatches: [], rosterPerformance: [], team: null, teamSummary: [] } }
  }).as("team");
  cy.intercept("GET", /\/api\/me\/match-imports(\?|$)/, { body: { data: [] } }).as("imports");
}

/** Opens Team (rendered in the browser), then Me, so Me's requests go through the stubs. */
function openMeInBrowser() {
  cy.visit("/analitika?tab=team");
  cy.wait("@team", { timeout: 30_000 });
  cy.contains(TABS, /^Me$/).click();
}

describe("player personal analytics", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
    stubTeamAndImports();
    login(demoPlayerEmail);
  });

  it("shows the snapshot and recent form from their own requests, without the legacy personal fan-out", () => {
    let legacyCalls = 0;
    cy.intercept("GET", LEGACY_PERSONAL_URL, (request) => {
      legacyCalls += 1;
      request.reply({ data: {} });
    });
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("PARTIAL", 42) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");

    openMeInBrowser();
    cy.wait(["@snapshot", "@form"], { timeout: 30_000 });

    cy.get(SUBTITLE).should("contain", "42 games");
    cy.get('[data-testid="personal-summary"]')
      .should("contain", "Top hero")
      .and("contain", "Anti-Mage")
      .and("contain", "4.45")
      .and("contain", "59.5%")
      .and("contain", "512");
    cy.get('[data-testid="personal-recent-match"]').should("have.length", 2);
    cy.get('[data-testid="personal-recent-match"]').first().should("contain", "Own import").and("contain", "Basic stats");
    cy.get('[data-testid="personal-recent-match"]').last().should("contain", "Tournament").and("not.contain", "Basic stats");

    cy.get('[data-testid="personal-form"]').within(() => {
      cy.get('[data-testid="personal-form-strip"] li.is-win').should("have.length", 3);
      cy.get('[data-testid="personal-form-sample"]').should("have.text", "5 of 5 games");
      cy.get('[data-testid="personal-form-change"]').should("have.text", "+20.0 pp");
      cy.contains("button", "Last 20").click();
      cy.get('[data-testid="personal-form-change"]').should("not.exist");
      cy.contains("No comparison yet").should("be.visible");
    });

    cy.then(() => expect(legacyCalls, "legacy /me/analytics calls on the overview").to.eq(0));
  });

  it("keeps the snapshot when recent form fails, and retries only the failed panel", () => {
    let formFails = true;
    let snapshotCalls = 0;
    cy.intercept("GET", SNAPSHOT_URL, (request) => {
      snapshotCalls += 1;
      request.reply({ data: snapshot("OK", 42) });
    }).as("snapshot");
    cy.intercept("GET", FORM_URL, (request) => {
      request.reply(formFails ? { statusCode: 500, body: { message: "boom" } } : { body: { data: form("OK", 42) } });
    }).as("form");

    openMeInBrowser();
    cy.wait(["@snapshot", "@form"], { timeout: 30_000 });

    cy.get('[data-testid="personal-form"]').should("contain", "couldn't be loaded").and("not.contain", "boom");
    cy.contains("section", "Top heroes").should("contain", "Anti-Mage");

    cy.then(() => {
      formFails = false;
    });
    cy.get('[data-testid="personal-form"]').contains("button", "Try again").click();
    cy.wait("@form");
    cy.get('[data-testid="personal-form"] [data-testid="personal-form-strip"]').should("be.visible");
    cy.then(() => expect(snapshotCalls, "snapshot is not refetched by the form retry").to.eq(1));
  });

  it("keeps recent form when the snapshot fails", () => {
    cy.intercept("GET", SNAPSHOT_URL, { statusCode: 503, body: {} }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");

    openMeInBrowser();
    cy.wait(["@snapshot", "@form"], { timeout: 30_000 });

    cy.get('[data-testid="personal-snapshot"]').should("contain", "couldn't be loaded");
    cy.get('[data-testid="personal-form"] [data-testid="personal-form-strip"]').should("be.visible");
  });

  it("sends no personal request while another tab is open, and reuses the result when Me reopens", () => {
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("OK", 42) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");

    cy.visit("/analitika?tab=team");
    cy.wait("@team", { timeout: 30_000 });
    cy.contains("No active team").should("be.visible");
    // Give a stray request time to show up before counting.
    cy.wait(1_000);
    cy.get("@snapshot.all").should("have.length", 0);
    cy.get("@form.all").should("have.length", 0);

    cy.contains(TABS, /^Me$/).click();
    cy.wait(["@snapshot", "@form"]);
    cy.get(SUBTITLE).should("contain", "42 games");

    cy.contains(TABS, /^Team$/).click();
    cy.contains("No active team").should("be.visible");
    cy.contains(TABS, /^Me$/).click();
    cy.get(SUBTITLE).should("contain", "42 games");
    cy.get("@snapshot.all").should("have.length", 1);
    cy.get("@form.all").should("have.length", 1);
  });

  it("never lets an older response replace the result for newer filters", () => {
    cy.intercept("GET", SNAPSHOT_URL, (request) => {
      if (request.url.includes("from=")) {
        request.reply({ body: { data: snapshot("OK", 22) } });
      } else {
        // The unfiltered request answers last.
        request.reply({ body: { data: snapshot("OK", 11) }, delay: 2_500 });
      }
    }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");

    openMeInBrowser();
    cy.wait("@form", { timeout: 30_000 });
    cy.get('[data-testid="personal-snapshot"] [role="status"]').should("exist");

    // Change the filters while the first snapshot request is still open. A null state makes the Next router treat
    // this as an outside URL change and sync its search params.
    cy.window().then((win) => {
      win.history.replaceState(null, "", "/analitika?from=2026-11-01T00:00");
    });

    cy.get(SUBTITLE, { timeout: 10_000 }).should("contain", "22 games");
    cy.wait(3_000);
    cy.get(SUBTITLE).should("contain", "22 games").and("not.contain", "11 games");
    cy.get("@snapshot.all").then((calls) => {
      const fromValues = (calls as unknown as { request: { url: string } }[])
        .map((call) => new URL(call.request.url).searchParams.get("from"))
        .filter((value): value is string => value !== null);
      // The local date-time from the URL is sent as a UTC instant.
      expect(fromValues).to.deep.eq([new Date("2026-11-01T00:00").toISOString()]);
    });
  });

  it("explains an empty result and points to Import my recent matches", () => {
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("EMPTY", 0) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("EMPTY", 0) } }).as("form");

    openMeInBrowser();
    cy.wait(["@snapshot", "@form"], { timeout: 30_000 });

    cy.get('[data-testid="personal-snapshot"]').within(() => {
      cy.get('[data-testid="personal-empty"]')
        .should("contain", "No analytics data yet.")
        .and("contain", "Import my recent matches");
    });
    cy.get('[data-testid="personal-summary"]').should("not.exist");
    cy.get('[data-testid="personal-form"]').should("contain", "No games to show recent form for.");
    cy.contains("button", "Import my recent matches").should("be.visible");
    cy.contains("h2", "Your imports").should("be.visible");
  });

  it("uses the same filters for benchmarks and recovers from an empty selection", () => {
    cy.intercept("GET", SNAPSHOT_URL, (request) => {
      const filtered = Boolean(request.query.from);
      request.reply({ data: snapshot(filtered ? "EMPTY" : "OK", filtered ? 0 : 42) });
    });
    cy.intercept("GET", FORM_URL, (request) => {
      const filtered = Boolean(request.query.from);
      request.reply({ data: form(filtered ? "EMPTY" : "OK", filtered ? 0 : 42) });
    });
    cy.intercept("GET", /\/api\/me\/analytics\/benchmarks\?/, (request) => {
      request.reply({
        data: { gamesInWindow: request.query.from ? 0 : 10, state: request.query.from ? "EMPTY" : "OK" }
      });
    }).as("benchmarks");

    openMeInBrowser();
    cy.wait("@benchmarks");
    cy.get('[data-testid="personal-benchmarks-sample"]').should("contain", "10 games used");
    cy.get('[data-testid="analytics-filter-bar"]').contains("label", "Time").find("select").select("30d");
    cy.wait("@benchmarks").its("request.query").should("have.property", "from");
    cy.get('[data-testid="personal-empty"]').should("contain", "No analytics data for the selected filters.");
    cy.get('[data-testid="personal-form"]').should("contain", "No games to show recent form for.");
    cy.get('[data-testid="personal-benchmarks-empty"]').should("contain", "No benchmark data for the selected filters.");
    cy.get('[data-testid="analytics-filter-bar"]').contains("button", "Reset").click();
    cy.wait("@benchmarks").its("request.query").should("not.have.property", "from");
    cy.get('[data-testid="personal-benchmarks-sample"]').should("contain", "10 games used");
  });

  it("shows raw numbers without trends for a small sample", () => {
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("INSUFFICIENT_DATA", 3) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("INSUFFICIENT_DATA", 3) } }).as("form");

    openMeInBrowser();
    cy.wait(["@snapshot", "@form"], { timeout: 30_000 });

    cy.get(SUBTITLE).should("contain", "3 games");
    cy.get('[data-testid="personal-form"]').within(() => {
      cy.contains("Small sample").should("be.visible");
      cy.contains("Only 3 games so far. At least 5 are needed").should("be.visible");
      cy.get('[data-testid="personal-form-sample"]').should("have.text", "3 of 5 games");
      cy.get('[data-testid="personal-form-incomplete"]').should("contain", "Not enough games");
      cy.get('[data-testid="personal-form-change"]').should("not.exist");
      cy.get('[data-testid="personal-split-RADIANT"]').should("contain", "Not enough games");
      cy.get('[data-testid="personal-split-standalone"]').should("not.exist");
    });
  });

  it("renders Me on the server: a direct visit sends no snapshot or form request from the browser", () => {
    let browserCalls = 0;
    cy.intercept("GET", SNAPSHOT_URL, () => {
      browserCalls += 1;
    });
    cy.intercept("GET", FORM_URL, () => {
      browserCalls += 1;
    });

    cy.visit("/analitika");
    cy.get('[data-testid="personal-snapshot"]', { timeout: 30_000 }).should("be.visible");
    cy.get('[data-testid="personal-form"]').should("be.visible");
    cy.wait(1_000);
    cy.then(() => expect(browserCalls, "browser snapshot/form requests").to.eq(0));
  });

  it("maps old tab links to the new tabs and rewrites the URL", () => {
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("OK", 42) } });
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } });
    cy.intercept("GET", HEROES_URL, { body: { data: [] } }).as("heroes");

    cy.visit("/analitika?tab=overview");
    cy.contains(TABS, /^Me$/, { timeout: 30_000 }).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", "");

    cy.visit("/analitika?tab=personal");
    cy.contains(TABS, /^Heroes$/, { timeout: 30_000 }).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", "?tab=heroes");
    cy.contains("tournament games only").should("be.visible");

    cy.visit("/analitika?tab=public");
    cy.contains(TABS, /^Me$/, { timeout: 30_000 }).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", "");
  });

  it("opens Me from Heroes while a hero is selected, and keeps the hero for Heroes", () => {
    const heroId = "00000000-0000-4000-8000-000000000001";
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("OK", 42) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");
    // The selected hero must be in the hero list, or the page clears the selection as having no games.
    cy.intercept("GET", HEROES_URL, { body: { data: [heroRow(heroId)] } }).as("heroes");

    cy.visit(`/analitika?tab=heroes&selectedHeroId=${heroId}`);
    // The heroes request comes from the browser, so the page is interactive once it has been sent.
    cy.wait("@heroes", { timeout: 30_000 });
    cy.contains(TABS, /^Heroes$/).should("have.attr", "aria-selected", "true");

    cy.contains(TABS, /^Me$/).click();
    cy.contains(TABS, /^Me$/).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", `?tab=me&selectedHeroId=${heroId}`);
    cy.wait(1_000);
    cy.contains(TABS, /^Me$/).should("have.attr", "aria-selected", "true");

    cy.contains(TABS, /^Heroes$/).click();
    cy.location("search").should("eq", `?tab=heroes&selectedHeroId=${heroId}`);
  });

  it("reads the old heroId link as a hero selection", () => {
    const heroId = "00000000-0000-4000-8000-000000000001";
    cy.intercept("GET", HEROES_URL, { body: { data: [heroRow(heroId)] } }).as("heroes");

    cy.visit(`/analitika?heroId=${heroId}`);
    cy.wait("@heroes", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.has("heroId"), "the hero is not a data filter").to.eq(false);
    });
    cy.contains(TABS, /^Heroes$/).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", `?tab=heroes&selectedHeroId=${heroId}`);
  });

  it("restores the same filters, tab and hero after a reload", () => {
    const heroId = "00000000-0000-4000-8000-000000000001";
    const search = `?tab=heroes&range=30d&selectedHeroId=${heroId}`;
    cy.intercept("GET", HEROES_URL, { body: { data: [heroRow(heroId)] } }).as("heroes");

    cy.visit(`/analitika${search}`);
    cy.wait("@heroes", { timeout: 30_000 });
    cy.location("search").should("eq", search);

    cy.reload();
    cy.wait("@heroes", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.get("from"), "the 30-day window is sent again").to.match(/^\d{4}-/);
    });
    cy.contains(TABS, /^Heroes$/).should("have.attr", "aria-selected", "true");
    cy.get('[data-testid="analytics-filter-bar"]').contains("label", "Time").find("select")
      .find("option:selected").should("have.text", "Last 30 days");
    // The hero list has rendered with the hero still selected, so the page has had its chance to rewrite the URL.
    cy.get("tr.an-row-selected").should("contain", "Test Hero");
    cy.location("search").should("eq", search);
  });

  it("applies the filter bar at once and keeps it in the URL", () => {
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("OK", 42) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");

    openMeInBrowser();
    cy.wait(["@snapshot", "@form"], { timeout: 30_000 });

    cy.get('[data-testid="analytics-filter-bar"]').within(() => {
      cy.contains("Own imports are hidden").should("not.exist");
      cy.contains("label", "Time").find("select").select("Last 30 days");
    });
    cy.wait("@snapshot").then((call) => {
      const from = new URL(call.request.url).searchParams.get("from");
      expect(from, "from instant").to.match(/^\d{4}-\d{2}-\d{2}T/);
      const days = (Date.now() - new Date(String(from)).getTime()) / 86_400_000;
      expect(days).to.be.within(29.9, 30.1);
    });
    cy.location("search").should("eq", "?range=30d");

    cy.get('[data-testid="analytics-filter-bar"]').contains("button", "Reset").click();
    cy.location("search").should("eq", "");

    // Team has its own filter bar (time and tournament), without the team filter.
    cy.contains(TABS, /^Team$/).click();
    cy.get('[data-testid="analytics-filter-bar"]').should("exist").and("not.contain", "All teams");
  });

  it("notes that own imports are hidden while a tournament is selected", () => {
    const tournamentId = "11111111-2222-4333-8444-555555555555";
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("OK", 42) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");
    // The page drops a tournament the filter cannot offer, so the list must contain this one.
    cy.intercept("GET", /\/api\/public\/tournaments\?/, {
      body: {
        data: {
          items: [{ id: tournamentId, slug: "test-cup", startsAt: "2026-11-01T00:00:00Z", status: "live", title: "Test Cup" }],
          page: { hasNext: false, hasPrevious: false, page: 0, size: 50, totalElements: 1, totalPages: 1 }
        }
      }
    });

    cy.visit(`/analitika?tab=team`);
    cy.wait("@team", { timeout: 30_000 });
    cy.window().then((win) => {
      win.history.replaceState(null, "", `/analitika?tournamentId=${tournamentId}`);
    });
    cy.wait("@snapshot", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.get("tournamentId")).to.eq(tournamentId);
    });
    cy.get('[data-testid="analytics-filter-bar"]').should("contain", "Own imports are hidden while a team or tournament is selected.");
  });
});

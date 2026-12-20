/// <reference types="cypress" />

/**
 * The player's Analytics page: the Me tab (phase 3: #162, #163, #164), the Heroes tab (Hero Analytics V2, 27. Nadgradi
 * Hero Analytics na različico V2, docs/reference/hero-analytics-v2.md), tab links and the filter bar.
 * `/me/analytics/snapshot` and `/me/analytics/form` are stubbed to the contract in docs/reference/personal-analytics-snapshot-api.md,
 * so most tests run without imported games. Me is rendered on the server for a direct visit, where `cy.intercept` can't
 * reach, so the stubbed tests open Team first and switch to Me in the browser. Needs the seeded demo player.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

const SNAPSHOT_URL = /\/api\/me\/analytics\/snapshot(\?|$)/;
const FORM_URL = /\/api\/me\/analytics\/form(\?|$)/;
const LEGACY_PERSONAL_URL = /\/api\/me\/analytics(\?|$)/;
const HEROES_URL = /\/api\/me\/analytics\/heroes\/v2(\?|$)/;
const HERO_CATALOG_URL = /\/api\/lookups\/heroes(\?|$)/;
const TABS = '[aria-label="Analytics sections"] [role="tab"]';
// The header subtitle carries the snapshot's game count ("42 games · as of …").
const SUBTITLE = ".ui-page-subtitle";

type State = "EMPTY" | "INSUFFICIENT_DATA" | "PARTIAL" | "OK";
type Json = Record<string, unknown>;

const noFilters = { from: null, heroId: null, teamId: null, to: null, tournamentId: null };

const PLAYED = "00000000-0000-4000-8000-000000000001";
const FEW = "00000000-0000-4000-8000-000000000002";
const NEVER = "00000000-0000-4000-8000-000000000003";

/** One Hero Analytics V2 metric with its sample. */
function heroMetric(key: string, value: number | null, games: number, coveragePct = 100): Json {
  return {
    coveragePct: games === 0 ? null : coveragePct,
    firstPlayedAt: games === 0 ? null : "2026-11-01T18:00:00Z",
    games,
    key,
    lastPlayedAt: games === 0 ? null : "2026-11-20T18:00:00Z",
    sufficient: games >= 5,
    value
  };
}

function heroRef(id: string, name: string): Json {
  return { dotaHeroId: null, iconUrl: null, id, name, slug: null, status: "ACTIVE" };
}

function heroRowV2(id: string, name: string, games: number, heroDamageGames = games): Json {
  return {
    firstPlayedAt: "2026-11-01T18:00:00Z",
    games,
    hero: heroRef(id, name),
    lastPlayedAt: "2026-11-20T18:00:00Z",
    losses: games - Math.ceil(games / 2),
    metrics: [
      heroMetric("winRate", 60, games),
      heroMetric("kda", 3.2, games),
      heroMetric("gpm", 540, games),
      heroMetric("xpm", 610, games),
      heroMetric("heroDamage", heroDamageGames === 0 ? null : 18000, heroDamageGames, (heroDamageGames / games) * 100)
    ],
    sufficient: games >= 5,
    usagePct: (games / 9) * 100,
    wins: Math.ceil(games / 2)
  };
}

function recentGame(index: number, won: boolean): Json {
  return {
    assists: 9,
    context: index % 2 ? "standalone" : "application",
    deaths: 3 + index,
    dotaMatchId: String(8100000000 + index),
    durationSeconds: 2100,
    experiencePerMinute: 600 + index,
    goldPerMinute: 520 + index * 10,
    heroDamage: 15000 + index * 500,
    kda: 3 + index / 10,
    kills: 6,
    matchGameId: `00000000-0000-4000-9000-00000000000${index}`,
    parsed: true,
    playedAt: `2026-11-${String(20 - index).padStart(2, "0")}T18:00:00Z`,
    tournamentName: index % 2 ? null : "Winter Cup",
    won
  };
}

/** The detail of a played hero: a verdict, the comparison with the player's average and recent form. */
function playedSelection(): Json {
  const games = [true, false, true, true, false, true, true].map((won, index) => recentGame(index, won));
  return {
    firstPlayedAt: "2026-11-01T18:00:00Z",
    games: 7,
    hero: heroRef(PLAYED, "Test Hero"),
    lastPlayedAt: "2026-11-20T18:00:00Z",
    losses: 2,
    mastery: { basis: ["winRate", "gpm"], better: 4, reason: "4 of 10 compared metrics better than your average, 0 worse.", verdict: "STRONG", worse: 0 },
    metrics: [
      { baseline: heroMetric("winRate", 55.56, 9), delta: 15.87, direction: "BETTER", hero: heroMetric("winRate", 71.43, 7), higherIsBetter: true, key: "winRate" },
      { baseline: heroMetric("towerDamage", 1800, 3, 33.3), delta: null, direction: null, hero: heroMetric("towerDamage", null, 0), higherIsBetter: true, key: "towerDamage" }
    ],
    outsideHeroFilter: false,
    recentForm: {
      changes: [],
      comparable: false,
      current: {
        avgDeaths: 5, avgGpm: 540, avgHeroDamage: 16000, avgXpm: 610, firstPlayedAt: "2026-11-16T18:00:00Z", games: 5, kda: 3.2,
        lastPlayedAt: "2026-11-20T18:00:00Z", losses: 2, results: ["W", "L", "W", "W", "L"], winRate: 60, wins: 3
      },
      games,
      previous: {
        avgDeaths: 8, avgGpm: 600, avgHeroDamage: 18000, avgXpm: 640, firstPlayedAt: "2026-11-13T18:00:00Z", games: 2, kda: 3.6,
        lastPlayedAt: "2026-11-14T18:00:00Z", losses: 0, results: ["W", "W"], winRate: 100, wins: 2
      },
      windowSize: 5
    },
    state: "OK",
    usagePct: 77.78,
    wins: 5
  };
}

/** A hero with no games in the filters: an empty detail, no verdict. */
function emptySelection(id: string, name: string): Json {
  return {
    firstPlayedAt: null,
    games: 0,
    hero: heroRef(id, name),
    lastPlayedAt: null,
    losses: 0,
    mastery: null,
    metrics: [],
    outsideHeroFilter: false,
    recentForm: { changes: [], comparable: false, current: null, games: [], previous: null, windowSize: 5 },
    state: "EMPTY",
    usagePct: null,
    wins: 0
  };
}

/** A Hero Analytics V2 answer: Test Hero (7 games) and Rare Hero (2 games), one game with an unknown hero. */
function heroAnalytics(selected: Json | null = null, heroes: Json[] = [heroRowV2(PLAYED, "Test Hero", 7, 3), heroRowV2(FEW, "Rare Hero", 2)]): Json {
  return {
    asOf: "2026-12-08T10:00:00Z",
    baseline: { games: 9, metrics: [heroMetric("winRate", 55.56, 9)] },
    coverage: {
      applicationLinkedGames: 6, failedImports: 0, games: heroes.length === 0 ? 0 : 10, missingPlayedAtGames: 0, parsedGames: 4,
      pendingImports: 0, standaloneGames: 4, unknownHeroGames: heroes.length === 0 ? 0 : 1, unknownOutcomeGames: 0
    },
    heroes,
    minimumSample: 5,
    scope: { from: null, heroFilterId: null, selectedHeroId: selected ? (selected.hero as Json).id : null, teamId: null, to: null, tournamentId: null },
    selected,
    state: heroes.length === 0 ? "EMPTY" : "OK",
    unknownHeroes: heroes.length === 0 ? [] : [{ dotaHeroId: 999123, games: 1 }],
    window: { firstPlayedAt: null, from: null, lastPlayedAt: null, to: null }
  };
}

/**
 * Stubs Hero Analytics V2: the table request (no selectedHeroId) as `@heroes`, a detail request as `@heroDetail`
 * answered by `detail` for the hero it asks about.
 */
function stubHeroes(detail: (heroId: string) => Json | null = () => playedSelection(), heroes?: Json[]) {
  cy.intercept("GET", HERO_CATALOG_URL, {
    body: {
      data: [
        { dotaHeroId: 2, heroId: NEVER, iconUrl: null, imageUrl: null, localizedName: "Never Played", name: "npc_dota_hero_never" },
        { dotaHeroId: 1, heroId: PLAYED, iconUrl: null, imageUrl: null, localizedName: "Test Hero", name: "npc_dota_hero_test" }
      ]
    }
  }).as("heroCatalog");
  cy.intercept("GET", HEROES_URL, (request) => {
    const selectedHeroId = new URL(request.url).searchParams.get("selectedHeroId");
    request.alias = selectedHeroId ? "heroDetail" : "heroes";
    request.reply({ data: heroAnalytics(selectedHeroId ? detail(selectedHeroId) : null, heroes) });
  });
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
    windows: [5, 10, 20].map((size) => {
      const comparable = many && size <= 10;
      const current: ("W" | "L")[] = !many || size === 5
        ? current5
        : Array.from({ length: size }, (_, index) => (index % 3 ? "W" : "L"));
      const previous: ("W" | "L")[] = size === 5 ? ["L", "W", "L", "W", "L"] : Array(size).fill("L");
      return {
        comparable,
        complete: many || totalGames >= size,
        current: slice(current),
        previous: slice(comparable ? previous : []),
        size
      };
    })
  };
}

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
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
    cy.contains(TABS, /^Team$/).should("have.attr", "aria-selected", "true");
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
    cy.get('[data-testid="personal-snapshot"] output[aria-busy="true"]').should("exist");

    // Change the filters while the first snapshot request is still open. A null state makes the Next router treat
    // this as an outside URL change and sync its search params.
    cy.window().then((win) => {
      win.history.replaceState(null, "", "/analitika?from=2026-11-01T00:00");
    });

    cy.get(SUBTITLE, { timeout: 10_000 }).should("contain", "22 games");
    // Wait for both the new result and the delayed response before checking the final selection.
    cy.wait(["@snapshot", "@snapshot"]);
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
    cy.contains(TABS, /^Me$/).should("have.attr", "aria-selected", "true");
    cy.contains(TABS, /^Heroes$/).click();
    cy.location("search").should("include", "tab=heroes");
    cy.then(() => expect(browserCalls, "browser snapshot/form requests").to.eq(0));
  });

  it("maps old tab links to the new tabs and rewrites the URL", () => {
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("OK", 42) } });
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } });
    stubHeroes(undefined, []);

    cy.visit("/analitika?tab=overview");
    cy.contains(TABS, /^Me$/, { timeout: 30_000 }).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", "");

    cy.visit("/analitika?tab=personal");
    cy.contains(TABS, /^Heroes$/, { timeout: 30_000 }).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", "?tab=heroes");
    cy.wait("@heroes", { timeout: 30_000 });
    cy.contains("No analytics data yet.").should("be.visible");

    cy.visit("/analitika?tab=public");
    cy.contains(TABS, /^Me$/, { timeout: 30_000 }).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", "");
  });

  it("opens Me from Heroes while a hero is selected, and keeps the hero for Heroes", () => {
    const heroId = PLAYED;
    cy.intercept("GET", SNAPSHOT_URL, { body: { data: snapshot("OK", 42) } }).as("snapshot");
    cy.intercept("GET", FORM_URL, { body: { data: form("OK", 42) } }).as("form");
    stubHeroes();

    cy.visit(`/analitika?tab=heroes&selectedHeroId=${heroId}`);
    // The heroes request comes from the browser, so the page is interactive once it has been sent.
    cy.wait("@heroes", { timeout: 30_000 });
    cy.contains(TABS, /^Heroes$/).should("have.attr", "aria-selected", "true");

    cy.contains(TABS, /^Me$/).click();
    cy.contains(TABS, /^Me$/).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", `?tab=me&selectedHeroId=${heroId}`);
    cy.wait(["@snapshot", "@form"]);
    cy.get(SUBTITLE).should("contain", "42 games");
    cy.contains(TABS, /^Me$/).should("have.attr", "aria-selected", "true");

    cy.contains(TABS, /^Heroes$/).click();
    cy.location("search").should("eq", `?tab=heroes&selectedHeroId=${heroId}`);
  });

  it("reads the old heroId link as a hero selection", () => {
    const heroId = PLAYED;
    stubHeroes();

    cy.visit(`/analitika?heroId=${heroId}`);
    cy.wait("@heroes", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.has("heroId"), "the hero is not a data filter").to.eq(false);
    });
    cy.wait("@heroDetail").then((call) => {
      const params = new URL(call.request.url).searchParams;
      expect(params.get("selectedHeroId")).to.eq(heroId);
      expect(params.has("heroId"), "the hero is not a data filter").to.eq(false);
    });
    cy.contains(TABS, /^Heroes$/).should("have.attr", "aria-selected", "true");
    cy.location("search").should("eq", `?tab=heroes&selectedHeroId=${heroId}`);
  });

  it("restores the same filters, tab and hero after a reload", () => {
    const heroId = PLAYED;
    const search = `?tab=heroes&range=30d&selectedHeroId=${heroId}`;
    stubHeroes();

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

  it("shows every hero metric with its sample, marks too few games and names unknown heroes", () => {
    stubHeroes();

    cy.visit("/analitika?tab=heroes");
    cy.wait("@heroes", { timeout: 30_000 });

    cy.get('[data-testid="heroes-table"]').within(() => {
      cy.contains("tr", "Test Hero").within(() => {
        cy.get('td[data-label="Games"]').should("contain", "7").and("have.attr", "data-sufficient", "true");
        cy.get('td[data-label="Win rate"]').should("contain", "60.0%").and("have.attr", "data-sample", "7");
        // Hero damage has a value in 3 of the 7 games: its own sample, too few.
        cy.get('td[data-label="Hero damage"]').should("have.attr", "data-sample", "3").and("contain", "3 games · too few");
      });
      cy.contains("tr", "Rare Hero").within(() => {
        cy.get('td[data-label="Games"]').should("contain", "too few").and("have.attr", "data-sufficient", "false");
        cy.get('td[data-label="KDA"]').should("have.attr", "data-sufficient", "false");
      });
    });
    cy.get('[data-testid="heroes-unknown"]').should("contain", "Dota id 999123 (1 game)");
  });

  it("opens a hero's detail without touching the table request or the URL filters", () => {
    stubHeroes();

    cy.visit("/analitika?tab=heroes&range=30d");
    cy.wait("@heroes", { timeout: 30_000 }).then((call) => {
      expect(new URL(call.request.url).searchParams.has("selectedHeroId")).to.eq(false);
    });
    cy.get("@heroes.all").should("have.length", 1);

    cy.contains('[data-testid="heroes-table"] button', "Test Hero").click();
    cy.wait("@heroDetail").then((call) => {
      const params = new URL(call.request.url).searchParams;
      expect(params.get("selectedHeroId")).to.eq(PLAYED);
      expect(params.get("from"), "the same 30-day filter").to.match(/^\d{4}-/);
      expect(params.has("heroId") || params.has("heroFilterId"), "the selection is not a hero filter").to.eq(false);
    });
    cy.location("search").should("eq", `?tab=heroes&range=30d&selectedHeroId=${PLAYED}`);
    cy.get("@heroes.all").should("have.length", 1);

    cy.get('[data-testid="hero-detail"]').within(() => {
      cy.get('[data-testid="hero-detail-name"]').should("have.text", "Test Hero");
      cy.get('[data-testid="hero-verdict"] [data-verdict="STRONG"]').should("contain", "Strong hero");
      cy.get('[data-testid="hero-baseline"] tr[data-metric="winRate"]').should("contain", "71.4%").and("contain", "7 games").and("contain", "Better");
      // No value on this hero: no data, no direction, never a zero.
      cy.get('[data-testid="hero-baseline"] tr[data-metric="towerDamage"]').should("contain", "no data").and("contain", "Too few")
        .and("not.contain", "0.0");
      cy.get('[data-testid="hero-form-strip"] li').should("have.length", 7);
      cy.get('[data-testid="hero-form-table"]').should("have.attr", "data-comparable", "false");
      cy.get('[data-testid="hero-form"]').should("contain", "Comparing your form needs 10 games on this hero; you have 7.");
      cy.get('[data-testid="hero-games"] tbody tr').should("have.length", 7);
    });
  });

  it("opens a never-played hero from the picker as an empty detail without a verdict, and keeps it selected", () => {
    stubHeroes((heroId) => (heroId === NEVER ? emptySelection(NEVER, "Never Played") : playedSelection()));

    cy.visit("/analitika?tab=heroes");
    cy.wait(["@heroes", "@heroCatalog"], { timeout: 30_000 });
    cy.get('[data-testid="hero-picker"]').select("Never Played");
    cy.wait("@heroDetail").its("request.url").should("contain", `selectedHeroId=${NEVER}`);

    cy.get('[data-testid="hero-detail"]').within(() => {
      cy.get('[data-testid="hero-detail-name"]').should("have.text", "Never Played");
      cy.get('[data-testid="hero-empty"]').should("contain", "No games on this hero yet.");
      cy.get('[data-testid="hero-verdict"]').should("not.exist");
    });
    cy.get('[data-testid="hero-picker"]').find("option:selected").should("have.text", "Never Played");
    cy.location("search").should("eq", `?tab=heroes&selectedHeroId=${NEVER}`);
    cy.get("@heroes.all").should("have.length", 1);
  });
});

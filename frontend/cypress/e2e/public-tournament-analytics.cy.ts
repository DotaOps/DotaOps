/// <reference types="cypress" />

/**
 * The Analytics tab of a public tournament as a guest (32. Implementiraj Tournament Analytics V1): public results, team filters
 * and layout at phone widths.
 *
 * The tournament and team are found through the public API, never hardcoded. Pass the API base as
 * `--env API_URL=<backend>/api` (default: the README's http://localhost:8080/api).
 */

const DEFAULT_API_URL = "http://localhost:8080/api";
/** The Next.js dev server compiles a route on its first visit. */
const FIRST_LOAD = 120_000;
const LOAD = 30_000;

interface Coverage {
  gamesImported: number;
  gamesPlayed: number;
}

interface Pick {
  coverage: Coverage;
  team: { id: string; name: string } | null;
  tournamentId: string;
  tournamentSlug: string;
}

function apiUrl(): Cypress.Chainable<string> {
  return cy.env(["API_URL"]).then((env) => String(env.API_URL || DEFAULT_API_URL).replace(/\/+$/, ""));
}

/** The first public tournament with matches and an imported game, else the first one with matches. */
function pickTournament(): Cypress.Chainable<Pick> {
  return apiUrl().then((api) =>
    cy.request(`${api}/public/tournaments?size=100`).then((list) => {
      const items: Array<{ slug: string }> = list.body.data.items;
      let fallback: Pick | null = null;
      const find = (index: number): Cypress.Chainable<Pick> | Pick => {
        if (index >= items.length) {
          if (fallback) {
            return fallback;
          }
          throw new Error("No public tournament has matches; seed the demo data first.");
        }

        return cy.request(`${api}/public/tournaments/${items[index].slug}`).then((detail) => {
          const data = detail.body.data;
          if (!(data.matches ?? []).length) {
            return find(index + 1);
          }

          return cy.request(`${api}/public/tournaments/${data.id}/analytics`).then((analytics) => {
            const body = analytics.body.data;
            const team = (body.options.teams as Array<{ id: string | null; name: string | null }>).find(
              (entry) => entry.id && entry.name
            );
            const pick: Pick = {
              coverage: body.coverage,
              team: team ? { id: team.id as string, name: team.name as string } : null,
              tournamentId: data.id,
              tournamentSlug: data.slug
            };
            if (body.coverage.gamesImported > 0) {
              return pick;
            }
            fallback ??= pick;
            return find(index + 1);
          });
        });
      };

      return find(0);
    })
  );
}

/**
 * The tab, once React has hydrated it: the server-rendered tab is visible before that and a click then does nothing.
 * React keeps the props of a hydrated element under a `__reactProps$…` key.
 */
function hydratedTab(label: string) {
  return cy
    .contains('[role="tab"]', new RegExp(`^${label}$`), { timeout: FIRST_LOAD })
    .should(($tab) => {
      expect(Object.keys($tab[0]).some((key) => key.startsWith("__reactProps$")), "hydrated").to.eq(true);
    });
}

function openAnalyticsTab(pick: Pick) {
  cy.visit(`/turnirji/${pick.tournamentSlug}`, { timeout: FIRST_LOAD });
  hydratedTab("Analytics").click();
  cy.get('[role="tab"][aria-selected="true"]').should("have.text", "Analytics");
}

describe("tournament analytics tab (guest)", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("shows tournament stats without import notices and narrows to a team", () => {
    pickTournament().then((pick) => {
      cy.intercept("GET", `**/public/tournaments/${pick.tournamentId}/analytics*`).as("analytics");
      openAnalyticsTab(pick);
      cy.wait("@analytics", { timeout: LOAD }).its("request.url").should("not.include", "teamId=");

      cy.get(".td-an-body", { timeout: LOAD }).should("be.visible").and("not.contain.text", "imported");
      cy.get(".td-an-coverage").should("not.exist");
      if (pick.coverage.gamesImported > 0) {
        cy.contains("h3", "Teams").should("be.visible");
        cy.contains("h3", "Hero meta").should("be.visible");
      }

      if (!pick.team) {
        cy.log("The tournament lists no team to filter by.");
        return;
      }

      const team = pick.team;
      cy.contains(".ui-field", "Team").find("select").select(team.id);
      cy.wait("@analytics").its("request.url").should("include", `teamId=${team.id}`);
      cy.get(".td-an[aria-busy='false']", { timeout: LOAD }).should("exist");
      cy.contains("button", "Clear filters").should("be.visible");
      cy.contains("section[aria-labelledby='td-an-teams'] tbody tr", team.name).should("exist");

      cy.contains("button", "Clear filters").click();
      cy.contains(".ui-field", "Team").find("select").should("have.value", "");
    });
  });

  it("shows filtered tournament results without confidence placeholders and keeps the empty state short", () => {
    pickTournament().then((pick) => {
      const base = `**/public/tournaments/${pick.tournamentId}`;
      const data = {
        series: { total: 4 },
        coverage: { gamesPlayed: 12, gamesImported: 12, gamesWithDraft: 10 },
        sides: { games: 12, radiantWins: 7, direWins: 5 },
        heroes: [
          { hero: { name: "Razor", slug: "razor" }, picks: 8, wins: 3, losses: 5 },
          { hero: { name: "Chen" }, picks: 1, wins: 1, losses: 0, bans: 8 }
        ]
      };
      cy.intercept("GET", `${base}/analytics*`, (req) => {
        const empty = { series: { total: 2, scheduled: 2 }, coverage: {} };
        req.reply({ data: req.query.from ? empty : data });
      }).as("scope");
      cy.intercept("GET", `${base}/insights*`, {
        body: { data: {
          scope: { type: "TOURNAMENT" }, population: { games: 12 }, insights: [],
          withheld: [{ id: "side", rule: { id: "tournament.side-balance" }, metric: { key: "winRate" }, reason: "DIFFERENCE_NOT_STABLE" }]
        } }
      }).as("insights");
      openAnalyticsTab(pick);
      cy.wait("@insights");
      cy.get('[data-testid="tournament-sides"]').should("contain", "Radiant led by 2 games");
      cy.get('[data-testid="tournament-draft"]').should("contain", "Razor").and("contain", "37.5%");
      cy.window().then((win) => { cy.stub(win, "open").as("openHero"); });
      cy.contains('[data-testid="tournament-draft"] li', "Razor").find("strong").click({ ctrlKey: true });
      cy.get("@openHero").should("have.been.calledOnceWithExactly",
        new URL("/stats/heroes/razor", Cypress.config("baseUrl")!).href, "_blank", "noopener");
      cy.contains('[data-testid="tournament-draft"] button', "Bans").click();
      cy.get('[data-testid="tournament-draft"]').should("contain", "Chen").and("contain", "80%");
      cy.get('[data-testid="insight-empty"], [data-testid="insight-withheld"]').should("not.exist");
      cy.contains(".ui-field", "From").find("input").type("2026-12-31");
      cy.get(".td-an[aria-busy='false']").should("exist");
      cy.get('[data-testid="insight-empty"]').should("have.text", "Insights not available here.");
      cy.get('[data-testid="insight-feed"]').should("not.exist");
    });
  });

  it("says so when the date range is backwards", () => {
    pickTournament().then((pick) => {
      openAnalyticsTab(pick);
      cy.get(".td-an-body", { timeout: LOAD }).should("be.visible");
      cy.contains(".ui-field", "From").find("input").type("2026-12-31");
      cy.contains(".ui-field", "To").find("input").type("2026-01-01");
      cy.contains("The start date is after the end date.").should("be.visible");
    });
  });

  it("keeps the Analytics tab inside a phone's width", () => {
    cy.viewport(375, 812);
    pickTournament().then((pick) => {
      openAnalyticsTab(pick);
      cy.get(".td-an-body", { timeout: LOAD }).should("be.visible");
      cy.document().should((doc) => {
        const { clientWidth, scrollWidth } = doc.documentElement;
        expect(scrollWidth, `scrollWidth <= clientWidth (${clientWidth})`).to.be.at.most(clientWidth);
      });
    });
  });
});

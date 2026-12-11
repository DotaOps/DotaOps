/// <reference types="cypress" />

/**
 * The public team, player and series pages reached from a tournament page as a guest (38. Javne strani za ekipe,
 * igralce in tekme): the Teams tab with roster snapshots, team and player links, the series link of a match row, and
 * no sideways scroll on a phone.
 *
 * The tournament, team, player and match are found through the public API, never hardcoded. Pass the API base as
 * `--env API_URL=<backend>/api` (default: the README's http://localhost:8080/api).
 */

const DEFAULT_API_URL = "http://localhost:8080/api";
/** The Next.js dev server compiles a route on its first visit. */
const FIRST_LOAD = 120_000;
const LOAD = 30_000;
const UUID = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

interface RosterMember {
  name: string;
  profileId: string | null;
}

interface Team {
  name: string;
  roster: RosterMember[];
  slug: string | null;
}

interface MatchTeam {
  id: string | null;
  name: string | null;
}

interface Match {
  matchId: string;
  status: string;
  teamA: MatchTeam | null;
  teamB: MatchTeam | null;
}

interface Pick {
  match: Match | null;
  player: RosterMember;
  team: Team;
  title: string;
  tournamentSlug: string;
}

function apiUrl(): Cypress.Chainable<string> {
  return cy.env(["API_URL"]).then((env) => String(env.API_URL || DEFAULT_API_URL).replace(/\/+$/, ""));
}

/** The first public tournament with a linked team whose roster has a player with an account. */
function pickTournament(): Cypress.Chainable<Pick> {
  return apiUrl().then((api) =>
    cy.request(`${api}/public/tournaments?size=100`).then((list) => {
      const items: Array<{ slug: string }> = list.body.data.items;
      const find = (index: number): Cypress.Chainable<Pick> => {
        if (index >= items.length) {
          throw new Error("No public tournament has a team with a roster player; seed the demo data first.");
        }

        return cy.request(`${api}/public/tournaments/${items[index].slug}`).then((detail): Cypress.Chainable<Pick> | Pick => {
          const data = detail.body.data;
          const teams: Team[] = data.teams ?? [];
          const team = teams.find((entry) => entry.slug && entry.roster.some((member) => member.profileId));
          if (!team) {
            return find(index + 1);
          }

          const matches: Match[] = data.matches ?? [];
          return {
            match: matches.find((entry) => entry.status !== "cancelled" && entry.teamA?.id && entry.teamB?.id) ?? null,
            player: team.roster.find((member) => member.profileId) as RosterMember,
            team,
            title: data.title,
            tournamentSlug: data.slug
          };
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

function openTeamsTab(pick: Pick) {
  cy.visit(`/turnirji/${pick.tournamentSlug}`, { timeout: FIRST_LOAD });
  hydratedTab("Teams").click();
  cy.get('[role="tab"][aria-selected="true"]').should("have.text", "Teams");
}

describe("public pages from a tournament (guest)", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("lists the teams with their rosters and opens a team page that lists the tournament", () => {
    pickTournament().then((pick) => {
      openTeamsTab(pick);

      cy.get(`section[aria-label="${pick.team.name}"]`).within(() => {
        cy.contains("a", pick.team.name).should("have.attr", "href", `/stats/teams/${pick.team.slug}`);
        cy.contains(pick.player.name).should("be.visible");
      });
      // No card repeats its name as the tag line (no "OG / OG").
      cy.get("section.td-team-card").each(($card) => {
        const name = $card.find(".td-team-card-name").text().trim().toLowerCase();
        const subtitle = $card.find(".td-team-card-title .ui-muted").text().trim().toLowerCase();
        expect(subtitle, `${name} subtitle`).not.to.eq(name);
      });
      cy.get(`section[aria-label="${pick.team.name}"]`).contains("a", pick.team.name).click();

      cy.location("pathname", { timeout: FIRST_LOAD }).should("eq", `/stats/teams/${pick.team.slug}`);
      cy.contains("h1", pick.team.name, { timeout: FIRST_LOAD }).should("be.visible");
      cy.get("section#tournaments", { timeout: LOAD }).within(() => {
        cy.contains("a", pick.title).should("have.attr", "href", `/turnirji/${pick.tournamentSlug}`);
      });
    });
  });

  it("opens a roster player's page, which lists the tournament with the team", () => {
    pickTournament().then((pick) => {
      openTeamsTab(pick);

      cy.get(`section[aria-label="${pick.team.name}"]`)
        .contains("a", pick.player.name)
        .should("have.attr", "href")
        .and("match", /^\/stats\/players\/[0-9a-f-]{36}$/);
      cy.get(`section[aria-label="${pick.team.name}"]`).contains("a", pick.player.name).click();

      cy.location("pathname", { timeout: FIRST_LOAD }).should("eq", `/stats/players/${pick.player.profileId?.toLowerCase()}`);
      cy.contains("h1", pick.player.name, { timeout: FIRST_LOAD }).should("be.visible");
      cy.get("section#tournaments", { timeout: LOAD }).within(() => {
        cy.contains("tr", pick.title).should("contain.text", pick.team.name);
      });
    });
  });

  it("links a match row to its series page", () => {
    pickTournament().then((pick) => {
      if (!pick.match) {
        cy.log("The tournament has no match with both teams; nothing to link.");
        return;
      }

      expect(pick.match.matchId, "match id").to.match(UUID);
      cy.visit(`/turnirji/${pick.tournamentSlug}`, { timeout: FIRST_LOAD });
      hydratedTab("Matches").click();
      cy.get(`a.td-series-link[href="/stats/series/${pick.match.matchId}"]`, { timeout: LOAD }).first().click();
      cy.location("pathname", { timeout: FIRST_LOAD }).should("eq", `/stats/series/${pick.match.matchId}`);
      cy.get("h1", { timeout: FIRST_LOAD }).should("contain.text", pick.match.teamA?.name ?? "");
    });
  });

  it("keeps the Teams tab inside a phone's width", () => {
    cy.viewport(375, 812);
    pickTournament().then((pick) => {
      openTeamsTab(pick);
      cy.get(`section[aria-label="${pick.team.name}"]`).should("be.visible");
      cy.document().should((doc) => {
        const { clientWidth, scrollWidth } = doc.documentElement;
        expect(scrollWidth, `scrollWidth <= clientWidth (${clientWidth})`).to.be.at.most(clientWidth);
      });
    });
  });
});

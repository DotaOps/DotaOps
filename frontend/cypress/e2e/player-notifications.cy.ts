/// <reference types="cypress" />

/**
 * The notification inbox and the header's unread count (36. Implementiraj Notification Inbox in admin diagnostiko,
 * docs/notifications.md). The /me/notifications API is stubbed with a small in-memory server, so read markers survive a
 * reload the way the backend keeps them, and paging, empty and error states can be shown. The last test reads the real
 * backend. Needs the seeded demo player.
 */

const demoPassword = String(Cypress.env("DEMO_PASSWORD"));
const demoPlayerEmail = String(Cypress.env("DEMO_PLAYER_EMAIL"));

const TOURNAMENT = "11111111-0000-4000-8000-000000000001";
const BELL = "a.app-notifications-link";
const BADGE = ".app-notifications-badge";
const ROWS = "li.notif-item";

interface FakeNotification {
  createdAt: string;
  id: string;
  message: string;
  readAt: string | null;
  target: { matchId: string | null; tournamentId: string | null; tournamentSlug: string | null };
  title: string;
  type: string;
}

function login(email: string) {
  cy.visit("/login");
  cy.get('input[type="email"]').clear().type(email);
  cy.get('input[type="password"]').clear().type(demoPassword, { log: false });
  cy.contains("button", /^Login$/).click();
  cy.contains("button", /^Skip$/, { timeout: 20_000 }).click({ force: true });
  cy.location("pathname", { timeout: 30_000 }).should("not.eq", "/login");
}

/** `count` notifications, newest first, one minute apart; the first `unread` are unread. */
function notifications(count: number, unread: number): FakeNotification[] {
  return Array.from({ length: count }, (_, index) => ({
    createdAt: new Date(Date.now() - (index + 1) * 60_000).toISOString(),
    id: `00000000-0000-4000-8000-${String(index + 1).padStart(12, "0")}`,
    message: `Sporočilo ${index + 1}.`,
    readAt: index < unread ? null : new Date(Date.now() - 30_000).toISOString(),
    target: { matchId: null, tournamentId: TOURNAMENT, tournamentSlug: "winter-cup" },
    title: `Obvestilo ${index + 1}`,
    type: index === 0 ? "team_application_approved" : "match_scheduled"
  }));
}

describe("player notification inbox", () => {
  let rows: FakeNotification[];
  let failNextInbox: boolean;

  const unread = () => rows.filter((row) => row.readAt === null).length;

  beforeEach(() => {
    rows = notifications(23, 2);
    failNextInbox = false;
    cy.clearCookies();
    cy.clearLocalStorage();

    cy.intercept("GET", "**/api/me/notifications/inbox*", (request) => {
      if (failNextInbox) {
        failNextInbox = false;
        request.reply({ statusCode: 500, body: { message: "Notifications are unavailable." } });
        return;
      }

      const url = new URL(request.url);
      const page = Number(url.searchParams.get("page") ?? 0);
      const size = Number(url.searchParams.get("size") ?? 20);
      const totalPages = Math.ceil(rows.length / size);

      request.reply({
        data: {
          items: rows.slice(page * size, page * size + size),
          page: {
            hasNext: (page + 1) * size < rows.length,
            hasPrevious: page > 0,
            page,
            size,
            totalElements: rows.length,
            totalPages
          },
          unreadCount: unread()
        }
      });
    }).as("inbox");
    cy.intercept("GET", "**/api/me/notifications/unread-count", (request) => {
      request.reply({ data: { unreadCount: unread() } });
    }).as("unreadCount");
    cy.intercept("POST", "**/api/me/notifications/read-all", (request) => {
      const updatedCount = unread();
      rows = rows.map((row) => ({ ...row, readAt: row.readAt ?? new Date().toISOString() }));
      request.reply({ data: { updatedCount } });
    }).as("readAll");
    cy.intercept("POST", "**/api/me/notifications/*/read", (request) => {
      const id = request.url.split("/").at(-2);
      const row = rows.find((candidate) => candidate.id === id);

      if (!row) {
        request.reply({ statusCode: 404, body: { message: "Notification not found." } });
        return;
      }

      row.readAt ??= new Date().toISOString();
      request.reply({ data: { ...row, channel: "in_app", status: "delivered" } });
    }).as("readOne");
  });

  it("shows the unread count in the header and pages through the inbox", () => {
    login(demoPlayerEmail);

    cy.get(BELL, { timeout: 30_000 }).should("have.attr", "aria-label", "Notifications, 2 unread");
    cy.get(BADGE).should("have.text", "2");
    cy.get(BELL).click();

    cy.location("pathname").should("eq", "/obvestila");
    cy.contains("h1", "Notifications").should("be.visible");
    cy.contains("2 unread notifications.").should("be.visible");
    cy.get(ROWS).should("have.length", 20);
    cy.get(`${ROWS}.is-unread`).should("have.length", 2);
    cy.get(ROWS).first().within(() => {
      cy.contains("Application approved").should("be.visible");
      cy.contains("Obvestilo 1").should("be.visible");
      cy.contains("a", "Open tournament").should("have.attr", "href", "/turnirji/winter-cup");
    });
    cy.contains("1–20 of 23").should("be.visible");
    cy.contains("button", "Previous").should("be.disabled");

    cy.contains("button", "Next").click();
    cy.contains("21–23 of 23").should("be.visible");
    cy.get(ROWS).should("have.length", 3);
    cy.contains("button", "Next").should("be.disabled");
    cy.contains("button", "Previous").click();
    cy.contains("1–20 of 23").should("be.visible");
  });

  it("keeps read markers and the count after a reload", () => {
    login(demoPlayerEmail);
    cy.visit("/obvestila");

    cy.get(`${ROWS}.is-unread`, { timeout: 30_000 }).should("have.length", 2);
    cy.get(ROWS).first().contains("button", "Mark read").click();
    cy.wait("@readOne");
    cy.get(ROWS).first().should("not.have.class", "is-unread");
    cy.contains("1 unread notification.").should("be.visible");
    cy.get(BADGE).should("have.text", "1");

    cy.reload();
    cy.get(ROWS, { timeout: 30_000 }).first().should("not.have.class", "is-unread");
    cy.get(`${ROWS}.is-unread`).should("have.length", 1);
    cy.get(BADGE).should("have.text", "1");

    cy.contains("button", "Mark all read").click();
    cy.wait("@readAll");
    cy.contains("Everything is read.").should("be.visible");
    cy.get(`${ROWS}.is-unread`).should("have.length", 0);
    cy.get(BADGE).should("not.exist");
    cy.get(BELL).should("have.attr", "aria-label", "Notifications");
    cy.contains("button", "Mark all read").should("be.disabled");

    cy.reload();
    cy.contains("Everything is read.", { timeout: 30_000 }).should("be.visible");
    cy.get(BADGE).should("not.exist");
  });

  it("shows an empty inbox, and an error that can be retried", () => {
    rows = [];
    login(demoPlayerEmail);
    cy.visit("/obvestila");

    cy.contains("No notifications yet", { timeout: 30_000 }).should("be.visible");
    cy.contains("button", "Mark all read").should("be.disabled");
    cy.get(".notif-pager").should("not.exist");

    rows = notifications(1, 1);
    failNextInbox = true;
    cy.reload();
    cy.contains("Notifications are unavailable.", { timeout: 30_000 }).should("be.visible");
    cy.contains("button", "Try again").click();
    cy.get(ROWS).should("have.length", 1);
    cy.contains("Notifications are unavailable.").should("not.exist");
  });
});

describe("player notification inbox on the real backend", () => {
  beforeEach(() => {
    cy.clearCookies();
    cy.clearLocalStorage();
  });

  it("loads the player's own inbox and agrees with the header", () => {
    cy.intercept("GET", "**/api/me/notifications/inbox*").as("inbox");
    login(demoPlayerEmail);
    cy.visit("/obvestila");

    cy.wait("@inbox", { timeout: 30_000 }).then(({ response }) => {
      expect(response?.statusCode).to.eq(200);
      const unreadCount = Number(response?.body?.data?.unreadCount ?? 0);

      if (unreadCount === 0) {
        cy.get(BADGE).should("not.exist");
      } else {
        cy.get(BADGE).should("have.text", unreadCount > 99 ? "99+" : String(unreadCount));
      }
    });
    cy.get("body").should(($body) => {
      expect($body.find(`${ROWS}, .ui-empty`).length).to.be.greaterThan(0);
    });
  });
});

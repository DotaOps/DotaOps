import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  inboxApiPath,
  notificationLink,
  notificationsLinkLabel,
  notificationTypeLabel,
  pageRangeText,
  receivedText,
  testNotificationSummary,
  unreadBadgeText,
  unreadSummary
} from "./notification-model.ts";
import {
  mapInboxNotification,
  mapNotificationInbox,
  mapReadAt,
  mapTestNotificationChannels,
  mapUnreadCount
} from "./notification-parse.ts";

const TOURNAMENT = "11111111-0000-4000-8000-000000000001";
const MATCH = "22222222-0000-4000-8000-000000000002";
const NOW = Date.parse("2026-12-08T12:00:00Z");

function item(overrides: Record<string, unknown> = {}) {
  return {
    createdAt: "2026-12-08T11:55:00Z",
    id: "n-1",
    message: "Your team Radiant was approved for the tournament Winter Cup.",
    readAt: null,
    target: { matchId: null, tournamentId: TOURNAMENT, tournamentSlug: "winter-cup" },
    title: "Team approved",
    type: "team_application_approved",
    ...overrides
  };
}

describe("notification inbox parser", () => {
  it("maps a page with its meta and the unread count of all pages", () => {
    const inbox = mapNotificationInbox({
      items: [item(), item({ id: "n-2", readAt: "2026-12-08T11:58:00Z", type: "match_scheduled" })],
      page: { hasNext: true, hasPrevious: false, page: 0, size: 20, totalElements: 45, totalPages: 3 },
      unreadCount: 7
    });

    assert.equal(inbox.items.length, 2);
    assert.equal(inbox.items[0].type, "team_application_approved");
    assert.equal(inbox.items[0].readAt, null);
    assert.equal(inbox.items[1].readAt, "2026-12-08T11:58:00Z");
    assert.deepEqual(inbox.items[0].target, { matchId: null, tournamentId: TOURNAMENT, tournamentSlug: "winter-cup" });
    assert.deepEqual(inbox.page, { hasNext: true, hasPrevious: false, page: 0, size: 20, totalElements: 45, totalPages: 3 });
    assert.equal(inbox.unreadCount, 7);
  });

  it("drops rows without an id or a time and keeps an unknown type as a plain notification", () => {
    const inbox = mapNotificationInbox({
      items: [item({ id: null }), item({ createdAt: "" }), item({ type: "discord_linked", target: null }), "x"],
      page: {},
      unreadCount: -3
    });

    assert.equal(inbox.items.length, 1);
    assert.equal(inbox.items[0].type, null);
    assert.deepEqual(inbox.items[0].target, { matchId: null, tournamentId: null, tournamentSlug: null });
    assert.equal(inbox.unreadCount, 0);
    assert.equal(inbox.page.totalElements, 1);
  });

  it("fills a missing title and message", () => {
    const notification = mapInboxNotification(item({ message: null, title: " " }));

    assert.equal(notification?.title, "Notification");
    assert.equal(notification?.message, "");
  });

  it("rejects an answer that is not an inbox", () => {
    assert.throws(() => mapNotificationInbox(null));
    assert.throws(() => mapNotificationInbox({ items: "none" }));
  });

  it("reads the unread count and the read time", () => {
    assert.equal(mapUnreadCount({ unreadCount: 4 }), 4);
    assert.throws(() => mapUnreadCount({}));
    assert.equal(mapReadAt({ readAt: "2026-12-08T12:00:00Z" }), "2026-12-08T12:00:00Z");
    assert.equal(mapReadAt(null), null);
  });
});

describe("notification model", () => {
  it("asks for a page of twenty", () => {
    assert.equal(inboxApiPath(0), "/me/notifications/inbox?page=0&size=20");
    assert.equal(inboxApiPath(-2), "/me/notifications/inbox?page=0&size=20");
    assert.equal(inboxApiPath(3, 10), "/me/notifications/inbox?page=3&size=10");
  });

  it("links each type to where it is handled", () => {
    const target = { matchId: MATCH, tournamentId: TOURNAMENT, tournamentSlug: "winter-cup" };

    assert.deepEqual(notificationLink({ target, type: "team_application_submitted" }), {
      href: `/organizator?tournamentId=${TOURNAMENT}&slug=winter-cup&view=registrations`,
      label: "Review applications"
    });
    assert.equal(notificationLink({ target, type: "team_application_approved" })?.href, "/turnirji/winter-cup");
    assert.equal(notificationLink({ target, type: "team_application_rejected" })?.href, "/turnirji/winter-cup");
    // A scheduled match names the tournament by its id only.
    assert.equal(
      notificationLink({ target: { ...target, tournamentSlug: null }, type: "match_scheduled" })?.href,
      `/turnirji/${TOURNAMENT}`
    );
    assert.equal(notificationLink({ target, type: "system" }), null);
    assert.equal(notificationLink({ target, type: null }), null);
    assert.equal(
      notificationLink({ target: { ...target, tournamentSlug: null }, type: "team_application_submitted" })?.href,
      `/organizator?tournamentId=${TOURNAMENT}&view=registrations`
    );
    assert.equal(
      notificationLink({ target: { ...target, tournamentId: null }, type: "team_application_submitted" })?.href,
      "/organizator?slug=winter-cup&view=registrations"
    );
    assert.equal(
      notificationLink({ target: { matchId: null, tournamentId: null, tournamentSlug: null }, type: "team_application_submitted" }),
      null
    );
    assert.equal(
      notificationLink({ target: { matchId: null, tournamentId: null, tournamentSlug: null }, type: "match_scheduled" }),
      null
    );
  });

  it("labels the types", () => {
    assert.equal(notificationTypeLabel("team_application_submitted"), "New application");
    assert.equal(notificationTypeLabel("match_scheduled"), "Match scheduled");
    assert.equal(notificationTypeLabel(null), "Notification");
  });

  it("shows the badge only for unread notifications, up to 99+", () => {
    assert.equal(unreadBadgeText(null), null);
    assert.equal(unreadBadgeText(0), null);
    assert.equal(unreadBadgeText(7), "7");
    assert.equal(unreadBadgeText(99), "99");
    assert.equal(unreadBadgeText(120), "99+");
    assert.equal(notificationsLinkLabel(3), "Notifications, 3 unread");
    assert.equal(notificationsLinkLabel(0), "Notifications");
    assert.equal(unreadSummary(0), "Everything is read.");
    assert.equal(unreadSummary(1), "1 unread notification.");
    assert.equal(unreadSummary(12), "12 unread notifications.");
  });

  it("says how long ago a notification came", () => {
    assert.equal(receivedText("2026-12-08T11:59:30Z", NOW), "just now");
    assert.equal(receivedText("2026-12-08T11:55:00Z", NOW), "5 min ago");
    assert.equal(receivedText("2026-12-08T09:00:00Z", NOW), "3 h ago");
    assert.equal(receivedText("2026-12-07T11:00:00Z", NOW), "1 day ago");
    assert.equal(receivedText("2026-12-05T12:00:00Z", NOW), "3 days ago");
    assert.equal(receivedText("2026-11-01T12:00:00Z", NOW), "Nov 1, 2026");
    assert.equal(receivedText("not a date", NOW), "");
  });

  it("names the rows of a page", () => {
    const page = { hasNext: true, hasPrevious: true, page: 1, size: 20, totalElements: 45, totalPages: 3 };

    assert.equal(pageRangeText(page, 20), "21–40 of 45");
    assert.equal(pageRangeText({ ...page, page: 2 }, 5), "41–45 of 45");
    assert.equal(pageRangeText({ ...page, totalElements: 0 }, 0), "");
  });
});

describe("test notification (admin)", () => {
  it("reads the channels it was queued on, in a fixed order and without unknown ones", () => {
    assert.deepEqual(mapTestNotificationChannels({ channels: ["discord", "in_app", "sms"] }), ["in_app", "discord"]);
    assert.deepEqual(mapTestNotificationChannels({ channels: [] }), []);
    assert.throws(() => mapTestNotificationChannels({}), /invalid test notification/);
    assert.throws(() => mapTestNotificationChannels(null), /invalid test notification/);
  });

  it("says where the test was queued and which channel was left out", () => {
    assert.equal(
      testNotificationSummary(["in_app", "email", "discord"]),
      "Test notification queued in the app, by email and as a Discord message. It is sent within a minute."
    );
    assert.equal(
      testNotificationSummary(["in_app", "discord"]),
      "Test notification queued in the app and as a Discord message. It is sent within a minute. "
        + "Email is off or cannot reach your account."
    );
    assert.equal(
      testNotificationSummary(["in_app"]),
      "Test notification queued in the app. Email and Discord are off or cannot reach your account."
    );
    assert.equal(testNotificationSummary([]), "No test notification was queued.");
  });
});

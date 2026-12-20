import { organizerHref } from "./organizer-links.ts";
import type { InboxNotification, NotificationKind, NotificationPage } from "./notification-data";

export const INBOX_PAGE_SIZE = 20;
export const UNREAD_COUNT_PATH = "/me/notifications/unread-count";
/** The inbox page. */
export const INBOX_HREF = "/obvestila";

export function inboxApiPath(page: number, size = INBOX_PAGE_SIZE) {
  return `/me/notifications/inbox?page=${Math.max(0, Math.trunc(page))}&size=${size}`;
}

const TYPE_LABELS: Record<NotificationKind, string> = {
  match_scheduled: "Match scheduled",
  system: "System",
  team_application_approved: "Application approved",
  team_application_rejected: "Application rejected",
  team_application_submitted: "New application"
};

export function notificationTypeLabel(type: NotificationKind | null) {
  return type ? TYPE_LABELS[type] : "Notification";
}

export interface NotificationLink {
  href: string;
  label: string;
}

/**
 * Where a notification leads: a new application to the organizer's registrations of the tournament; a decision and a
 * scheduled match to the tournament page. `null` when it has no target (a system notice, or an incomplete one).
 */
export function notificationLink(notification: Pick<InboxNotification, "target" | "type">): NotificationLink | null {
  const { tournamentId, tournamentSlug } = notification.target;
  const tournament = tournamentSlug ?? tournamentId;

  switch (notification.type) {
    case "team_application_submitted":
      return tournamentId || tournamentSlug
        ? {
            href: organizerHref({ id: tournamentId, slug: tournamentSlug }, "registrations"),
            label: "Review applications"
          }
        : null;
    case "team_application_approved":
    case "team_application_rejected":
      return tournament ? { href: `/turnirji/${encodeURIComponent(tournament)}`, label: "Open tournament" } : null;
    case "match_scheduled":
      return tournament ? { href: `/turnirji/${encodeURIComponent(tournament)}`, label: "See the schedule" } : null;
    default:
      return null;
  }
}

/** The channels one event can be queued on. */
export type NotificationChannelName = "in_app" | "email" | "discord";

/** Admin only: queues a test notification for the caller. */
export const TEST_NOTIFICATION_PATH = "/admin/notifications/test";

const CHANNEL_PLACES: Record<NotificationChannelName, string> = {
  discord: "as a Discord message",
  email: "by email",
  in_app: "in the app"
};

/**
 * What an admin reads after asking for a test notification: where it was queued, and which of email and Discord was
 * left out (the channel is off, or the admin has no address or no linked Discord account).
 */
export function testNotificationSummary(channels: readonly NotificationChannelName[]) {
  if (channels.length === 0) {
    return "No test notification was queued.";
  }

  const places = channels.map((channel) => CHANNEL_PLACES[channel]);
  const queued = places.length === 1 ? places[0] : `${places.slice(0, -1).join(", ")} and ${places.at(-1)}`;
  const missing = [
    channels.includes("email") ? null : "Email",
    channels.includes("discord") ? null : "Discord"
  ].filter((name): name is string => name !== null);
  const sent = channels.some((channel) => channel !== "in_app") ? " It is sent within a minute." : "";
  const verb = missing.length === 1 ? "is" : "are";
  const left = missing.length === 0 ? "" : ` ${missing.join(" and ")} ${verb} off or cannot reach your account.`;

  return `Test notification queued ${queued}.${sent}${left}`;
}

/** The header badge: nothing at zero, and at most "99+". */
export function unreadBadgeText(count: number | null) {
  if (!count || count <= 0) {
    return null;
  }

  return count > 99 ? "99+" : String(count);
}

export function unreadSummary(count: number) {
  if (count <= 0) {
    return "Everything is read.";
  }

  return count === 1 ? "1 unread notification." : `${count} unread notifications.`;
}

/** The header link's accessible name. */
export function notificationsLinkLabel(count: number | null) {
  return count && count > 0 ? `Notifications, ${count} unread` : "Notifications";
}

const MINUTE = 60_000;
const HOUR = 60 * MINUTE;
const DAY = 24 * HOUR;

const DATE_FORMAT = new Intl.DateTimeFormat("en", { dateStyle: "medium" });
const DATE_TIME_FORMAT = new Intl.DateTimeFormat("en", { dateStyle: "medium", timeStyle: "short" });

/** "just now", "5 min ago", "3 h ago", "2 days ago", then the date. */
export function receivedText(createdAt: string, now: number) {
  const time = Date.parse(createdAt);

  if (Number.isNaN(time)) {
    return "";
  }

  const elapsed = Math.max(0, now - time);

  if (elapsed < MINUTE) {
    return "just now";
  }

  if (elapsed < HOUR) {
    return `${Math.floor(elapsed / MINUTE)} min ago`;
  }

  if (elapsed < DAY) {
    return `${Math.floor(elapsed / HOUR)} h ago`;
  }

  if (elapsed < 7 * DAY) {
    const days = Math.floor(elapsed / DAY);
    return days === 1 ? "1 day ago" : `${days} days ago`;
  }

  return DATE_FORMAT.format(time);
}

/** The full local time, for the tooltip. */
export function receivedAtText(createdAt: string) {
  const time = Date.parse(createdAt);

  return Number.isNaN(time) ? "" : DATE_TIME_FORMAT.format(time);
}

/** "21–40 of 45". */
export function pageRangeText(page: NotificationPage, shown: number) {
  if (page.totalElements <= 0 || shown <= 0) {
    return "";
  }

  const first = page.page * page.size + 1;

  return `${first}–${first + shown - 1} of ${page.totalElements}`;
}

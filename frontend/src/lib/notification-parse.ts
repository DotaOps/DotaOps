import { parseIsRecord as isRecord, parseNum as num, parseText as text } from "./public-game-parse.ts";
import type {
  InboxNotification,
  NotificationInbox,
  NotificationKind,
  NotificationPage,
  NotificationTarget
} from "./notification-data";
import type { NotificationChannelName } from "./notification-model.ts";

const KINDS: readonly NotificationKind[] = [
  "system",
  "team_application_submitted",
  "team_application_approved",
  "team_application_rejected",
  "match_scheduled"
];

function kind(value: unknown): NotificationKind | null {
  return KINDS.find((candidate) => candidate === value) ?? null;
}

function target(value: unknown): NotificationTarget {
  const source = isRecord(value) ? value : {};

  return {
    matchId: text(source.matchId),
    tournamentId: text(source.tournamentId),
    tournamentSlug: text(source.tournamentSlug)
  };
}

/** One inbox row, or `null` when it lacks an id or a time (it could be neither shown in order nor marked read). */
export function mapInboxNotification(value: unknown): InboxNotification | null {
  if (!isRecord(value)) {
    return null;
  }

  const id = text(value.id);
  const createdAt = text(value.createdAt);

  if (!id || !createdAt) {
    return null;
  }

  return {
    createdAt,
    id,
    message: text(value.message) ?? "",
    readAt: text(value.readAt),
    target: target(value.target),
    title: text(value.title) ?? "Notification",
    type: kind(value.type)
  };
}

function page(value: unknown, items: number): NotificationPage {
  const meta = isRecord(value) ? value : {};
  const size = num(meta.size) ?? Math.max(items, 1);

  return {
    hasNext: meta.hasNext === true,
    hasPrevious: meta.hasPrevious === true,
    page: num(meta.page) ?? 0,
    size,
    totalElements: num(meta.totalElements) ?? items,
    totalPages: num(meta.totalPages) ?? (items > 0 ? 1 : 0)
  };
}

/** `GET /api/me/notifications/inbox`'s `data`. */
export function mapNotificationInbox(value: unknown): NotificationInbox {
  if (!isRecord(value) || !Array.isArray(value.items)) {
    throw new Error("Backend returned an invalid notification inbox.");
  }

  const items = value.items
    .map(mapInboxNotification)
    .filter((item): item is InboxNotification => item !== null);

  return {
    items,
    page: page(value.page, items.length),
    unreadCount: Math.max(0, num(value.unreadCount) ?? 0)
  };
}

/** `GET /api/me/notifications/unread-count`'s `data`. */
export function mapUnreadCount(value: unknown): number {
  const count = isRecord(value) ? num(value.unreadCount) : null;

  if (count === null) {
    throw new Error("Backend returned an invalid unread count.");
  }

  return Math.max(0, count);
}

/** `POST /api/me/notifications/{id}/read`'s `data`: when the notification was read. */
export function mapReadAt(value: unknown): string | null {
  return isRecord(value) ? text(value.readAt) : null;
}

const CHANNELS: readonly NotificationChannelName[] = ["in_app", "email", "discord"];

/** `POST /api/admin/notifications/test`'s `data`: the channels the test notification was queued on. */
export function mapTestNotificationChannels(value: unknown): NotificationChannelName[] {
  const channels = isRecord(value) && Array.isArray(value.channels) ? value.channels : null;

  if (channels === null) {
    throw new Error("Backend returned an invalid test notification answer.");
  }

  return CHANNELS.filter((channel) => channels.includes(channel));
}

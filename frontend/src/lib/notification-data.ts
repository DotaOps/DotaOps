import { getApiAuthenticated, postApiAuthenticated } from "@/lib/api";
import {
  inboxApiPath,
  TEST_NOTIFICATION_PATH,
  UNREAD_COUNT_PATH,
  type NotificationChannelName
} from "@/lib/notification-model";
import {
  mapNotificationInbox,
  mapReadAt,
  mapTestNotificationChannels,
  mapUnreadCount
} from "@/lib/notification-parse";

/**
 * The signed-in user's notification inbox (36. Implementiraj Notification Inbox in admin diagnostiko,
 * docs/reference/notifications.md): one page of their in-app notifications, newest first, the unread count for the header,
 * and the read markers. The backend only ever returns the caller's own rows.
 */

/** The notification types the backend writes. A type this client does not know is shown as a plain notification. */
export type NotificationKind =
  | "system"
  | "team_application_submitted"
  | "team_application_approved"
  | "team_application_rejected"
  | "match_scheduled";

/** What a notification is about. Each id is `null` when the notification has none. */
export interface NotificationTarget {
  matchId: string | null;
  tournamentId: string | null;
  tournamentSlug: string | null;
}

export interface InboxNotification {
  createdAt: string;
  id: string;
  message: string;
  readAt: string | null;
  target: NotificationTarget;
  title: string;
  /** `null` for a type this client does not know. */
  type: NotificationKind | null;
}

export interface NotificationPage {
  hasNext: boolean;
  hasPrevious: boolean;
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface NotificationInbox {
  items: InboxNotification[];
  page: NotificationPage;
  /** Unread notifications of all pages. */
  unreadCount: number;
}

export async function getNotificationInbox(page: number, signal?: AbortSignal): Promise<NotificationInbox> {
  const response = await getApiAuthenticated<unknown>(inboxApiPath(page), undefined, { signal, unwrap: false });

  return mapNotificationInbox(dataOf(response));
}

export async function getUnreadNotificationCount(signal?: AbortSignal): Promise<number> {
  return mapUnreadCount(await getApiAuthenticated<unknown>(UNREAD_COUNT_PATH, undefined, { signal }));
}

/** Marks one notification read and returns when it was read (the first time, if it already was). */
export async function markNotificationRead(id: string): Promise<string | null> {
  return mapReadAt(await postApiAuthenticated<unknown>(`/me/notifications/${encodeURIComponent(id)}/read`, {}));
}

/** Marks every notification of the user read and returns how many were unread. */
export async function markAllNotificationsRead(): Promise<number> {
  const response = await postApiAuthenticated<unknown>("/me/notifications/read-all", {});

  return typeof response === "object" && response !== null && "updatedCount" in response
    && typeof response.updatedCount === "number"
    ? response.updatedCount
    : 0;
}

function dataOf(response: unknown) {
  return typeof response === "object" && response !== null && "data" in response ? response.data : response;
}

/**
 * Admin only: queues a test notification for the caller on every channel that reaches them, and returns those
 * channels. Email and Discord are sent by the backend's worker a little later.
 */
export async function sendTestNotification(): Promise<NotificationChannelName[]> {
  return mapTestNotificationChannels(await postApiAuthenticated<unknown>(TEST_NOTIFICATION_PATH, {}));
}

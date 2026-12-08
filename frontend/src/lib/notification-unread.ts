import { getUnreadNotificationCount } from "@/lib/notification-data";

/**
 * The header's unread count, shared with the inbox page so a read marker there updates the badge at once. It is read
 * when the header mounts and again, at most every 30 seconds, on navigation and when the tab becomes visible. There is
 * no polling.
 */

const STALE_MS = 30_000;

let count: number | null = null;
let loadedAt = 0;
// Bumped by every write, so an older request cannot overwrite a newer count.
let version = 0;
const listeners = new Set<() => void>();

function notify() {
  for (const listener of listeners) {
    listener();
  }
}

export function subscribeUnreadCount(listener: () => void) {
  listeners.add(listener);

  return () => {
    listeners.delete(listener);
  };
}

export function unreadCountSnapshot() {
  return count;
}

/** The count the server just returned with a page of the inbox or after a read marker. */
export function setUnreadCount(value: number) {
  version++;
  count = Math.max(0, value);
  loadedAt = Date.now();
  notify();
}

/** Forget the count (signed out, or another user signed in). */
export function resetUnreadCount() {
  version++;
  count = null;
  loadedAt = 0;
  notify();
}

/** Reads the count unless it was read in the last 30 seconds (`force` reads it anyway). A failure keeps the old one. */
export async function refreshUnreadCount(force = false) {
  if (!force && Date.now() - loadedAt < STALE_MS) {
    return;
  }

  const ticket = ++version;
  loadedAt = Date.now();

  try {
    const value = await getUnreadNotificationCount();

    if (ticket === version) {
      count = value;
      notify();
    }
  } catch {
    if (ticket === version) {
      loadedAt = 0;
    }
  }
}

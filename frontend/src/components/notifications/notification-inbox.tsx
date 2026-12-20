"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { EmptyState, PageHeader } from "@/components/ui/ui";
import {
  getNotificationInbox,
  markAllNotificationsRead,
  markNotificationRead,
  type InboxNotification,
  type NotificationInbox as Inbox
} from "@/lib/notification-data";
import {
  notificationLink,
  notificationTypeLabel,
  pageRangeText,
  receivedAtText,
  receivedText,
  unreadSummary
} from "@/lib/notification-model";
import { setUnreadCount } from "@/lib/notification-unread";
import { classNames } from "@/lib/utils";

import "./notifications.css";

function errorMessage(caught: unknown, fallback: string) {
  return caught instanceof Error && caught.message ? caught.message : fallback;
}

/**
 * The signed-in user's notifications, newest first, 20 a page. Read markers are stored by the backend, so they and
 * the unread count are the same after a reload; the header badge follows every change made here.
 */
export function NotificationInbox() {
  const [page, setPage] = useState(0);
  const [reloadToken, setReloadToken] = useState(0);
  const [inbox, setInbox] = useState<Inbox | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [loadError, setLoadError] = useState<string | null>(null);
  const [actionError, setActionError] = useState<string | null>(null);
  const [busyId, setBusyId] = useState<string | null>(null);
  const [isMarkingAll, setIsMarkingAll] = useState(false);
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    const controller = new AbortController();

    void Promise.resolve()
      .then(() => {
        setIsLoading(true);
        setLoadError(null);
        return getNotificationInbox(page, controller.signal);
      })
      .then((loaded) => {
        if (controller.signal.aborted) {
          return;
        }

        // The page went past the end (notifications of the last page were removed): show the last one.
        if (loaded.items.length === 0 && page > 0) {
          setPage(Math.max(0, loaded.page.totalPages - 1));
          return;
        }

        setInbox(loaded);
        setNow(Date.now());
        setUnreadCount(loaded.unreadCount);
        setIsLoading(false);
      })
      .catch((error_: unknown) => {
        if (!controller.signal.aborted) {
          setLoadError(errorMessage(error_, "Notifications could not be loaded."));
          setIsLoading(false);
        }
      });

    return () => {
      controller.abort();
    };
  }, [page, reloadToken]);

  async function markRead(notification: InboxNotification) {
    if (notification.readAt || busyId) {
      return;
    }

    setBusyId(notification.id);
    setActionError(null);

    try {
      const readAt = (await markNotificationRead(notification.id)) ?? new Date().toISOString();

      // One read at a time (busyId), so the count read here is current.
      const unreadCount = Math.max(0, (inbox?.unreadCount ?? 1) - 1);

      setInbox((current) => current && {
        ...current,
        items: current.items.map((item) => (item.id === notification.id ? { ...item, readAt } : item)),
        unreadCount
      });
      setUnreadCount(unreadCount);
    } catch (error_) {
      setActionError(errorMessage(error_, "The notification could not be marked read. Try again."));
    } finally {
      setBusyId(null);
    }
  }

  async function markAllRead() {
    setIsMarkingAll(true);
    setActionError(null);

    try {
      await markAllNotificationsRead();
      setUnreadCount(0);
      setReloadToken((value) => value + 1);
    } catch (error_) {
      setActionError(errorMessage(error_, "The notifications could not be marked read. Try again."));
    } finally {
      setIsMarkingAll(false);
    }
  }

  const unreadCount = inbox?.unreadCount ?? 0;

  return (
    <div className="ui-page notif-page">
      <PageHeader
        actions={
          <button
            className="ui-button"
            disabled={!inbox || unreadCount === 0 || isMarkingAll}
            onClick={() => void markAllRead()}
            type="button"
          >
            {isMarkingAll ? "Marking…" : "Mark all read"}
          </button>
        }
        subtitle={inbox ? unreadSummary(unreadCount) : "Your team applications, decisions and scheduled matches."}
        title="Notifications"
      />

      {actionError ? (
        <p className="ui-alert ui-alert-error" role="alert">
          {actionError}
        </p>
      ) : null}

      {loadError ? (
        <div className="ui-alert ui-alert-error notif-error" role="alert">
          <span>{loadError}</span>
          <button className="ui-button" onClick={() => setReloadToken((value) => value + 1)} type="button">
            Try again
          </button>
        </div>
      ) : null}

      {!inbox && isLoading ? <InboxSkeleton /> : null}

      {inbox?.items.length === 0 && !loadError ? (
        <EmptyState
          detail="Notifications about your team applications and scheduled matches will appear here."
          title="No notifications yet"
        />
      ) : null}

      {inbox && inbox.items.length > 0 ? (
        <section aria-busy={isLoading} aria-label="Notifications" className={classNames("ui-card ui-card-flush", isLoading && "notif-loading")}>
          <ul className="ui-list notif-list">
            {inbox.items.map((notification) => (
              <NotificationRow
                busy={busyId === notification.id}
                key={notification.id}
                notification={notification}
                now={now}
                onRead={() => void markRead(notification)}
              />
            ))}
          </ul>
        </section>
      ) : null}

      {inbox && (inbox.page.hasNext || inbox.page.hasPrevious) ? (
        <nav aria-label="Notification pages" className="notif-pager">
          <button
            className="ui-button"
            disabled={!inbox.page.hasPrevious || isLoading}
            onClick={() => setPage((value) => Math.max(0, value - 1))}
            type="button"
          >
            Previous
          </button>
          <span className="ui-muted">{pageRangeText(inbox.page, inbox.items.length)}</span>
          <button
            className="ui-button"
            disabled={!inbox.page.hasNext || isLoading}
            onClick={() => setPage((value) => value + 1)}
            type="button"
          >
            Next
          </button>
        </nav>
      ) : null}
    </div>
  );
}

function NotificationRow({
  busy,
  notification,
  now,
  onRead
}: Readonly<{ busy: boolean; notification: InboxNotification; now: number; onRead: () => void }>) {
  const link = notificationLink(notification);
  const unread = !notification.readAt;

  return (
    <li {...rowNavigation} className={classNames("notif-item", unread && "is-unread")} data-notification-id={notification.id}>
      <span aria-hidden="true" className="notif-dot" />
      <div className="notif-body">
        <div className="notif-meta">
          <span className="ui-pill">{notificationTypeLabel(notification.type)}</span>
          <time dateTime={notification.createdAt} title={receivedAtText(notification.createdAt)}>
            {receivedText(notification.createdAt, now)}
          </time>
          {unread ? <span className="notif-unread-label">Unread</span> : null}
        </div>
        <strong className="notif-title">{notification.title}</strong>
        {notification.message ? <p className="notif-message">{notification.message}</p> : null}
        {link ? (
          <Link className="ui-link notif-link" data-row-link href={link.href} onClick={unread ? onRead : undefined}>
            {link.label}
          </Link>
        ) : null}
      </div>
      {unread ? (
        <button className="ui-button ui-button-quiet notif-read" disabled={busy} onClick={onRead} type="button">
          {busy ? "Marking…" : "Mark read"}
        </button>
      ) : null}
    </li>
  );
}

function InboxSkeleton() {
  return (
    <section aria-label="Loading notifications" className="ui-card ui-card-flush">
      <output className="ui-sr-only">Loading notifications</output>
      <ul className="ui-list notif-list">
        {[0, 1, 2].map((index) => (
          <li className="notif-item" key={index}>
            <span aria-hidden="true" className="notif-dot" />
            <div className="notif-body">
              <span className="ui-bone notif-bone-meta" />
              <span className="ui-bone notif-bone-title" />
              <span className="ui-bone notif-bone-text" />
            </div>
          </li>
        ))}
      </ul>
      <span className="notif-sr">Loading notifications…</span>
    </section>
  );
}

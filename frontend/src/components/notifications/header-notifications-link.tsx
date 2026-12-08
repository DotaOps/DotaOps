"use client";

import { Bell } from "lucide-react";
import Link from "next/link";
import { usePathname } from "next/navigation";
import { useEffect, useSyncExternalStore } from "react";

import { INBOX_HREF, notificationsLinkLabel, unreadBadgeText } from "@/lib/notification-model";
import {
  refreshUnreadCount,
  resetUnreadCount,
  subscribeUnreadCount,
  unreadCountSnapshot
} from "@/lib/notification-unread";
import { classNames } from "@/lib/utils";

import "./notifications.css";

const serverSnapshot = () => null;

/** The bell beside the profile: the unread count of the signed-in user, linking to the inbox. */
export function HeaderNotificationsLink({ profileId }: Readonly<{ profileId: string | null }>) {
  const pathname = usePathname();
  const count = useSyncExternalStore(subscribeUnreadCount, unreadCountSnapshot, serverSnapshot);
  const badge = unreadBadgeText(count);
  const isActive = pathname === INBOX_HREF;

  // A new user: forget the last one's count and read this one's.
  useEffect(() => {
    resetUnreadCount();
    void refreshUnreadCount(true);

    return () => {
      resetUnreadCount();
    };
  }, [profileId]);

  useEffect(() => {
    void refreshUnreadCount();
  }, [pathname]);

  useEffect(() => {
    function onVisible() {
      if (document.visibilityState === "visible") {
        void refreshUnreadCount();
      }
    }

    document.addEventListener("visibilitychange", onVisible);

    return () => {
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, []);

  return (
    <Link
      aria-current={isActive ? "page" : undefined}
      aria-label={notificationsLinkLabel(count)}
      className={classNames("app-notifications-link", isActive && "is-active")}
      data-unread={count ?? undefined}
      href={INBOX_HREF}
      title="Notifications"
    >
      <Bell aria-hidden="true" size={18} />
      {badge ? (
        <span aria-hidden="true" className="app-notifications-badge">
          {badge}
        </span>
      ) : null}
    </Link>
  );
}

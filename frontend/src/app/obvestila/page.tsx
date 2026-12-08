import type { Metadata } from "next";

import { NotificationInbox } from "@/components/notifications/notification-inbox";

export const metadata: Metadata = {
  title: "Notifications · DotaOps"
};

export default function NotificationsPage() {
  return <NotificationInbox />;
}

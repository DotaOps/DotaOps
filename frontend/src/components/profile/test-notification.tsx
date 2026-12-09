"use client";

import { useState } from "react";

import { sendTestNotification } from "@/lib/notification-data";
import { testNotificationSummary } from "@/lib/notification-model";

/**
 * Admin only (docs/reference/notifications.md): queues a test notification for the signed-in admin on every channel that
 * reaches them, to check email and Discord delivery after the settings change. The backend refuses anyone else.
 */
export function TestNotification({
  onError,
  onNotice
}: Readonly<{
  onError: (message: string | null) => void;
  onNotice: (message: string | null) => void;
}>) {
  const [busy, setBusy] = useState(false);

  async function send() {
    onError(null);
    onNotice(null);
    setBusy(true);

    try {
      onNotice(testNotificationSummary(await sendTestNotification()));
    } catch (error_) {
      onError(error_ instanceof Error ? error_.message : "The test notification could not be queued.");
    } finally {
      setBusy(false);
    }
  }

  return (
    <li>
      <div className="profile-connection">
        <strong>Test notification</strong>
        <span className="ui-muted">
          Sends you a test notification in the app, and by email and Discord where those reach you.
        </span>
      </div>
      <div className="ui-row">
        <button className="ui-button ui-button-ghost ui-button-sm" disabled={busy} onClick={send} type="button">
          {busy ? "Sending…" : "Send test"}
        </button>
      </div>
    </li>
  );
}

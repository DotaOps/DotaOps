"use client";

import { useEffect, useState, type ReactNode } from "react";

import { discordLinkPill, discordLinkSummary, type DiscordLink } from "@/lib/discord-link";
import { getDiscordLink, startDiscordLink, unlinkDiscord } from "@/lib/discord-link-data";

/**
 * The Discord row of the profile's connections (docs/reference/notifications.md): link the account the DotaOps bot sends this
 * user's notifications to, or remove the link. Linking leaves the site for Discord's consent page and comes back
 * through /auth/discord/callback.
 */
export function DiscordConnection({
  onError,
  onNotice
}: Readonly<{
  onError: (message: string | null) => void;
  onNotice: (message: string | null) => void;
}>) {
  const [link, setLink] = useState<DiscordLink | null>(null);
  const [loadFailed, setLoadFailed] = useState(false);
  const [busy, setBusy] = useState<"connect" | "disconnect" | null>(null);

  useEffect(() => {
    const controller = new AbortController();

    getDiscordLink(controller.signal)
      .then((loaded) => {
        setLink(loaded);
        if (loaded.linked && new URLSearchParams(window.location.search).get("discord") === "connected") {
          onNotice("Discord account connected.");
        }
      })
      .catch(() => {
        if (!controller.signal.aborted) {
          setLoadFailed(true);
        }
      });

    return () => controller.abort();
  }, [onNotice]);

  async function connect() {
    onError(null);
    onNotice(null);
    setBusy("connect");

    try {
      window.location.assign(await startDiscordLink());
    } catch (error_) {
      onError(error_ instanceof Error ? error_.message : "Discord connection could not be started.");
      setBusy(null);
    }
  }

  async function disconnect() {
    onError(null);
    onNotice(null);
    setBusy("disconnect");

    try {
      setLink(await unlinkDiscord());
      onNotice("Discord account disconnected.");
    } catch (error_) {
      onError(error_ instanceof Error ? error_.message : "Discord account could not be disconnected.");
    } finally {
      setBusy(null);
    }
  }

  const pill = loadFailed ? { label: "Unknown", ok: false } : discordLinkPill(link);

  // Disconnect for a linked account, Connect where the backend can link one, and nothing otherwise.
  let action: ReactNode = null;
  if (link?.linked) {
    action = (
      <button
        className="ui-button ui-button-ghost ui-button-sm"
        disabled={busy !== null}
        onClick={disconnect}
        type="button"
      >
        {busy === "disconnect" ? "Disconnecting…" : "Disconnect"}
      </button>
    );
  } else if (link?.available) {
    action = (
      <button
        className="ui-button ui-button-primary ui-button-sm"
        disabled={busy !== null}
        onClick={connect}
        type="button"
      >
        {busy === "connect" ? "Redirecting…" : "Connect Discord"}
      </button>
    );
  }

  return (
    <li>
      <div className="profile-connection">
        <strong>Discord</strong>
        <span className="ui-muted">
          {loadFailed ? "Your Discord link could not be loaded. Reload the page to try again." : discordLinkSummary(link)}
        </span>
      </div>
      <div className="ui-row">
        <span className={pill.ok ? "ui-pill ui-pill-ok" : "ui-pill"}>{pill.label}</span>
        {action}
      </div>
    </li>
  );
}

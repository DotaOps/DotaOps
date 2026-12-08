"use client";

import { useEffect, useState } from "react";

import { discordLinkPill, discordLinkSummary, type DiscordLink } from "@/lib/discord-link";
import { getDiscordLink, startDiscordLink, unlinkDiscord } from "@/lib/discord-link-data";

/**
 * The Discord row of the profile's connections (docs/notifications.md): link the account the DotaOps bot sends this
 * user's notifications to, or remove the link. Linking leaves the site for Discord's consent page and comes back
 * through /auth/discord/callback.
 */
export function DiscordConnection({
  onError,
  onNotice
}: {
  onError: (message: string | null) => void;
  onNotice: (message: string | null) => void;
}) {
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
    } catch (caught) {
      onError(caught instanceof Error ? caught.message : "Discord connection could not be started.");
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
    } catch (caught) {
      onError(caught instanceof Error ? caught.message : "Discord account could not be disconnected.");
    } finally {
      setBusy(null);
    }
  }

  const pill = loadFailed ? { label: "Unknown", ok: false } : discordLinkPill(link);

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
        {link?.linked ? (
          <button
            className="ui-button ui-button-ghost ui-button-sm"
            disabled={busy !== null}
            onClick={disconnect}
            type="button"
          >
            {busy === "disconnect" ? "Disconnecting…" : "Disconnect"}
          </button>
        ) : link?.available ? (
          <button
            className="ui-button ui-button-primary ui-button-sm"
            disabled={busy !== null}
            onClick={connect}
            type="button"
          >
            {busy === "connect" ? "Redirecting…" : "Connect Discord"}
          </button>
        ) : null}
      </div>
    </li>
  );
}

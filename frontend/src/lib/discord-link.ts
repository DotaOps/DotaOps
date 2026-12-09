import { parseIsRecord as isRecord, parseText as text } from "./public-game-parse.ts";

/**
 * The signed-in user's Discord link (37. Implementiraj email in Discord notification providerja,
 * docs/reference/notifications.md): the account the DotaOps bot sends that user's notifications to as direct messages.
 * This module has the parts with no network in them, so they are tested on their own.
 */

export interface DiscordLink {
  /** False when the backend has no Discord bot set up; nothing can be linked then. */
  available: boolean;
  /** The linked account's name on Discord, or `null`. */
  displayName: string | null;
  linked: boolean;
  linkedAt: string | null;
}

export const DISCORD_LINK_PATH = "/me/discord";
export const DISCORD_CALLBACK_PATH = "/auth/discord/callback";
/** Where the callback page sends the browser once the account is linked. */
export const DISCORD_CONNECTED_HREF = "/profile?discord=connected";

const NOT_LINKED: DiscordLink = { available: false, displayName: null, linked: false, linkedAt: null };

export function mapDiscordLink(value: unknown): DiscordLink {
  if (!isRecord(value)) {
    return NOT_LINKED;
  }

  const linked = value.linked === true;

  return {
    available: value.available === true,
    displayName: linked ? text(value.displayName) : null,
    linked,
    linkedAt: linked ? text(value.linkedAt) : null
  };
}

/**
 * Discord's consent page from the backend's answer, or `null`. The browser is sent there, so only an https address
 * is accepted: an answer that is anything else (a script URL, a relative path) is treated as no answer.
 */
export function mapAuthorizationUrl(value: unknown): string | null {
  const url = isRecord(value) ? text(value.authorizationUrl) : null;
  if (!url) {
    return null;
  }

  try {
    return new URL(url).protocol === "https:" ? url : null;
  } catch {
    return null;
  }
}

export type DiscordCallback =
  | { code: string; kind: "code"; state: string }
  /** The user pressed Cancel on Discord's consent page. */
  | { kind: "cancelled" }
  /** The page was opened without what Discord returns: by hand, or from an old or cut link. */
  | { kind: "invalid" };

/** What Discord returned to the callback page, read from its query string. */
export function readDiscordCallback(search: string): DiscordCallback {
  const params = new URLSearchParams(search);
  if (params.get("error")) {
    return params.get("error") === "access_denied" ? { kind: "cancelled" } : { kind: "invalid" };
  }

  const code = params.get("code")?.trim();
  const state = params.get("state")?.trim();

  return code && state && code.length <= 512 && state.length <= 512
    ? { code, kind: "code", state }
    : { kind: "invalid" };
}

/** The line under "Discord" on the profile page. */
export function discordLinkSummary(link: DiscordLink | null): string {
  if (!link) {
    return "Checking your Discord link…";
  }
  if (link.linked) {
    return link.displayName
      ? `Notifications go to ${link.displayName} as direct messages.`
      : "Notifications go to your Discord account as direct messages.";
  }

  return link.available
    ? "Get notifications as direct messages from the DotaOps bot. Connecting adds you to the DotaOps Discord server."
    : "Discord notifications are not set up on this server.";
}

export function discordLinkPill(link: DiscordLink | null): { label: string; ok: boolean } {
  if (!link) {
    return { label: "Checking", ok: false };
  }
  if (link.linked) {
    return { label: "Connected", ok: true };
  }

  return { label: link.available ? "Not connected" : "Unavailable", ok: false };
}

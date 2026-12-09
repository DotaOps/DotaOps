import { deleteApiAuthenticated, getApiAuthenticated, postApiAuthenticated } from "@/lib/api";
import { DISCORD_LINK_PATH, mapAuthorizationUrl, mapDiscordLink, type DiscordLink } from "@/lib/discord-link";

/**
 * Calls for the signed-in user's Discord link (docs/reference/notifications.md). The backend acts on the caller's own profile
 * only, and never returns Discord's id of the account or any token.
 */

export async function getDiscordLink(signal?: AbortSignal): Promise<DiscordLink> {
  return mapDiscordLink(await getApiAuthenticated<unknown>(DISCORD_LINK_PATH, undefined, { signal }));
}

/** Starts a link and returns Discord's consent page, where the browser goes next. */
export async function startDiscordLink(): Promise<string> {
  const url = mapAuthorizationUrl(await postApiAuthenticated<unknown>(`${DISCORD_LINK_PATH}/link`, {}));
  if (!url) {
    throw new Error("Discord connection could not be started.");
  }

  return url;
}

/** Finishes the link this user started, with the code and state Discord returned to the callback page. */
export async function completeDiscordLink(code: string, state: string): Promise<DiscordLink> {
  return mapDiscordLink(await postApiAuthenticated<unknown>(`${DISCORD_LINK_PATH}/link/complete`, { code, state }));
}

export async function unlinkDiscord(): Promise<DiscordLink> {
  return mapDiscordLink(await deleteApiAuthenticated<unknown>(DISCORD_LINK_PATH));
}

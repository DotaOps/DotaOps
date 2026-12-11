import { getApiAuthenticated } from "@/lib/api";
import type { PublicGame } from "@/lib/public-game-data";
import { mapPublicGame } from "@/lib/public-game-parse";

/**
 * The signed-in player's own game page (`GET /api/me/analytics/games/{dotaMatchId}`, docs/reference/own-game-api.md):
 * any game the player played in, their imports outside a tournament included, in the shape of the public game page.
 * Only the player's own row names a player. `tournament` and `series` are set only when the game is also public, and
 * then the public page at /stats/matches/[dotaMatchId] is the one to show.
 */

/** The endpoint path of an own game (relative to the API base URL). */
export function ownGameApiPath(dotaMatchId: string) {
  return `/me/analytics/games/${encodeURIComponent(dotaMatchId)}`;
}

/** The page of an own game, `/analitika/igre/[dotaMatchId]`. */
export function ownGamePath(dotaMatchId: string) {
  return `/analitika/igre/${encodeURIComponent(dotaMatchId)}`;
}

/** True when the game also has a public page; the own game page then sends the player there. */
export function hasPublicPage(game: Pick<PublicGame, "tournament">) {
  return game.tournament !== null;
}

/**
 * One game of the signed-in player. A game they did not play in, or one that does not exist, rejects with an
 * `ApiRequestError` of status 404; a visitor gets 401 and another role 403.
 */
export async function getOwnGame(dotaMatchId: string, signal?: AbortSignal): Promise<PublicGame> {
  return mapPublicGame(await getApiAuthenticated<unknown>(ownGameApiPath(dotaMatchId), undefined, { signal }));
}

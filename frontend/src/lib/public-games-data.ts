import { getPagedApi } from "@/lib/api";
import { mapPublicGamesPage, type PublicGameListItem, type PublicGamesPage } from "@/lib/public-games-model";
import { MAX_STATS_PAGE_SIZE } from "@/lib/public-stats-url-state";

/** Requests of the public games list (`GET /api/public/games`, docs/public-analytics-api.md §11). */

/** One page of games; `path` is the endpoint with its query, relative to the API base URL. */
export async function getPublicGamesPage(path: string, size: number, signal?: AbortSignal): Promise<PublicGamesPage> {
  return mapPublicGamesPage(await getPagedApi<unknown>(path, { signal }), size);
}

/** A guard against a backend that never stops paging: 20 pages of 200 is far more than any tournament plays. */
const MAX_TOURNAMENT_GAME_PAGES = 20;

/** Every public game of a tournament, 200 a page (the API's maximum), for the game links of its series. */
export async function getPublicTournamentGames(tournamentId: string, signal?: AbortSignal): Promise<PublicGameListItem[]> {
  const items: PublicGameListItem[] = [];

  for (let page = 0; page < MAX_TOURNAMENT_GAME_PAGES; page += 1) {
    const params = new URLSearchParams({ tournamentId, size: String(MAX_STATS_PAGE_SIZE), page: String(page) });
    const result = await getPublicGamesPage(`/public/games?${params.toString()}`, MAX_STATS_PAGE_SIZE, signal);

    items.push(...result.items);

    if (!result.page.hasNext || result.items.length === 0) {
      break;
    }
  }

  return items;
}

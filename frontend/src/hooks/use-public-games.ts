"use client";

import { useEffect, useState } from "react";

import { getAllPublicGames } from "@/lib/public-games-data";
import type { PublicGameListItem } from "@/lib/public-games-model";

/**
 * Every public game that matches `query` (from `publicGamesQuery`), loaded in the browser after the page is on screen,
 * for links to game pages. The page never waits for them: the result is `null` until they arrive, while `query` is
 * `null`, and when the request fails (a failed refresh keeps the games already loaded). A new `refreshKey` loads them
 * again.
 */
export function usePublicGames(query: string | null, refreshKey = 0): readonly PublicGameListItem[] | null {
  const [loaded, setLoaded] = useState<{ items: PublicGameListItem[]; query: string } | null>(null);

  useEffect(() => {
    if (query === null) {
      return;
    }

    const controller = new AbortController();

    getAllPublicGames(query, controller.signal).then(
      (items) => {
        if (!controller.signal.aborted) {
          setLoaded({ items, query });
        }
      },
      () => undefined
    );

    return () => controller.abort();
  }, [query, refreshKey]);

  return loaded !== null && loaded.query === query ? loaded.items : null;
}

"use client";

import Link from "next/link";
import { useMemo } from "react";

import { usePublicGames } from "@/hooks/use-public-games";
import { groupPublicGamesBySeries, type SeriesGameLink } from "@/lib/public-games-model";
import { classNames } from "@/lib/utils";

import "./series-game-links.css";

/** The public games of each series, keyed by the series id (`matches.id`, lower case). */
export type SeriesGamesById = ReadonlyMap<string, readonly SeriesGameLink[]>;

/**
 * The public games that match `query` (from `publicGamesQuery`: a tournament, a team) grouped by series, for the
 * "G1 G2 G3" links of series rows. `null` until they arrive or when the request fails (see `usePublicGames`); a series
 * without public games has no entry, so its row gets no links.
 */
export function usePublicSeriesGames(query: string | null, refreshKey = 0): SeriesGamesById | null {
  const games = usePublicGames(query, refreshKey);
  return useMemo(() => (games ? groupPublicGamesBySeries(games) : null), [games]);
}

/** "G1 G2 G3": links to the game pages of a series, underlined in the color of the winning side. */
export function SeriesGameLinks({ games }: Readonly<{ games: readonly SeriesGameLink[] | undefined }>) {
  if (!games || games.length === 0) {
    return null;
  }

  return (
    <span aria-label="Games of this series" className="td-game-links" role="group">
      {games.map((game) => (
        <Link
          aria-label={game.title}
          className={classNames(
            "td-game-link",
            game.winnerSide === "RADIANT" && "is-radiant",
            game.winnerSide === "DIRE" && "is-dire"
          )}
          href={game.href}
          key={game.dotaMatchId}
          prefetch={false}
          title={game.title}
        >
          {game.label}
        </Link>
      ))}
    </span>
  );
}

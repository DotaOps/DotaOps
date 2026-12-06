"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

import { getPublicTournamentGames } from "@/lib/public-games-data";
import { groupPublicGamesBySeries, type SeriesGameLink } from "@/lib/public-games-model";
import { classNames } from "@/lib/utils";

import "./series-game-links.css";

/** The public games of each series of a tournament, keyed by the series id (`matches.id`, lower case). */
export type SeriesGamesById = ReadonlyMap<string, readonly SeriesGameLink[]>;

/**
 * Loads the public games of a tournament in the browser, after the page is on screen, for the "G1 G2 G3" links of its
 * series. The page never waits for them: until they arrive, or when the request fails, the series rows have no links
 * (a failed refresh keeps the links already shown). A new `refreshKey` loads them again.
 */
export function usePublicSeriesGames(tournamentId: string, refreshKey = 0): SeriesGamesById | null {
  const [loaded, setLoaded] = useState<{ games: SeriesGamesById; tournamentId: string } | null>(null);

  useEffect(() => {
    const controller = new AbortController();

    getPublicTournamentGames(tournamentId, controller.signal).then(
      (items) => {
        if (!controller.signal.aborted) {
          setLoaded({ games: groupPublicGamesBySeries(items), tournamentId });
        }
      },
      () => undefined
    );

    return () => controller.abort();
  }, [refreshKey, tournamentId]);

  return loaded?.tournamentId === tournamentId ? loaded.games : null;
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

import type { HeroStatsRow } from "@/lib/public-stats-data";

import { heroPagePath } from "./public-stats-paths.ts";
import { formatStatsValue } from "./public-stats-table.ts";

/**
 * The home page's hero portraits: the wall behind the headline and the moving mosaic of every hero. Pure, so it is
 * unit-tested directly; the page only lays the tiles out.
 */

export interface HomeHeroTile {
  /** "404 games", as /stats counts them; `null` when the row has no count. */
  games: string | null;
  /** The hero's page, or `null` when the row has no slug. */
  href: string | null;
  imageUrl: string;
  key: string;
  name: string;
}

function gamesLabel(games: number | null) {
  if (games === null) {
    return null;
  }

  return `${formatStatsValue(games, "count")} ${games === 1 ? "game" : "games"}`;
}

/** The heroes that have a picture, in the order given (the stats order: most played first). */
export function heroTiles(heroes: readonly HeroStatsRow[]): HomeHeroTile[] {
  const tiles: HomeHeroTile[] = [];

  for (const hero of heroes) {
    // The 16:9 portrait, as on the hero page; the small icon only when there is no portrait.
    const imageUrl = hero.imageUrl ?? hero.iconUrl;

    if (imageUrl) {
      tiles.push({
        games: gamesLabel(hero.games),
        href: hero.slug ? heroPagePath(hero.slug) : null,
        imageUrl,
        key: hero.heroId ?? hero.slug ?? imageUrl,
        name: hero.name ?? "Unknown hero"
      });
    }
  }

  return tiles;
}

/**
 * The mosaic: the tiles dealt into rows like cards, so every row starts with some of the most played heroes. It takes
 * as many rows as `maxRows` allows while each keeps `minPerRow` tiles, because a row has to be wider than the page to
 * slide in a loop. The rows are equally long, so up to `rows - 1` tiles at the end of the list are left out. With
 * fewer tiles than one such row, the single short row is kept; the page shows it standing still.
 */
export function dealRows<T>(tiles: readonly T[], maxRows: number, minPerRow: number): T[][] {
  if (tiles.length === 0 || maxRows < 1 || minPerRow < 1) {
    return [];
  }

  const rowCount = Math.min(maxRows, Math.floor(tiles.length / minPerRow));

  if (rowCount === 0) {
    return [[...tiles]];
  }

  const perRow = Math.floor(tiles.length / rowCount);

  return Array.from({ length: rowCount }, (_, row) =>
    Array.from({ length: perRow }, (_, column) => tiles[column * rowCount + row])
  );
}

/**
 * The wall: `rows` rows of `perRow` tiles. Each row starts `step` tiles after the one above and wraps around the list,
 * so neighbouring rows differ and a list shorter than the wall still fills it. Empty when there are fewer tiles than
 * one row holds, because a row would then repeat a picture.
 */
export function wallRows<T>(tiles: readonly T[], rows: number, perRow: number, step: number): T[][] {
  if (perRow < 1 || rows < 1 || tiles.length < perRow) {
    return [];
  }

  return Array.from({ length: rows }, (_, row) =>
    Array.from({ length: perRow }, (_, column) => tiles[(row * step + column) % tiles.length])
  );
}

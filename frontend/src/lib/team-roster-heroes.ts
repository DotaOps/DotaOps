/** One hero in a roster member's "Most played" list. */
export interface RosterHeroMetrics {
  dotaHeroId: number | null;
  gamesPlayed: number;
  iconUrl: string | null;
  /** Stable key: the Dota hero id, else the backend's hero id, else the name. */
  key: string;
  name: string | null;
  /** Percent, 0-100. */
  winRate: number;
  wins: number;
}

/** A hero row as the roster profile endpoint sends it (the backend's `HeroMetricsResponse`, maybe one per tournament). */
export interface BackendRosterHeroMetricsResponse {
  dotaHeroId?: number | null;
  gamesPlayed?: number | null;
  heroId?: string | number | null;
  iconUrl?: string | null;
  localizedName?: string | null;
  name?: string | null;
  winRate?: number | null;
  wins?: number | null;
}

function count(value: number | null | undefined) {
  return typeof value === "number" && Number.isFinite(value) && value > 0 ? Math.round(value) : 0;
}

function text(value: string | null | undefined) {
  const trimmed = typeof value === "string" ? value.trim() : "";
  return trimmed ? trimmed : null;
}

function heroKey(row: BackendRosterHeroMetricsResponse, name: string | null) {
  if (typeof row.dotaHeroId === "number" && Number.isInteger(row.dotaHeroId)) {
    return `dota:${row.dotaHeroId}`;
  }

  if (row.heroId !== null && row.heroId !== undefined && String(row.heroId).trim()) {
    return `id:${String(row.heroId).trim()}`;
  }

  return name ? `name:${name.toLowerCase()}` : null;
}

/**
 * The roster profile's hero rows as one row per hero: rows for the same hero (one per tournament) are summed and the
 * win rate recomputed, then sorted by games, most first.
 */
export function mergeRosterHeroes(rows: readonly BackendRosterHeroMetricsResponse[] | null | undefined): RosterHeroMetrics[] {
  const byHero = new Map<string, RosterHeroMetrics>();

  for (const row of rows ?? []) {
    const name = text(row.localizedName) ?? text(row.name);
    const key = heroKey(row, name);
    const games = count(row.gamesPlayed);

    if (!key || games === 0) {
      continue;
    }

    const wins =
      typeof row.wins === "number" && Number.isFinite(row.wins)
        ? Math.min(count(row.wins), games)
        : Math.min(Math.round((count(row.winRate) * games) / 100), games);
    const existing = byHero.get(key);

    if (existing) {
      existing.gamesPlayed += games;
      existing.wins += wins;
      existing.name ??= name;
      existing.iconUrl ??= text(row.iconUrl);
      existing.dotaHeroId ??= typeof row.dotaHeroId === "number" ? row.dotaHeroId : null;
    } else {
      byHero.set(key, {
        dotaHeroId: typeof row.dotaHeroId === "number" ? row.dotaHeroId : null,
        gamesPlayed: games,
        iconUrl: text(row.iconUrl),
        key,
        name,
        winRate: 0,
        wins
      });
    }
  }

  return [...byHero.values()]
    .map((hero) => ({ ...hero, winRate: (hero.wins * 100) / hero.gamesPlayed }))
    .sort(
      (left, right) =>
        right.gamesPlayed - left.gamesPlayed ||
        right.wins - left.wins ||
        (left.name ?? "").localeCompare(right.name ?? "")
    );
}

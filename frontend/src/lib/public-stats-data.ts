import { getPagedApi } from "@/lib/api";
import { getPublicGamesPage } from "@/lib/public-games-data";
import type { PublicGamesPage } from "@/lib/public-games-model";
import {
  DEFAULT_STATS_PAGE_SIZE,
  isStatsTableTab,
  statsApiPath,
  type StatsSortDirection,
  type StatsTableTab,
  type StatsUrlState
} from "@/lib/public-stats-url-state";

/**
 * The login-free stats tables (`/api/public/stats/*`, docs/reference/public-analytics-api.md) and, on the Matches tab, the games
 * list (`/api/public/games`, public-games-model.ts). Every number the API sends may be `null` (missing is never zero),
 * so the rows keep `null` and the page shows a dash.
 */

export interface HeroStatsRow {
  avgAssists: number | null;
  avgDeaths: number | null;
  avgDenies: number | null;
  avgGpm: number | null;
  avgHealing: number | null;
  avgHeroDamage: number | null;
  avgKills: number | null;
  avgLastHits: number | null;
  avgLevel: number | null;
  avgNetWorth: number | null;
  avgTowerDamage: number | null;
  avgXpm: number | null;
  banRate: number | null;
  bans: number | null;
  contestRate: number | null;
  direGames: number | null;
  direWinRate: number | null;
  dotaHeroId: number | null;
  games: number | null;
  heroId: string | null;
  iconUrl: string | null;
  imageUrl: string | null;
  kda: number | null;
  losses: number | null;
  name: string | null;
  pickRate: number | null;
  radiantGames: number | null;
  radiantWinRate: number | null;
  slug: string | null;
  winRate: number | null;
  wins: number | null;
}

export interface PlayerStatsRow {
  avgAssists: number | null;
  avgDeaths: number | null;
  avgDenies: number | null;
  avgGpm: number | null;
  avgHealing: number | null;
  avgHeroDamage: number | null;
  avgKills: number | null;
  avgLastHits: number | null;
  avgLevel: number | null;
  avgNetWorth: number | null;
  avgTowerDamage: number | null;
  avgXpm: number | null;
  games: number | null;
  kda: number | null;
  losses: number | null;
  mostPlayedPosition: number | null;
  name: string | null;
  profileId: string | null;
  teamId: string | null;
  teamLogoUrl: string | null;
  teamName: string | null;
  /** The slug of `teamId`, the address of its team page; `null` without a team or from an older backend. */
  teamSlug: string | null;
  winRate: number | null;
  wins: number | null;
}

export interface TeamStatsRow {
  avgAssists: number | null;
  avgDeaths: number | null;
  avgDenies: number | null;
  avgDurationLossesSeconds: number | null;
  avgDurationSeconds: number | null;
  avgDurationWinsSeconds: number | null;
  avgGpm: number | null;
  avgKills: number | null;
  avgLastHits: number | null;
  avgXpm: number | null;
  games: number | null;
  logoUrl: string | null;
  losses: number | null;
  name: string | null;
  series: number | null;
  seriesLosses: number | null;
  seriesWins: number | null;
  /** The address of the team page; `null` from an older backend. */
  slug: string | null;
  tag: string | null;
  teamId: string | null;
  winRate: number | null;
  wins: number | null;
}

export interface StatsPageInfo {
  hasNext: boolean;
  hasPrevious: boolean;
  page: number;
  size: number;
  totalElements: number;
  totalPages: number;
}

export interface StatsScope {
  /** Games in scope after the tournament, time, patch and team filters. */
  games: number | null;
  /** Those with draft rows: the denominator of ban and contest rates. */
  gamesWithDraft: number | null;
}

interface StatsTableMeta {
  direction: StatsSortDirection;
  page: StatsPageInfo;
  scope: StatsScope;
  sort: string;
}

export type StatsTableResult =
  | (StatsTableMeta & { items: HeroStatsRow[]; tab: "heroes" })
  | (StatsTableMeta & { items: PlayerStatsRow[]; tab: "players" })
  | (StatsTableMeta & { items: TeamStatsRow[]; tab: "teams" });

/** A page of games: the Matches tab. Its order is fixed and it has no scope. */
export type StatsGamesResult = PublicGamesPage & { tab: "matches" };

/** What the active tab of /stats shows. */
export type StatsTabResult = StatsTableResult | StatsGamesResult;

export interface StatsTournamentOption {
  id: string;
  slug: string | null;
  startsAt: string | null;
  status: string | null;
  title: string;
}

export interface StatsPatchOption {
  id: number;
  name: string | null;
}

export interface StatsTeamOption {
  id: string;
  logoUrl: string | null;
  name: string;
  slug: string | null;
  tag: string | null;
}

export interface StatsHeroOption {
  dotaHeroId: number | null;
  iconUrl: string | null;
  id: string;
  name: string;
  slug: string | null;
}

export interface StatsFilterOptions {
  /** Heroes with at least one counted row, by name: the hero filter of the Matches tab. */
  heroes: StatsHeroOption[];
  patches: StatsPatchOption[];
  teams: StatsTeamOption[];
  tournaments: StatsTournamentOption[];
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function num(value: unknown) {
  if (typeof value === "number") {
    return Number.isFinite(value) ? value : null;
  }

  if (typeof value === "string" && value.trim() !== "") {
    const parsed = Number(value);
    return Number.isFinite(parsed) ? parsed : null;
  }

  return null;
}

function text(value: unknown) {
  return typeof value === "string" && value.trim() !== "" ? value : null;
}

function records(value: unknown) {
  return Array.isArray(value) ? value.filter(isRecord) : [];
}

function invalidResponse(): never {
  throw new Error("The stats response was not in the expected format.");
}

function mapHeroRow(item: Record<string, unknown>): HeroStatsRow {
  return {
    avgAssists: num(item.avgAssists),
    avgDeaths: num(item.avgDeaths),
    avgDenies: num(item.avgDenies),
    avgGpm: num(item.avgGpm),
    avgHealing: num(item.avgHealing),
    avgHeroDamage: num(item.avgHeroDamage),
    avgKills: num(item.avgKills),
    avgLastHits: num(item.avgLastHits),
    avgLevel: num(item.avgLevel),
    avgNetWorth: num(item.avgNetWorth),
    avgTowerDamage: num(item.avgTowerDamage),
    avgXpm: num(item.avgXpm),
    banRate: num(item.banRate),
    bans: num(item.bans),
    contestRate: num(item.contestRate),
    direGames: num(item.direGames),
    direWinRate: num(item.direWinRate),
    dotaHeroId: num(item.dotaHeroId),
    games: num(item.games),
    heroId: text(item.heroId),
    iconUrl: text(item.iconUrl),
    imageUrl: text(item.imageUrl),
    kda: num(item.kda),
    losses: num(item.losses),
    name: text(item.name),
    pickRate: num(item.pickRate),
    radiantGames: num(item.radiantGames),
    radiantWinRate: num(item.radiantWinRate),
    slug: text(item.slug),
    winRate: num(item.winRate),
    wins: num(item.wins)
  };
}

function mapPlayerRow(item: Record<string, unknown>): PlayerStatsRow {
  return {
    avgAssists: num(item.avgAssists),
    avgDeaths: num(item.avgDeaths),
    avgDenies: num(item.avgDenies),
    avgGpm: num(item.avgGpm),
    avgHealing: num(item.avgHealing),
    avgHeroDamage: num(item.avgHeroDamage),
    avgKills: num(item.avgKills),
    avgLastHits: num(item.avgLastHits),
    avgLevel: num(item.avgLevel),
    avgNetWorth: num(item.avgNetWorth),
    avgTowerDamage: num(item.avgTowerDamage),
    avgXpm: num(item.avgXpm),
    games: num(item.games),
    kda: num(item.kda),
    losses: num(item.losses),
    mostPlayedPosition: num(item.mostPlayedPosition),
    name: text(item.name),
    profileId: text(item.profileId),
    teamId: text(item.teamId),
    teamLogoUrl: text(item.teamLogoUrl),
    teamName: text(item.teamName),
    teamSlug: text(item.teamSlug),
    winRate: num(item.winRate),
    wins: num(item.wins)
  };
}

function mapTeamRow(item: Record<string, unknown>): TeamStatsRow {
  return {
    avgAssists: num(item.avgAssists),
    avgDeaths: num(item.avgDeaths),
    avgDenies: num(item.avgDenies),
    avgDurationLossesSeconds: num(item.avgDurationLossesSeconds),
    avgDurationSeconds: num(item.avgDurationSeconds),
    avgDurationWinsSeconds: num(item.avgDurationWinsSeconds),
    avgGpm: num(item.avgGpm),
    avgKills: num(item.avgKills),
    avgLastHits: num(item.avgLastHits),
    avgXpm: num(item.avgXpm),
    games: num(item.games),
    logoUrl: text(item.logoUrl),
    losses: num(item.losses),
    name: text(item.name),
    series: num(item.series),
    seriesLosses: num(item.seriesLosses),
    seriesWins: num(item.seriesWins),
    slug: text(item.slug),
    tag: text(item.tag),
    teamId: text(item.teamId),
    winRate: num(item.winRate),
    wins: num(item.wins)
  };
}

function mapPageInfo(value: unknown, itemCount: number): StatsPageInfo {
  const page = isRecord(value) ? value : {};
  const pageNumber = num(page.page) ?? 0;
  const totalPages = num(page.totalPages) ?? (itemCount > 0 ? 1 : 0);

  return {
    hasNext: typeof page.hasNext === "boolean" ? page.hasNext : pageNumber + 1 < totalPages,
    hasPrevious: typeof page.hasPrevious === "boolean" ? page.hasPrevious : pageNumber > 0,
    page: pageNumber,
    size: num(page.size) ?? DEFAULT_STATS_PAGE_SIZE,
    totalElements: num(page.totalElements) ?? itemCount,
    totalPages
  };
}

function mapTable(tab: StatsTableTab, value: unknown, requested: StatsUrlState): StatsTableResult {
  if (!isRecord(value) || !Array.isArray(value.items)) {
    invalidResponse();
  }

  const items = records(value.items);
  const scope = isRecord(value.scope) ? value.scope : {};
  const meta: StatsTableMeta = {
    direction: value.direction === "asc" || value.direction === "desc" ? value.direction : requested.direction,
    page: mapPageInfo(value.page, items.length),
    scope: { games: num(scope.games), gamesWithDraft: num(scope.gamesWithDraft) },
    sort: text(value.sort) ?? requested.sort
  };

  switch (tab) {
    case "heroes":
      return { ...meta, items: items.map(mapHeroRow), tab };
    case "players":
      return { ...meta, items: items.map(mapPlayerRow), tab };
    case "teams":
      return { ...meta, items: items.map(mapTeamRow), tab };
  }
}

/**
 * One page of the state's tab with the state's filters and page: a stats table with its sort, or on the Matches tab a
 * page of games.
 */
export async function getPublicStatsTab(state: StatsUrlState, signal?: AbortSignal): Promise<StatsTabResult> {
  const tab = state.tab;

  if (!isStatsTableTab(tab)) {
    return { ...(await getPublicGamesPage(statsApiPath(state), state.size, signal)), tab };
  }

  return mapTable(tab, await getPagedApi<unknown>(statsApiPath(state), { signal }), state);
}

/** The tournaments, patches, teams and heroes the filters offer; each comes only from public tournament games. */
export async function getPublicStatsFilters(signal?: AbortSignal): Promise<StatsFilterOptions> {
  const value = await getPagedApi<unknown>("/public/stats/filters", { signal });

  if (!isRecord(value)) {
    invalidResponse();
  }

  return {
    // Older backends send no heroes; the hero filter then offers only "All heroes".
    heroes: records(value.heroes).flatMap((hero) => {
      const id = text(hero.id);
      const name = text(hero.name);
      return id && name
        ? [{ dotaHeroId: num(hero.dotaHeroId), iconUrl: text(hero.iconUrl), id: id.toLowerCase(), name, slug: text(hero.slug) }]
        : [];
    }),
    patches: records(value.patches).flatMap((patch) => {
      const id = num(patch.id);
      return id === null ? [] : [{ id, name: text(patch.name) }];
    }),
    teams: records(value.teams).flatMap((team) => {
      const id = text(team.id);
      const name = text(team.name);
      return id && name
        ? [{ id: id.toLowerCase(), logoUrl: text(team.logoUrl), name, slug: text(team.slug), tag: text(team.tag) }]
        : [];
    }),
    tournaments: records(value.tournaments).flatMap((tournament) => {
      const id = text(tournament.id);
      const title = text(tournament.title);
      return id && title
        ? [
            {
              id: id.toLowerCase(),
              slug: text(tournament.slug),
              startsAt: text(tournament.startsAt),
              status: text(tournament.status),
              title
            }
          ]
        : [];
    })
  };
}

import { getPagedApi } from "@/lib/api";
import { mapHeroDetail, mapPlayerDetail, mapTeamDetail } from "@/lib/public-detail-parse";
import {
  heroDetailApiPath,
  playerDetailApiPath,
  teamDetailApiPath,
  type DetailScope
} from "@/lib/public-detail-scope";

/**
 * The public hero, player and team pages (`GET /api/public/stats/heroes/{slug}`, `/players/{profileId}`,
 * `/teams/{slug}`, docs/reference/public-analytics-api.md §15–19). Every number may be `null`: missing is never zero, and the page
 * shows a dash. A key that is not public answers 404, as does an unknown one.
 */

export interface DetailHeroRef {
  dotaHeroId: number | null;
  iconUrl: string | null;
  /** The hero's uuid: the `heroId` of the games list. */
  id: string | null;
  imageUrl: string | null;
  /** The localized name. */
  name: string | null;
  slug: string | null;
}

export interface DetailPlayerRef {
  /** The trimmed display name, else the nickname. */
  name: string | null;
  profileId: string | null;
}

export interface DetailTeamRef {
  id: string | null;
  logoUrl: string | null;
  name: string | null;
  slug: string | null;
  tag: string | null;
}

/**
 * A public tournament the team has an approved registration in, or whose approved roster lists the player (38. Javne
 * strani), newest first. `seedNumber` is the team's seed; `team` and `role` are the player's team and roster role.
 */
export interface DetailTournamentEntry {
  id: string;
  role: string | null;
  seedNumber: number | null;
  slug: string | null;
  startsAt: string | null;
  status: string | null;
  team: DetailTeamRef | null;
  title: string;
}

export interface DetailScopeCounts {
  /** Games in scope: for heroes and players all games, for a team that team's games. */
  games: number | null;
  /** Those with draft rows: the denominator of ban and contest rates. */
  gamesWithDraft: number | null;
}

interface DetailAverages {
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
  kda: number | null;
}

/** A record over counted rows; `winRate` is 0–100. */
export interface DetailRecord {
  games: number | null;
  losses: number | null;
  winRate: number | null;
  wins: number | null;
}

/** The hero's row of the heroes table (§4) with the page's scope. */
export interface HeroDetailRow extends DetailAverages, DetailRecord {
  banRate: number | null;
  bans: number | null;
  contestRate: number | null;
  direGames: number | null;
  direWinRate: number | null;
  pickRate: number | null;
  radiantGames: number | null;
  radiantWinRate: number | null;
}

/** The player's row of the players table (§5). */
export interface PlayerDetailRow extends DetailAverages, DetailRecord {
  mostPlayedPosition: number | null;
  /** The team of most of the player's games in scope; `null` when no game has a team. */
  team: DetailTeamRef | null;
}

/** The team's row of the teams table (§6): only complete games count. */
export interface TeamDetailRow extends DetailRecord {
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
  series: number | null;
  seriesLosses: number | null;
  seriesWins: number | null;
}

/** One position 1–5 with at least one row at `high` or `medium` confidence. */
export interface DetailPositionRecord extends DetailRecord {
  /** Heroes only; `null` on the player page, whose positions have no averages. */
  avgGpm: number | null;
  avgXpm: number | null;
  kda: number | null;
  position: number;
}

export interface DetailHero extends DetailHeroRef {
  /** For example `Melee`. */
  attackType: string | null;
  /** `str`, `agi`, `int` or `all`; other values are kept. */
  primaryAttr: string | null;
  roles: string[];
}

export interface HeroDetailPlayer extends DetailRecord {
  avgGpm: number | null;
  avgXpm: number | null;
  kda: number | null;
  player: DetailPlayerRef | null;
  /** The team of most of the player's games on the hero. */
  team: DetailTeamRef | null;
}

export interface HeroDetailTeam {
  /** Draft bans of the hero by the team's side. */
  bans: number | null;
  losses: number | null;
  /** The team's games on the hero. */
  picks: number | null;
  team: DetailTeamRef | null;
  winRate: number | null;
  wins: number | null;
}

export interface HeroDetail {
  hero: DetailHero;
  players: HeroDetailPlayer[];
  positions: DetailPositionRecord[];
  /** `null` when the hero has no row in the heroes table for this scope. */
  row: HeroDetailRow | null;
  scope: DetailScopeCounts;
  teams: HeroDetailTeam[];
  /** The hero's games without a confident position. */
  unassignedGames: number | null;
}

export interface PlayerDetailTeam extends DetailRecord {
  firstPlayedAt: string | null;
  lastPlayedAt: string | null;
  team: DetailTeamRef | null;
}

export interface PlayerDetailHero extends DetailRecord {
  avgGpm: number | null;
  avgXpm: number | null;
  hero: DetailHeroRef | null;
  kda: number | null;
}

export interface PlayerDetail {
  /** The player's own bio, trimmed; null when empty. */
  bio: string | null;
  heroes: PlayerDetailHero[];
  /** Games without a team. */
  noTeamGames: number | null;
  player: DetailPlayerRef;
  positions: DetailPositionRecord[];
  row: PlayerDetailRow | null;
  scope: DetailScopeCounts;
  teams: PlayerDetailTeam[];
  tournaments: DetailTournamentEntry[];
  unassignedGames: number | null;
}

export interface TeamDetailPlayer extends DetailRecord {
  firstPlayedAt: string | null;
  /** `true`: played the team's latest complete game in scope; `false`: an earlier player; `null`: not sent. */
  inLatestLineup: boolean | null;
  kda: number | null;
  mostPlayedPosition: number | null;
  lastPlayedAt: string | null;
  player: DetailPlayerRef | null;
}

export interface TeamDetailHero extends DetailRecord {
  hero: DetailHeroRef | null;
}

export interface TeamDetailBan {
  bans: number | null;
  hero: DetailHeroRef | null;
}

export interface TeamDetail {
  heroes: TeamDetailHero[];
  /** Heroes the other side banned most; at most ten. */
  opponentBans: TeamDetailBan[];
  /** Heroes the other side played most; wins and losses are the team's. At most ten. */
  opponentPicks: TeamDetailHero[];
  players: TeamDetailPlayer[];
  row: TeamDetailRow | null;
  scope: DetailScopeCounts;
  team: DetailTeamRef;
  tournaments: DetailTournamentEntry[];
}

export async function getHeroDetail(slug: string, scope: DetailScope, signal?: AbortSignal): Promise<HeroDetail> {
  return mapHeroDetail(await getPagedApi<unknown>(heroDetailApiPath(slug, scope), { signal }));
}

export async function getPlayerDetail(profileId: string, scope: DetailScope, signal?: AbortSignal): Promise<PlayerDetail> {
  return mapPlayerDetail(await getPagedApi<unknown>(playerDetailApiPath(profileId, scope), { signal }));
}

export async function getTeamDetail(slug: string, scope: DetailScope, signal?: AbortSignal): Promise<TeamDetail> {
  return mapTeamDetail(await getPagedApi<unknown>(teamDetailApiPath(slug, scope), { signal }));
}

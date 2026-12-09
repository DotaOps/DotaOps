import { getPagedApi } from "@/lib/api";
import { mapPublicGame } from "@/lib/public-game-parse";

/**
 * One public game (`GET /api/public/games/{dotaMatchId}`, docs/reference/public-analytics-api.md sections 10, 12–14 and 20).
 * Every number may be `null`: missing is never zero, and the page shows a dash. A `PARTIAL` game has no timeline, no
 * builds and no kills or deaths at minute 10; an unparsed one also has no advanced values and no laning.
 */

export type GameSide = "RADIANT" | "DIRE";

export type GameState = "FULL" | "PARTIAL";

export interface GameHeroRef {
  dotaHeroId: number | null;
  iconUrl: string | null;
  id: string | null;
  imageUrl: string | null;
  /** The localized name. */
  name: string | null;
  slug: string | null;
}

export interface GamePlayerRef {
  name: string | null;
  profileId: string | null;
}

export interface GameTeamRef {
  id: string | null;
  logoUrl: string | null;
  name: string | null;
  slug: string | null;
  tag: string | null;
}

export interface GamePatchRef {
  id: number;
  /** `null` when the patch catalog has no row for the id. */
  name: string | null;
}

export interface GameTournamentRef {
  id: string | null;
  slug: string | null;
  title: string | null;
}

export interface GameSeriesGame {
  current: boolean;
  /** `null` for a game that is not public (it has no page). */
  dotaMatchId: string | null;
  gameNumber: number | null;
  winnerSide: GameSide | null;
}

export interface GameSeries {
  bestOf: number | null;
  games: GameSeriesGame[];
  id: string | null;
  roundName: string | null;
  roundNumber: number | null;
  seriesNumber: number | null;
  stageName: string | null;
}

export interface GameSideInfo {
  /** The kill score. */
  score: number | null;
  team: GameTeamRef | null;
}

export interface GameDraftEntry {
  dotaHeroId: number | null;
  hero: GameHeroRef | null;
  isPick: boolean;
  order: number | null;
  side: GameSide | null;
}

export interface GameObjective {
  /** The building key (`detail`) for towers, barracks and ancients. */
  building: string | null;
  /** `tower`, `barracks`, `ancient`, `roshan`, `tormentor`, `aegis` or `first_blood`; other values are kept. */
  objective: string;
  playerSlot: number | null;
  /** The side that gained it. */
  side: GameSide | null;
  timeSeconds: number;
}

/** An item from the catalog; an id or key the catalog does not know keeps it and has `null` in the other fields. */
export interface GameItemRef {
  cost: number | null;
  id: number | null;
  imageUrl: string | null;
  key: string | null;
  name: string | null;
}

/** An ability from the catalog, with the same rule for unknown ids as items. */
export interface GameAbilityRef {
  id: number | null;
  imageUrl: string | null;
  isTalent: boolean | null;
  key: string | null;
  name: string | null;
}

export interface GamePlayerItems {
  /** Three entries, `null` for an empty slot. */
  backpack: Array<GameItemRef | null>;
  /** Six entries, `null` for an empty slot. */
  main: Array<GameItemRef | null>;
  neutral: GameItemRef | null;
}

export interface GamePlayerVision {
  campsStacked: number | null;
  firstbloodClaimed: boolean | null;
  observersKilled: number | null;
  observersPlaced: number | null;
  roshanKills: number | null;
  sentriesKilled: number | null;
  sentriesPlaced: number | null;
  stunSeconds: number | null;
  /** Share of the team's fights, 0–1. */
  teamfightParticipation: number | null;
  towerKills: number | null;
}

export interface GamePlayerLaning {
  deaths10: number | null;
  denies10: number | null;
  gold10: number | null;
  gold10VsHeroAvg: number | null;
  gold5: number | null;
  heroAvgGold10: number | null;
  heroAvgLastHits10: number | null;
  kills10: number | null;
  laneEfficiencyPct: number | null;
  lastHits10: number | null;
  lastHits10VsHeroAvg: number | null;
  xp10: number | null;
}

export interface GamePurchase {
  item: GameItemRef | null;
  /** Seconds from the horn; negative before it. */
  timeSeconds: number | null;
}

export interface GameSkill {
  ability: GameAbilityRef | null;
  /** The hero level, from 1. */
  level: number | null;
}

export interface GamePlayerBuild {
  purchases: GamePurchase[];
  skillOrder: GameSkill[];
}

export interface GamePlayer {
  assists: number | null;
  build: GamePlayerBuild | null;
  deaths: number | null;
  denies: number | null;
  gpm: number | null;
  healing: number | null;
  hero: GameHeroRef | null;
  heroDamage: number | null;
  isRoaming: boolean | null;
  items: GamePlayerItems | null;
  kills: number | null;
  /** OpenDota lane code 1–5 (1 bot, 2 mid, 3 top, 4 and 5 jungle). */
  lane: number | null;
  laneRole: string | null;
  laning: GamePlayerLaning | null;
  lastHits: number | null;
  level: number | null;
  netWorth: number | null;
  /** `null`: an unlinked player. */
  player: GamePlayerRef | null;
  position: number | null;
  positionConfidence: string | null;
  side: GameSide;
  slot: number;
  teamId: string | null;
  towerDamage: number | null;
  vision: GamePlayerVision | null;
  won: boolean | null;
  xpm: number | null;
}

export interface GameKill {
  killerSlot: number | null;
  timeSeconds: number;
  victimSlot: number | null;
}

export interface GameTeamfight {
  deaths: number | null;
  direGoldDelta: number | null;
  direXpDelta: number | null;
  endSeconds: number;
  lastDeathSeconds: number | null;
  radiantGoldDelta: number | null;
  radiantXpDelta: number | null;
  startSeconds: number;
}

/**
 * Radiant's estimated chance to win at each minute (docs/reference/public-analytics-api.md section 20). A DotaOps model, not a
 * Valve or OpenDota value.
 */
export interface GameWinProbability {
  /** The model that made the line, for example `wp-2026-1`. */
  modelVersion: string;
  /**
   * One value per minute from the horn, from 0 to 100; `null` for an entry that is not a number in that range. Dire's
   * chance is 100 minus Radiant's.
   */
  radiant: Array<number | null>;
}

export interface GameTimeline {
  kills: GameKill[];
  /** Radiant's gold earned minus Dire's, one value per minute from the horn (not net worth). */
  radiantGoldAdv: number[];
  radiantXpAdv: number[];
  teamfights: GameTeamfight[];
  /** `null` when the game has no gold or XP lead, or the field is missing or malformed. */
  winProbability: GameWinProbability | null;
}

export type GameLaneName = "TOP" | "MID" | "BOT";

export type GameLaneVerdict = "RADIANT" | "DIRE" | "EVEN";

export interface GameLane {
  direGold10: number | null;
  direSlots: number[];
  direXp10: number | null;
  /** Radiant minus Dire. */
  goldDiff10: number | null;
  lane: GameLaneName;
  radiantGold10: number | null;
  radiantSlots: number[];
  radiantXp10: number | null;
  /** `null` when a side is missing, the sides are uneven, or the gold difference is missing. */
  verdict: GameLaneVerdict | null;
  xpDiff10: number | null;
}

export interface GameLaning {
  lanes: GameLane[];
  /** Junglers, roamers and players with no lane, by slot. */
  unlaned: number[];
}

export interface PublicGame {
  dire: GameSideInfo;
  dotaMatchId: string;
  draft: GameDraftEntry[];
  durationSeconds: number | null;
  firstBloodSeconds: number | null;
  gameNumber: number | null;
  /** `null` for an unparsed game. */
  laning: GameLaning | null;
  objectives: GameObjective[];
  /** True when OpenDota parsed the replay. */
  parsed: boolean;
  patch: GamePatchRef | null;
  players: GamePlayer[];
  radiant: GameSideInfo;
  series: GameSeries | null;
  startedAt: string | null;
  state: GameState;
  /** `null` in a `PARTIAL` game. */
  timeline: GameTimeline | null;
  tournament: GameTournamentRef | null;
  winnerSide: GameSide | null;
}

/** The endpoint path of a game (relative to the API base URL). */
export function publicGameApiPath(dotaMatchId: string) {
  return `/public/games/${encodeURIComponent(dotaMatchId)}`;
}

/** One public game. A game that is missing or not public rejects with an `ApiRequestError` of status 404. */
export async function getPublicGame(dotaMatchId: string, signal?: AbortSignal): Promise<PublicGame> {
  return mapPublicGame(await getPagedApi<unknown>(publicGameApiPath(dotaMatchId), { signal }));
}

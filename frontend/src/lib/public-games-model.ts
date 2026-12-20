import type { StatsPageInfo } from "@/lib/public-stats-data";

import { heroPagePath, teamPagePath, type StatsDetailScope } from "./public-stats-paths.ts";
import { formatStatsValue } from "./public-stats-table.ts";

/**
 * The public games list (`GET /api/public/games`, docs/reference/public-analytics-api.md §10, §11): types, response mapping and
 * the view model of a row, for the Matches tab of /stats and the game links of the tournament page. Pure, with only
 * `.ts`-suffixed value imports, so it is unit-tested directly. Every value the API sends may be `null`; the rows keep
 * `null` and the page shows a dash.
 */

export type GameSide = "RADIANT" | "DIRE";

export interface PublicGameHeroRef {
  dotaHeroId: number | null;
  iconUrl: string | null;
  id: string | null;
  imageUrl: string | null;
  name: string | null;
  slug: string | null;
}

export interface PublicGamePlayerRef {
  name: string | null;
  profileId: string | null;
}

export interface PublicGameTeamRef {
  id: string | null;
  logoUrl: string | null;
  name: string | null;
  slug: string | null;
  tag: string | null;
}

export interface PublicGamePlayer {
  /** `null` when the hero is not in `heroes`. */
  hero: PublicGameHeroRef | null;
  /** `null` for a row without a linked profile ("Unlinked player"). */
  player: PublicGamePlayerRef | null;
  slot: number | null;
}

export interface PublicGameSideData {
  players: PublicGamePlayer[];
  /** The kill score. */
  score: number | null;
  team: PublicGameTeamRef | null;
}

export interface PublicGameSeriesRef {
  bestOf: number | null;
  id: string | null;
  roundName: string | null;
  roundNumber: number | null;
  seriesNumber: number | null;
  stageName: string | null;
}

export interface PublicGameListItem {
  dire: PublicGameSideData;
  /** 1 to 20 digits; the address of the game page. */
  dotaMatchId: string;
  durationSeconds: number | null;
  gameNumber: number | null;
  /** The game has OpenDota's parsed data (advanced values); an unparsed game shows a "Not parsed" mark. */
  parsed: boolean;
  patch: { id: number | null; name: string | null } | null;
  radiant: PublicGameSideData;
  series: PublicGameSeriesRef | null;
  startedAt: string | null;
  tournament: { id: string | null; slug: string | null; title: string | null } | null;
  winnerSide: GameSide | null;
}

export interface PublicGamesPage {
  items: PublicGameListItem[];
  page: StatsPageInfo;
}

const DOTA_MATCH_ID_PATTERN = /^\d{1,20}$/;
const EM_DASH = "—";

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

/** Ids are compared with the URL's lower-cased uuids. */
function id(value: unknown) {
  return text(value)?.toLowerCase() ?? null;
}

function records(value: unknown) {
  return Array.isArray(value) ? value.filter(isRecord) : [];
}

export function isDotaMatchId(value: string | null | undefined): value is string {
  return typeof value === "string" && DOTA_MATCH_ID_PATTERN.test(value);
}

/** A Dota match id as the API sends it (a string; a number is accepted when it is a safe integer). */
function dotaMatchIdOf(value: unknown) {
  if (typeof value === "string") {
    const trimmed = value.trim();
    return isDotaMatchId(trimmed) ? trimmed : null;
  }

  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0 ? String(value) : null;
}

function mapHero(value: unknown): PublicGameHeroRef | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    dotaHeroId: num(value.dotaHeroId),
    iconUrl: text(value.iconUrl),
    id: id(value.id),
    imageUrl: text(value.imageUrl),
    name: text(value.name),
    slug: text(value.slug)
  };
}

function mapPlayerRef(value: unknown): PublicGamePlayerRef | null {
  if (!isRecord(value)) {
    return null;
  }

  const profileId = id(value.profileId);
  const name = text(value.name)?.trim() ?? null;
  return profileId || name ? { name, profileId } : null;
}

function mapTeam(value: unknown): PublicGameTeamRef | null {
  if (!isRecord(value)) {
    return null;
  }

  const teamId = id(value.id);
  const name = text(value.name);

  return teamId || name
    ? { id: teamId, logoUrl: text(value.logoUrl), name, slug: text(value.slug), tag: text(value.tag) }
    : null;
}

function mapSide(value: unknown): PublicGameSideData {
  const side = isRecord(value) ? value : {};
  const players = records(side.players).map((player) => ({
    hero: mapHero(player.hero),
    player: mapPlayerRef(player.player),
    slot: num(player.slot)
  }));

  // The API orders by slot already; a missing slot goes last.
  players.sort((left, right) => (left.slot ?? Infinity) - (right.slot ?? Infinity));

  return { players, score: num(side.score), team: mapTeam(side.team) };
}

function mapSeries(value: unknown): PublicGameSeriesRef | null {
  if (!isRecord(value)) {
    return null;
  }

  return {
    bestOf: num(value.bestOf),
    id: id(value.id),
    roundName: text(value.roundName),
    roundNumber: num(value.roundNumber),
    seriesNumber: num(value.seriesNumber),
    stageName: text(value.stageName)
  };
}

function mapWinnerSide(value: unknown): GameSide | null {
  const side = text(value)?.toUpperCase();
  return side === "RADIANT" || side === "DIRE" ? side : null;
}

/** One game of the list; `null` without a valid Dota match id, because such a game has no page to link to. */
export function mapPublicGameListItem(value: Record<string, unknown>): PublicGameListItem | null {
  const dotaMatchId = dotaMatchIdOf(value.dotaMatchId);

  if (!dotaMatchId) {
    return null;
  }

  const patch = isRecord(value.patch) ? { id: num(value.patch.id), name: text(value.patch.name) } : null;
  const tournament = isRecord(value.tournament)
    ? { id: id(value.tournament.id), slug: text(value.tournament.slug), title: text(value.tournament.title) }
    : null;

  return {
    dire: mapSide(value.dire),
    dotaMatchId,
    durationSeconds: num(value.durationSeconds),
    gameNumber: num(value.gameNumber),
    parsed: value.parsed === true,
    patch: patch && (patch.id !== null || patch.name !== null) ? patch : null,
    radiant: mapSide(value.radiant),
    series: mapSeries(value.series),
    startedAt: text(value.startedAt),
    tournament,
    winnerSide: mapWinnerSide(value.winnerSide)
  };
}

function mapPageInfo(value: unknown, itemCount: number, defaultSize: number): StatsPageInfo {
  const page = isRecord(value) ? value : {};
  const pageNumber = num(page.page) ?? 0;
  const totalPages = num(page.totalPages) ?? (itemCount > 0 ? 1 : 0);

  return {
    hasNext: typeof page.hasNext === "boolean" ? page.hasNext : pageNumber + 1 < totalPages,
    hasPrevious: typeof page.hasPrevious === "boolean" ? page.hasPrevious : pageNumber > 0,
    page: pageNumber,
    size: num(page.size) ?? defaultSize,
    totalElements: num(page.totalElements) ?? itemCount,
    totalPages
  };
}

/** The `data` of a games response. Throws when it has no `items` list. */
export function mapPublicGamesPage(value: unknown, requestedSize: number): PublicGamesPage {
  if (!isRecord(value) || !Array.isArray(value.items)) {
    throw new Error("The games response was not in the expected format.");
  }

  const items = records(value.items).flatMap((item) => {
    const mapped = mapPublicGameListItem(item);
    return mapped ? [mapped] : [];
  });

  return { items, page: mapPageInfo(value.page, items.length, requestedSize) };
}

/** The game page of the other helper's route `/stats/matches/[dotaMatchId]`. */
export function publicGamePath(dotaMatchId: string) {
  return `/stats/matches/${encodeURIComponent(dotaMatchId)}`;
}

/** `2026-09-14` and `15:02`, in UTC; `null` for a missing or unreadable time. */
export function formatGameStart(startedAt: string | null) {
  if (!startedAt) {
    return null;
  }

  const time = new Date(startedAt);

  if (Number.isNaN(time.getTime())) {
    return null;
  }

  const iso = time.toISOString();
  return { date: iso.slice(0, 10), time: iso.slice(11, 16) };
}

function humanize(value: string) {
  const words = value.replace(/[_-]+/g, " ").trim();
  return words ? words.charAt(0).toUpperCase() + words.slice(1) : "";
}

/**
 * Stage, round and game, for example `Playoffs · Grand final · Game 2 · Bo5`. The default stage `main` says nothing and
 * is left out; a best-of-one shows only `Bo1`.
 */
export function gameStageText(item: Pick<PublicGameListItem, "gameNumber" | "series">) {
  const series = item.series;
  const stage = series?.stageName && series.stageName.toLowerCase() !== "main" ? humanize(series.stageName) : null;
  const round = series?.roundName ?? (series?.roundNumber ? `Round ${series.roundNumber}` : null);
  const bestOf = series?.bestOf && series.bestOf > 0 ? series.bestOf : null;
  const game = bestOf !== 1 && item.gameNumber ? `Game ${item.gameNumber}` : null;

  return [stage, round, game, bestOf ? `Bo${bestOf}` : null].filter(Boolean).join(" · ");
}

export function formatGamePatch(patch: PublicGameListItem["patch"]) {
  if (!patch) {
    return EM_DASH;
  }

  return patch.name ?? (patch.id !== null ? `id ${patch.id}` : EM_DASH);
}

export interface GameRowHero {
  iconUrl: string | null;
  key: string;
  /** Shown as the icon's initials when there is no picture. */
  name: string | null;
  /** The tooltip and accessible name: hero and player. */
  title: string;
}

export interface GameRowSide {
  heroes: GameRowHero[];
  /** The team page, with the list's scope; `null` (plain text) without a team or a valid slug. */
  href: string | null;
  isWinner: boolean;
  logoUrl: string | null;
  /** `null` when the side has no team. */
  name: string | null;
  score: number | null;
  tag: string | null;
}

export interface GameRow {
  /** The accessible name of the row's link. */
  ariaLabel: string;
  date: string | null;
  dire: GameRowSide;
  duration: string;
  href: string;
  key: string;
  parsed: boolean;
  patch: string;
  radiant: GameRowSide;
  scoreText: string;
  stageText: string;
  time: string | null;
  tournamentTitle: string | null;
}

function heroTitle(player: PublicGamePlayer) {
  return `${player.hero?.name ?? "Unknown hero"} · ${player.player?.name ?? "Unlinked player"}`;
}

function rowSide(
  side: PublicGameSideData,
  isWinner: boolean,
  sideKey: string,
  scope: StatsDetailScope | null
): GameRowSide {
  return {
    heroes: side.players.map((player, index) => ({
      iconUrl: player.hero?.iconUrl ?? null,
      key: `${sideKey}-${player.slot ?? "i" + index}`,
      name: player.hero?.name ?? null,
      title: heroTitle(player)
    })),
    href: teamPagePath(side.team?.slug, scope),
    isWinner,
    logoUrl: side.team?.logoUrl ?? null,
    name: side.team?.name ?? null,
    score: side.score,
    tag: side.team?.tag ?? null
  };
}

function scoreText(radiant: number | null, dire: number | null) {
  return radiant === null && dire === null ? EM_DASH : `${radiant ?? EM_DASH} : ${dire ?? EM_DASH}`;
}

/**
 * What a row of the games list shows. The team names link to the team pages with `scope`, the list's tournament,
 * patch and time range.
 */
export function publicGameRow(item: PublicGameListItem, scope: StatsDetailScope | null = null): GameRow {
  const start = formatGameStart(item.startedAt);
  const radiantName = item.radiant.team?.name ?? "Radiant";
  const direName = item.dire.team?.name ?? "Dire";
  const score = scoreText(item.radiant.score, item.dire.score);
  const names = { RADIANT: radiantName, DIRE: direName };
  const winner = item.winnerSide ? names[item.winnerSide] : null;

  return {
    ariaLabel: [
      `Open game ${item.dotaMatchId}: ${radiantName} ${score} ${direName}`,
      winner ? `${winner} won` : null,
      start ? `${start.date} ${start.time} UTC` : null
    ]
      .filter(Boolean)
      .join(", "),
    date: start?.date ?? null,
    dire: rowSide(item.dire, item.winnerSide === "DIRE", "dire", scope),
    duration: formatStatsValue(item.durationSeconds, "duration"),
    href: publicGamePath(item.dotaMatchId),
    key: item.dotaMatchId,
    parsed: item.parsed,
    patch: formatGamePatch(item.patch),
    radiant: rowSide(item.radiant, item.winnerSide === "RADIANT", "radiant", scope),
    scoreText: score,
    stageText: gameStageText(item),
    time: start?.time ?? null,
    tournamentTitle: item.tournament?.title ?? null
  };
}

/**
 * The name for the "Player: …" filter chip: the public name of that player in any loaded game, else `null` (the chip
 * then says only "Player").
 */
export function publicGamesPlayerName(items: readonly PublicGameListItem[], profileId: string | null) {
  if (!profileId) {
    return null;
  }

  const wanted = profileId.toLowerCase();

  for (const item of items) {
    for (const player of [...item.radiant.players, ...item.dire.players]) {
      if (player.player?.profileId === wanted && player.player.name) {
        return player.player.name;
      }
    }
  }

  return null;
}

/** A game link of a series on the tournament page: `G2`, to the game page. */
export interface SeriesGameLink {
  dotaMatchId: string;
  href: string;
  label: string;
  /** For example `Game 2: Team Falcons won (Radiant)`. */
  title: string;
  winnerSide: GameSide | null;
}

function addHeroLinks(players: readonly PublicGamePlayer[], heroes: Map<string, string>) {
  for (const { hero } of players) {
    const href = heroPagePath(hero?.slug);
    if (hero?.id && href) {
      heroes.set(hero.id.toLowerCase(), href);
    }
  }
}

/** Reuse the team's public games for destinations that are absent from its private analytics response. */
export function teamGameLinks(items: readonly PublicGameListItem[], teamId: string) {
  const heroes = new Map<string, string>();
  const tournaments = new Map<string, string>();
  const opponents = new Map<string, string>();
  for (const { radiant, dire, series, tournament } of items) {
    if (tournament?.id && tournament.slug) {
      tournaments.set(tournament.id.toLowerCase(), `/turnirji/${encodeURIComponent(tournament.slug)}`);
    }
    addHeroLinks(radiant.players, heroes);
    addHeroLinks(dire.players, heroes);
    const ownSide = [radiant, dire].find((side) => side.team?.id?.toLowerCase() === teamId.toLowerCase());
    if (series?.id && ownSide) {
      const opponent = ownSide === radiant ? dire.team : radiant.team;
      const href = teamPagePath(opponent?.slug);
      if (href) {
        opponents.set(series.id.toLowerCase(), href);
      }
    }
  }
  return { heroes, opponents, series: groupPublicGamesBySeries(items), tournaments };
}

function seriesGameResult(game: PublicGameListItem) {
  if (!game.winnerSide) return null;
  const radiant = game.winnerSide === "RADIANT";
  const team = (radiant ? game.radiant : game.dire).team?.name;
  const side = radiant ? "Radiant" : "Dire";
  return team ? `${team} won (${side})` : `${side} won`;
}

function compareMatchIds(left: string, right: string) {
  if (left.length !== right.length) return left.length - right.length;
  if (left === right) return 0;
  return left < right ? -1 : 1;
}

function startTime(item: PublicGameListItem) {
  const time = item.startedAt ? new Date(item.startedAt).getTime() : Number.NaN;
  return Number.isNaN(time) ? Infinity : time;
}

/**
 * The public games of each series (`series.id`), in game order: by game number (missing last), then start time, then
 * Dota match id. A game listed twice (pages that shifted while loading) counts once; games without a series are left
 * out.
 */
export function groupPublicGamesBySeries(items: readonly PublicGameListItem[]): Map<string, SeriesGameLink[]> {
  const seen = new Set<string>();
  const bySeries = new Map<string, PublicGameListItem[]>();

  for (const item of items) {
    const seriesId = item.series?.id;

    if (!seriesId || seen.has(item.dotaMatchId)) {
      continue;
    }

    seen.add(item.dotaMatchId);
    bySeries.set(seriesId, [...(bySeries.get(seriesId) ?? []), item]);
  }

  const links = new Map<string, SeriesGameLink[]>();

  for (const [seriesId, games] of bySeries) {
    const ordered = [...games].sort(
      (left, right) =>
        (left.gameNumber ?? Infinity) - (right.gameNumber ?? Infinity) ||
        startTime(left) - startTime(right) ||
        compareMatchIds(left.dotaMatchId, right.dotaMatchId)
    );

    links.set(
      seriesId,
      ordered.map((game, index) => {
        const number = game.gameNumber ?? index + 1;
        const result = seriesGameResult(game);

        return {
          dotaMatchId: game.dotaMatchId,
          href: publicGamePath(game.dotaMatchId),
          label: `G${number}`,
          title: result ? `Game ${number}: ${result}` : `Game ${number}`,
          winnerSide: game.winnerSide
        };
      })
    );
  }

  return links;
}

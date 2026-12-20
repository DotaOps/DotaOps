import type {
  DetailPositionRecord,
  DetailScopeCounts,
  HeroDetail,
  HeroDetailRow,
  PlayerDetail,
  PlayerDetailRow,
  TeamDetail,
  TeamDetailPlayer,
  TeamDetailRow
} from "./public-detail-data";
import type { DetailKind, DetailScope } from "./public-detail-scope";
import type { GameRow, PublicGameListItem, PublicGameSideData } from "./public-games-model";

import { detailRangeText, hasDetailScope } from "./public-detail-scope.ts";
import { publicGameRow } from "./public-games-model.ts";
import { teamPagePath } from "./public-stats-paths.ts";
import { formatStatsValue } from "./public-stats-table.ts";

/**
 * What the hero, player and team pages show: the numbers block, position and lineup rows, the scope line, the game rows
 * of the entity and the page titles. Pure, with only `.ts`-suffixed value imports, so it is unit-tested directly. A
 * `null` number is always an em dash, never 0.
 */

export const EM_DASH = "—";

export const POSITION_NAMES: Readonly<Record<number, string>> = {
  1: "Carry",
  2: "Mid",
  3: "Offlane",
  4: "Soft support",
  5: "Hard support"
};

const ATTRIBUTE_NAMES: Readonly<Record<string, string>> = {
  agi: "Agility",
  all: "Universal",
  int: "Intelligence",
  str: "Strength"
};

const NOUNS: Readonly<Record<DetailKind, string>> = { hero: "hero", player: "player", team: "team" };

export function detailNoun(kind: DetailKind) {
  return NOUNS[kind];
}

export function formatCount(value: number | null) {
  return formatStatsValue(value, "count");
}

export function formatRate(value: number | null) {
  return formatStatsValue(value, "rate");
}

export function formatDecimal(value: number | null) {
  return formatStatsValue(value, "decimal");
}

export function formatDuration(value: number | null) {
  return formatStatsValue(value, "duration");
}

/** `20–18`; an em dash for a missing side, and a single em dash when both are missing. */
export function recordText(wins: number | null, losses: number | null) {
  return wins === null && losses === null ? EM_DASH : `${formatCount(wins)}–${formatCount(losses)}`;
}

/** `Carry`; `null` for a position outside 1–5. */
export function positionName(position: number | null) {
  return position === null ? null : (POSITION_NAMES[position] ?? null);
}

/** `1 · Carry`; `Position 6` for an unknown number; an em dash for none. */
export function positionLabel(position: number | null) {
  if (position === null) {
    return EM_DASH;
  }

  const name = positionName(position);
  return name ? `${position} · ${name}` : `Position ${position}`;
}

/** `Agility` for `agi`; an unknown value as it is. */
export function primaryAttrLabel(attr: string | null) {
  return attr ? (ATTRIBUTE_NAMES[attr] ?? attr) : null;
}

/** The UTC day of an instant, `2026-03-01`; an em dash for a missing or unreadable time. */
export function detailDate(instant: string | null) {
  if (!instant) {
    return EM_DASH;
  }

  const time = new Date(instant);
  return Number.isNaN(time.getTime()) ? EM_DASH : time.toISOString().slice(0, 10);
}

/** `Patch 7.41`, or `Patch id 60` when the catalog has no name (as in the /stats filters). */
export function patchLabel(patch: { id: number; name: string | null }) {
  return patch.name ? `Patch ${patch.name}` : `Patch id ${patch.id}`;
}

function wonLost(wins: number | null, losses: number | null) {
  return wins === null && losses === null ? null : `${formatCount(wins)} won · ${formatCount(losses)} lost`;
}

function kdaLine(kills: number | null, deaths: number | null, assists: number | null) {
  return kills === null && deaths === null && assists === null
    ? null
    : `${formatDecimal(kills)} / ${formatDecimal(deaths)} / ${formatDecimal(assists)} K/D/A`;
}

export interface DetailStat {
  /** How the value is computed; the tooltip. */
  hint?: string;
  key: string;
  label: string;
  /** A second line under the value: its parts or its denominator. */
  sub: string | null;
  value: string;
}

export interface DetailStatGroup {
  id: string;
  /** `tiles`: large values; `facts`: a compact list of label and value. */
  layout: "facts" | "tiles";
  stats: DetailStat[];
  title: string;
}

const KDA_HINT = "(kills + assists) / max(deaths, 1) over the summed values";

function stat(key: string, label: string, value: string, sub: string | null = null, hint?: string): DetailStat {
  return hint ? { hint, key, label, sub, value } : { key, label, sub, value };
}

type AverageFields = Pick<
  HeroDetailRow,
  "avgDenies" | "avgHealing" | "avgHeroDamage" | "avgLastHits" | "avgLevel" | "avgNetWorth" | "avgTowerDamage"
>;

/** Averages per game that heroes and players share; kills, deaths and assists are under the KDA. */
function farmAndDamage(row: AverageFields): DetailStat[] {
  return [
    stat("avgLastHits", "Last hits", formatDecimal(row.avgLastHits)),
    stat("avgDenies", "Denies", formatDecimal(row.avgDenies)),
    stat("avgLevel", "Level", formatDecimal(row.avgLevel), null, "Final level"),
    stat("avgHeroDamage", "Hero damage", formatDecimal(row.avgHeroDamage)),
    stat("avgTowerDamage", "Tower damage", formatDecimal(row.avgTowerDamage)),
    stat("avgHealing", "Healing", formatDecimal(row.avgHealing), null, "Hero healing"),
    stat("avgNetWorth", "Net worth", formatDecimal(row.avgNetWorth), null, "Final net worth")
  ];
}

/** The hero's numbers: record and draft as tiles, then the sides and the averages per game. */
export function heroStatGroups(row: HeroDetailRow, scope: DetailScopeCounts): DetailStatGroup[] {
  const drafts = `${formatCount(scope.gamesWithDraft)} games with a draft`;

  return [
    {
      id: "summary",
      layout: "tiles",
      stats: [
        stat("games", "Games", formatCount(row.games), wonLost(row.wins, row.losses)),
        stat("winRate", "Win rate", formatRate(row.winRate)),
        stat("pickRate", "Pick rate", formatRate(row.pickRate), `of ${formatCount(scope.games)} games`, "Games on the hero / games in scope"),
        stat("banRate", "Ban rate", formatRate(row.banRate), `${formatCount(row.bans)} bans · ${drafts}`, "Bans / games with a draft"),
        stat("contestRate", "Contest rate", formatRate(row.contestRate), `of ${drafts}`, "Games with a draft in which the hero was picked or banned / games with a draft"),
        stat("kda", "KDA", formatDecimal(row.kda), kdaLine(row.avgKills, row.avgDeaths, row.avgAssists), KDA_HINT)
      ],
      title: "Summary"
    },
    {
      id: "sides",
      layout: "facts",
      stats: [
        stat("radiantGames", "Radiant games", formatCount(row.radiantGames)),
        stat("radiantWinRate", "Radiant win rate", formatRate(row.radiantWinRate)),
        stat("direGames", "Dire games", formatCount(row.direGames)),
        stat("direWinRate", "Dire win rate", formatRate(row.direWinRate))
      ],
      title: "Sides"
    },
    {
      id: "averages",
      layout: "facts",
      stats: [
        stat("avgGpm", "GPM", formatDecimal(row.avgGpm), null, "Gold per minute"),
        stat("avgXpm", "XPM", formatDecimal(row.avgXpm), null, "Experience per minute"),
        ...farmAndDamage(row)
      ],
      title: "Averages per game"
    }
  ];
}

/** The player's numbers: record, KDA, position and farm as tiles, then the other averages per game. */
export function playerStatGroups(row: PlayerDetailRow): DetailStatGroup[] {
  return [
    {
      id: "summary",
      layout: "tiles",
      stats: [
        stat("games", "Games", formatCount(row.games), wonLost(row.wins, row.losses)),
        stat("winRate", "Win rate", formatRate(row.winRate)),
        stat("kda", "KDA", formatDecimal(row.kda), kdaLine(row.avgKills, row.avgDeaths, row.avgAssists), KDA_HINT),
        stat(
          "mostPlayedPosition",
          "Most-played position",
          positionLabel(row.mostPlayedPosition),
          null,
          "Among games with a high or medium confidence position"
        ),
        stat("avgGpm", "GPM", formatDecimal(row.avgGpm), null, "Average gold per minute"),
        stat("avgXpm", "XPM", formatDecimal(row.avgXpm), null, "Average experience per minute")
      ],
      title: "Summary"
    },
    { id: "averages", layout: "facts", stats: farmAndDamage(row), title: "Averages per game" }
  ];
}

/** The team's numbers: games, series and duration as tiles, then the team totals per game. */
export function teamStatGroups(row: TeamDetailRow): DetailStatGroup[] {
  const undecided =
    row.series !== null && row.seriesWins !== null && row.seriesLosses !== null
      ? row.series - row.seriesWins - row.seriesLosses
      : 0;
  const seriesSub = wonLost(row.seriesWins, row.seriesLosses);
  const durationSub =
    row.avgDurationWinsSeconds === null && row.avgDurationLossesSeconds === null
      ? null
      : `${formatDuration(row.avgDurationWinsSeconds)} in wins · ${formatDuration(row.avgDurationLossesSeconds)} in losses`;

  return [
    {
      id: "summary",
      layout: "tiles",
      stats: [
        stat("games", "Games", formatCount(row.games), wonLost(row.wins, row.losses)),
        stat("winRate", "Win rate", formatRate(row.winRate)),
        stat(
          "series",
          "Series",
          formatCount(row.series),
          seriesSub && undecided > 0 ? `${seriesSub} · ${formatCount(undecided)} without a winner` : seriesSub,
          "Series with at least one of the team's games in scope"
        ),
        stat("avgDurationSeconds", "Average duration", formatDuration(row.avgDurationSeconds), durationSub)
      ],
      title: "Summary"
    },
    {
      id: "totals",
      layout: "facts",
      stats: [
        stat("avgKills", "Kills", formatDecimal(row.avgKills)),
        stat("avgDeaths", "Deaths", formatDecimal(row.avgDeaths)),
        stat("avgAssists", "Assists", formatDecimal(row.avgAssists)),
        stat("avgGpm", "GPM", formatDecimal(row.avgGpm), null, "Gold per minute, summed over the five players"),
        stat("avgXpm", "XPM", formatDecimal(row.avgXpm), null, "Experience per minute, summed over the five players"),
        stat("avgLastHits", "Last hits", formatDecimal(row.avgLastHits)),
        stat("avgDenies", "Denies", formatDecimal(row.avgDenies))
      ],
      title: "Team totals per game"
    }
  ];
}

export interface DetailPositionRow extends DetailPositionRecord {
  label: string;
  /** Share of the entity's games, 0–100; `null` without a total. */
  share: number | null;
}

/**
 * Positions with their share of the entity's games. `total` is the row's games; without a row it is the positions'
 * games plus the unassigned ones.
 */
export function detailPositionRows(
  positions: readonly DetailPositionRecord[],
  rowGames: number | null,
  unassignedGames: number | null
): DetailPositionRow[] {
  const counted = positions.reduce((sum, entry) => sum + (entry.games ?? 0), 0) + (unassignedGames ?? 0);
  const total = rowGames ?? (counted > 0 ? counted : null);

  return positions.map((entry) => ({
    ...entry,
    label: positionLabel(entry.position),
    share: total && entry.games !== null ? Math.round((entry.games / total) * 10_000) / 100 : null
  }));
}

export interface TeamPlayerGroup {
  key: "earlier" | "latest" | "players";
  players: TeamDetailPlayer[];
  /** The group's heading; `null` when the table has only one group of players that need no heading. */
  title: string | null;
}

/**
 * The team's players in the API's order, split into the latest lineup and earlier players. Headings show only when
 * there are earlier players; a list without `inLatestLineup` values is one group without a heading.
 */
export function teamPlayerGroups(players: readonly TeamDetailPlayer[]): TeamPlayerGroup[] {
  const latest = players.filter((player) => player.inLatestLineup === true);
  const earlier = players.filter((player) => player.inLatestLineup === false);
  const unknown = players.filter((player) => player.inLatestLineup === null);

  if (earlier.length === 0) {
    return players.length > 0 ? [{ key: "players", players: [...players], title: null }] : [];
  }

  const groups: TeamPlayerGroup[] = [];

  if (latest.length > 0 || unknown.length > 0) {
    groups.push({ key: "latest", players: [...latest, ...unknown], title: "Latest lineup" });
  }

  groups.push({ key: "earlier", players: earlier, title: "Earlier players" });
  return groups;
}

/**
 * The scope in words: `All public tournament games`, or its parts, for example
 * `The International 2026 · Patch 7.41 · 2026-03-01 to 2026-11-29 (UTC)`. A tournament or patch whose name is not known
 * yet is named generically.
 */
export function detailScopeText(scope: DetailScope, names: { patch?: string | null; tournament?: string | null } = {}) {
  if (!hasDetailScope(scope)) {
    return "All public tournament games";
  }

  const range = detailRangeText(scope);
  const parts = [
    scope.tournamentId ? (names.tournament ?? "One tournament") : null,
    scope.patchId !== null ? (names.patch ?? `Patch id ${scope.patchId}`) : null,
    range ? `${range} (UTC)` : null
  ];

  return parts.filter((part): part is string => Boolean(part)).join(" · ");
}

/** The count line of the scope bar; the player page has none, because its scope counts every player's games. */
export function detailScopeCountText(kind: DetailKind, counts: DetailScopeCounts) {
  const games = gamesPhrase(counts.games);

  switch (kind) {
    case "hero":
      return games ? `${games} in scope · ${formatCount(counts.gamesWithDraft)} with a draft` : null;
    case "team":
      return games ? `${games} of the team in scope` : null;
    case "player":
      return null;
  }
}

/** Whose games a list shows: the row then marks that hero, player or team. */
export type DetailGameFocus = { heroId: string; kind: "hero" } | { kind: "player"; profileId: string } | { kind: "team"; teamId: string };

export interface DetailGameRow {
  base: GameRow;
  /** The indexes, in `base.dire.heroes`, of the focused hero or player. */
  direFocus: number[];
  direHref: string | null;
  /** The side of the focused hero, player or team; `null` when it is on neither or on both. */
  focusSide: "dire" | "radiant" | null;
  radiantFocus: number[];
  /** The team pages of the two sides, with the page's scope; `null` without a team slug. */
  radiantHref: string | null;
  /** The game's result for the focused side; `null` when the side or the winner is unknown. */
  result: "lost" | "won" | null;
}

function focusIndexes(side: PublicGameSideData, focus: DetailGameFocus) {
  if (focus.kind === "team") {
    return [];
  }

  return side.players.flatMap((player, index) => {
    const matches =
      focus.kind === "hero"
        ? player.hero?.id === focus.heroId.toLowerCase()
        : player.player?.profileId === focus.profileId.toLowerCase();

    return matches ? [index] : [];
  });
}

function sideHasFocus(side: PublicGameSideData, focus: DetailGameFocus, indexes: number[]) {
  return focus.kind === "team" ? side.team?.id === focus.teamId.toLowerCase() : indexes.length > 0;
}

/** A row of the games list on a detail page: the shared row view of /stats plus the entity's side and result. */
export function detailGameRow(item: PublicGameListItem, focus: DetailGameFocus, scope: DetailScope): DetailGameRow {
  const radiantFocus = focusIndexes(item.radiant, focus);
  const direFocus = focusIndexes(item.dire, focus);
  const onRadiant = sideHasFocus(item.radiant, focus, radiantFocus);
  const onDire = sideHasFocus(item.dire, focus, direFocus);
  let focusSide: DetailGameRow["focusSide"] = null;
  if (onRadiant !== onDire) focusSide = onRadiant ? "radiant" : "dire";
  let result: DetailGameRow["result"] = null;
  if (focusSide && item.winnerSide) result = focusSide === item.winnerSide.toLowerCase() ? "won" : "lost";

  return {
    base: publicGameRow(item),
    direFocus,
    direHref: teamPagePath(item.dire.team?.slug, scope),
    focusSide,
    radiantFocus,
    radiantHref: teamPagePath(item.radiant.team?.slug, scope),
    result
  };
}

export function heroCountLabel(count: number) {
  if (!count) return null;
  return count === 1 ? "1 hero" : `${formatCount(count)} heroes`;
}

function gamesPhrase(games: number | null) {
  if (games === null) return null;
  return `${formatCount(games)} ${games === 1 ? "game" : "games"}`;
}

/** `Anti-Mage · Hero stats · DotaOps`. */
export function heroPageTitle(detail: Pick<HeroDetail, "hero">) {
  return `${detail.hero.name ?? "Unknown hero"} · Hero stats · DotaOps`;
}

export function playerPageTitle(detail: Pick<PlayerDetail, "player">) {
  return `${detail.player.name ?? "Unknown player"} · Player stats · DotaOps`;
}

export function teamPageTitle(detail: Pick<TeamDetail, "team">) {
  return `${detail.team.name ?? "Unknown team"} · Team stats · DotaOps`;
}

/** For example `Anti-Mage in public Dota 2 tournament games: 41 games, 48.78% won, picked in 4.53% of games.` */
function recordSentence(subject: string, row: { games: number | null; winRate: number | null } | null, extra: string | null = null) {
  const games = row && row.games !== null && row.games > 0 ? gamesPhrase(row.games) : null;

  if (!games) {
    return `${subject} in public Dota 2 tournament games.`;
  }

  const parts = [games, row?.winRate !== null && row?.winRate !== undefined ? `${formatRate(row.winRate)} won` : null, extra];
  return `${subject} in public Dota 2 tournament games: ${parts.filter(Boolean).join(", ")}.`;
}

/** The page description for link previews, from the loaded numbers. */
export function heroPageDescription(detail: Pick<HeroDetail, "hero" | "row">) {
  const pickRate = detail.row?.pickRate ?? null;
  return recordSentence(
    detail.hero.name ?? "A hero",
    detail.row,
    pickRate === null ? null : `picked in ${formatRate(pickRate)} of games`
  );
}

export function playerPageDescription(detail: Pick<PlayerDetail, "player" | "row">) {
  return recordSentence(detail.player.name ?? "A player", detail.row);
}

export function teamPageDescription(detail: Pick<TeamDetail, "row" | "team">) {
  return recordSentence(detail.team.name ?? "A team", detail.row);
}

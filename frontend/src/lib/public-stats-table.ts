import type { HeroStatsRow, PlayerStatsRow, TeamStatsRow } from "@/lib/public-stats-data";
import type { StatsTableTab, StatsUrlState } from "@/lib/public-stats-url-state";

import { heroPagePath, playerPagePath, teamPagePath, type StatsDetailScope } from "./public-stats-paths.ts";

/**
 * Columns, formatting, value coloring, export and name links of the /stats tables. Pure, with only `.ts`-suffixed value
 * imports, so it is unit-tested directly.
 */

export type StatsColumnKind = "text" | "count" | "rate" | "decimal" | "duration" | "position";

export interface StatsColumn<Row> {
  /** Which value is better: decides green and red. `null` never colors (names, positions). */
  better: "higher" | "lower" | null;
  /** How the value is computed; added to the header's tooltip. */
  description?: string;
  /** The row field; also the API sort key when `sortable`. */
  key: keyof Row & string;
  kind: StatsColumnKind;
  /** Short header. */
  label: string;
  sortable: boolean;
  /** Full name: the export header and the header's tooltip. */
  title: string;
}

export type StatsCellValue = number | string | null;

/** Rows under this many games are dimmed, uncolored and left out of the color scale (plan §2, small samples). */
export const SMALL_SAMPLE_GAMES = 5;

const EM_DASH = "—";

function column<Row>(
  key: keyof Row & string,
  label: string,
  title: string,
  kind: StatsColumnKind,
  options: { better?: "higher" | "lower" | null; description?: string; sortable?: boolean } = {}
): StatsColumn<Row> {
  const numeric = kind !== "text" && kind !== "position";
  const defaultBetter = numeric ? "higher" : null;

  return {
    better: options.better === undefined ? defaultBetter : options.better,
    ...(options.description ? { description: options.description } : {}),
    key,
    kind,
    label,
    sortable: options.sortable ?? true,
    title
  };
}

function recordColumns<Row extends { games: number | null; losses: number | null; winRate: number | null; wins: number | null }>() {
  return [
    column<Row>("games", "Games", "Games", "count"),
    column<Row>("wins", "W", "Wins", "count"),
    column<Row>("losses", "L", "Losses", "count", { better: "lower" }),
    column<Row>("winRate", "Win %", "Win rate", "rate")
  ];
}

function performanceColumns<
  Row extends {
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
>() {
  return [
    column<Row>("avgKills", "K", "Average kills", "decimal"),
    column<Row>("avgDeaths", "D", "Average deaths", "decimal", { better: "lower" }),
    column<Row>("avgAssists", "A", "Average assists", "decimal"),
    column<Row>("kda", "KDA", "KDA", "decimal", {
      description: "(kills + assists) / max(deaths, 1) over the summed values"
    }),
    column<Row>("avgGpm", "GPM", "Average gold per minute", "decimal"),
    column<Row>("avgXpm", "XPM", "Average experience per minute", "decimal"),
    column<Row>("avgLastHits", "LH", "Average last hits", "decimal"),
    column<Row>("avgDenies", "DN", "Average denies", "decimal"),
    column<Row>("avgLevel", "Lvl", "Average final level", "decimal"),
    column<Row>("avgHeroDamage", "Hero dmg", "Average hero damage", "decimal"),
    column<Row>("avgTowerDamage", "Tower dmg", "Average tower damage", "decimal"),
    column<Row>("avgHealing", "Healing", "Average hero healing", "decimal"),
    column<Row>("avgNetWorth", "Net worth", "Average final net worth", "decimal")
  ];
}

export const HERO_STATS_COLUMNS: readonly StatsColumn<HeroStatsRow>[] = [
  column<HeroStatsRow>("name", "Hero", "Hero", "text"),
  ...recordColumns<HeroStatsRow>(),
  column<HeroStatsRow>("radiantGames", "Radiant", "Games on Radiant", "count"),
  column<HeroStatsRow>("radiantWinRate", "Radiant win %", "Win rate on Radiant", "rate"),
  column<HeroStatsRow>("direGames", "Dire", "Games on Dire", "count"),
  column<HeroStatsRow>("direWinRate", "Dire win %", "Win rate on Dire", "rate"),
  column<HeroStatsRow>("pickRate", "Pick %", "Pick rate", "rate", { description: "games on the hero / games in scope" }),
  column<HeroStatsRow>("bans", "Bans", "Bans", "count"),
  column<HeroStatsRow>("banRate", "Ban %", "Ban rate", "rate", { description: "bans / games with a draft" }),
  column<HeroStatsRow>("contestRate", "Contest %", "Contest rate", "rate", {
    description: "games with a draft in which the hero was picked or banned / games with a draft"
  }),
  ...performanceColumns<HeroStatsRow>()
];

export const PLAYER_STATS_COLUMNS: readonly StatsColumn<PlayerStatsRow>[] = [
  column<PlayerStatsRow>("name", "Player", "Player", "text"),
  column<PlayerStatsRow>("teamName", "Team", "Team", "text", {
    description: "the team of most of the player's games in scope"
  }),
  ...recordColumns<PlayerStatsRow>(),
  column<PlayerStatsRow>("mostPlayedPosition", "Pos", "Most-played position", "position"),
  ...performanceColumns<PlayerStatsRow>()
];

export const TEAM_STATS_COLUMNS: readonly StatsColumn<TeamStatsRow>[] = [
  column<TeamStatsRow>("name", "Team", "Team", "text"),
  column<TeamStatsRow>("tag", "Tag", "Tag", "text", { sortable: false }),
  ...recordColumns<TeamStatsRow>(),
  column<TeamStatsRow>("series", "Series", "Series played", "count"),
  column<TeamStatsRow>("seriesWins", "Series W", "Series won", "count"),
  column<TeamStatsRow>("seriesLosses", "Series L", "Series lost", "count", { better: "lower" }),
  column<TeamStatsRow>("avgKills", "K", "Average team kills per game", "decimal"),
  column<TeamStatsRow>("avgDeaths", "D", "Average team deaths per game", "decimal", { better: "lower" }),
  column<TeamStatsRow>("avgAssists", "A", "Average team assists per game", "decimal"),
  column<TeamStatsRow>("avgGpm", "GPM", "Average team gold per minute per game", "decimal"),
  column<TeamStatsRow>("avgXpm", "XPM", "Average team experience per minute per game", "decimal"),
  column<TeamStatsRow>("avgLastHits", "LH", "Average team last hits per game", "decimal"),
  column<TeamStatsRow>("avgDenies", "DN", "Average team denies per game", "decimal"),
  column<TeamStatsRow>("avgDurationSeconds", "Duration", "Average game duration", "duration", { better: null }),
  column<TeamStatsRow>("avgDurationWinsSeconds", "In wins", "Average duration of won games", "duration", { better: null }),
  column<TeamStatsRow>("avgDurationLossesSeconds", "In losses", "Average duration of lost games", "duration", { better: null })
];

/**
 * A column of a view. `hide` drops it when the table is narrow, so the table never scrolls sideways: `"md"` columns go
 * first (table area under 860px), `"sm"` columns next (under 600px).
 */
export interface StatsViewColumn {
  hide?: "md" | "sm";
  key: string;
}

/** A named group of columns shown together; the name column always comes first and is not listed. */
export interface StatsView {
  columns: readonly StatsViewColumn[];
  id: string;
  label: string;
}

const always = (key: string): StatsViewColumn => ({ key });
const unlessMd = (key: string): StatsViewColumn => ({ hide: "md", key });
const unlessSm = (key: string): StatsViewColumn => ({ hide: "sm", key });

/**
 * The column groups of each tab. The tables have 18 to 31 columns, more than any screen shows without sideways
 * scrolling, so a view shows at most eight next to the name. Copy and CSV export still cover every column. The ids
 * must match `STATS_VIEW_IDS` in the URL state (checked by a unit test).
 */
export const STATS_VIEWS: Readonly<Record<StatsTableTab, readonly StatsView[]>> = {
  heroes: [
    {
      columns: [
        always("games"),
        unlessSm("wins"),
        unlessSm("losses"),
        always("winRate"),
        always("pickRate"),
        unlessMd("banRate"),
        always("contestRate"),
        unlessMd("kda")
      ],
      id: "overview",
      label: "Overview"
    },
    {
      columns: [
        always("games"),
        unlessMd("winRate"),
        unlessSm("radiantGames"),
        always("radiantWinRate"),
        unlessSm("direGames"),
        always("direWinRate")
      ],
      id: "sides",
      label: "Sides"
    },
    {
      columns: [always("games"), always("pickRate"), unlessSm("bans"), always("banRate"), always("contestRate")],
      id: "draft",
      label: "Draft"
    },
    {
      columns: [
        unlessSm("games"),
        always("avgKills"),
        always("avgDeaths"),
        always("avgAssists"),
        always("kda"),
        unlessSm("avgHeroDamage"),
        unlessMd("avgTowerDamage"),
        unlessMd("avgHealing")
      ],
      id: "combat",
      label: "Combat"
    },
    {
      columns: [
        unlessSm("games"),
        always("avgGpm"),
        always("avgXpm"),
        always("avgLastHits"),
        unlessMd("avgDenies"),
        unlessMd("avgLevel"),
        unlessSm("avgNetWorth")
      ],
      id: "farm",
      label: "Farm"
    }
  ],
  players: [
    {
      columns: [
        unlessSm("teamName"),
        always("games"),
        unlessMd("wins"),
        unlessMd("losses"),
        always("winRate"),
        always("mostPlayedPosition"),
        unlessSm("kda")
      ],
      id: "overview",
      label: "Overview"
    },
    {
      columns: [
        unlessSm("games"),
        always("avgKills"),
        always("avgDeaths"),
        always("avgAssists"),
        always("kda"),
        unlessSm("avgHeroDamage"),
        unlessMd("avgTowerDamage"),
        unlessMd("avgHealing")
      ],
      id: "combat",
      label: "Combat"
    },
    {
      columns: [
        unlessSm("games"),
        always("avgGpm"),
        always("avgXpm"),
        always("avgLastHits"),
        unlessMd("avgDenies"),
        unlessMd("avgLevel"),
        unlessSm("avgNetWorth")
      ],
      id: "farm",
      label: "Farm"
    }
  ],
  teams: [
    {
      columns: [
        unlessMd("tag"),
        always("games"),
        unlessSm("wins"),
        unlessSm("losses"),
        always("winRate"),
        unlessMd("series"),
        always("seriesWins"),
        always("seriesLosses")
      ],
      id: "overview",
      label: "Overview"
    },
    {
      columns: [
        unlessSm("games"),
        always("avgKills"),
        always("avgDeaths"),
        always("avgAssists"),
        always("avgGpm"),
        unlessSm("avgXpm"),
        unlessMd("avgLastHits"),
        unlessMd("avgDenies")
      ],
      id: "per-game",
      label: "Per game"
    },
    {
      columns: [
        always("games"),
        unlessSm("winRate"),
        always("avgDurationSeconds"),
        always("avgDurationWinsSeconds"),
        always("avgDurationLossesSeconds")
      ],
      id: "duration",
      label: "Duration"
    }
  ]
};

/** The view of a tab by id; an unknown id is the tab's first view. */
export function statsViewOf(tab: StatsTableTab, viewId: string): StatsView {
  const views = STATS_VIEWS[tab];
  return views.find((view) => view.id === viewId) ?? views[0];
}

/** The columns a view shows, in order: the name column, then the view's columns that the table has. */
export function statsViewColumns<Row>(
  columns: readonly StatsColumn<Row>[],
  view: StatsView
): Array<{ column: StatsColumn<Row>; hide?: "md" | "sm" }> {
  const byKey = new Map(columns.map((column) => [column.key as string, column]));
  const shown: Array<{ column: StatsColumn<Row>; hide?: "md" | "sm" }> = columns.length > 0 ? [{ column: columns[0] }] : [];

  for (const entry of view.columns) {
    const column = byKey.get(entry.key);

    if (column && column !== columns[0]) {
      shown.push(entry.hide ? { column, hide: entry.hide } : { column });
    }
  }

  return shown;
}

/** Columns whose rate is out of the games with a draft, not all games in scope (heroes only). */
export const DRAFT_RATE_KEYS: ReadonlySet<string> = new Set(["banRate", "contestRate"]);

export function cellValue<Row>(row: Row, column: StatsColumn<Row>): StatsCellValue {
  const value: unknown = row[column.key];

  const finiteNumber = typeof value === "number" && Number.isFinite(value);
  const nonEmptyText = typeof value === "string" && value.trim() !== "";
  return finiteNumber || nonEmptyText ? value : null;
}

/** Seconds as m:ss, rounded to the second (minutes keep counting past an hour). */
export function formatStatsDuration(seconds: number) {
  const total = Math.max(0, Math.round(seconds));
  return `${Math.floor(total / 60)}:${String(total % 60).padStart(2, "0")}`;
}

/** A value as the table shows it. `null` is an em dash, never 0. */
export function formatStatsValue(value: StatsCellValue, kind: StatsColumnKind) {
  if (value === null) {
    return EM_DASH;
  }

  if (typeof value === "string") {
    return value;
  }

  switch (kind) {
    case "count":
      return Math.round(value).toLocaleString("en-US");
    case "rate":
      return `${value.toFixed(2)}%`;
    case "decimal":
      return value.toLocaleString("en-US", { maximumFractionDigits: 2, minimumFractionDigits: 2 });
    case "duration":
      return formatStatsDuration(value);
    case "position":
    case "text":
      return String(value);
  }
}

export function isSmallSample(games: number | null) {
  return games === null || games < SMALL_SAMPLE_GAMES;
}

/**
 * Where each cell sits between the worst (0) and the best (1) value of its column, among the loaded rows with at least
 * five games. One record per row, keyed by column; `null` means no color: a small-sample row, a missing value, a
 * column that is never colored, or a column whose values are all equal.
 */
export function statsColorScale<Row extends { games: number | null }>(
  rows: readonly Row[],
  columns: readonly StatsColumn<Row>[]
): Array<Record<string, number | null>> {
  const ranges = new Map<string, { max: number; min: number }>();

  for (const col of columns) {
    if (!col.better) {
      continue;
    }

    let min = Infinity;
    let max = -Infinity;

    for (const row of rows) {
      const value = cellValue(row, col);

      if (!isSmallSample(row.games) && typeof value === "number") {
        min = Math.min(min, value);
        max = Math.max(max, value);
      }
    }

    if (max > min) {
      ranges.set(col.key, { max, min });
    }
  }

  return rows.map((row) => {
    const shades: Record<string, number | null> = {};

    for (const col of columns) {
      const range = ranges.get(col.key);
      const value = cellValue(row, col);

      if (!range || isSmallSample(row.games) || typeof value !== "number") {
        shades[col.key] = null;
        continue;
      }

      const position = (value - range.min) / (range.max - range.min);
      shades[col.key] = col.better === "lower" ? 1 - position : position;
    }

    return shades;
  });
}

// The good and bad of globals.css (--ops-green and --pb-ember), as the channels an rgba() takes.
const GREEN = "132, 189, 144";
const RED = "226, 72, 45";
const MAX_TINT_ALPHA = 0.4;

/**
 * The cell background for a scale position: red for the worst, clear in the middle, green for the best. `null` for no
 * color.
 */
export function statsTint(shade: number | null) {
  if (shade === null || !Number.isFinite(shade)) {
    return null;
  }

  const clamped = Math.min(1, Math.max(0, shade));
  const alpha = Math.round(Math.abs(clamped - 0.5) * 2 * MAX_TINT_ALPHA * 1000) / 1000;

  if (alpha === 0) {
    return null;
  }

  return `rgba(${clamped > 0.5 ? GREEN : RED}, ${alpha})`;
}

/** The export header of a column, with its unit. */
export function statsExportLabel<Row>(column: StatsColumn<Row>) {
  switch (column.kind) {
    case "rate":
      return `${column.title} (%)`;
    case "duration":
      return `${column.title} (s)`;
    default:
      return column.title;
  }
}

/** Text that a spreadsheet would run as a formula gets a leading apostrophe (names are chosen by users). */
function guardFormula(value: string) {
  return /^[=+\-@\t\r]/.test(value) ? `'${value}` : value;
}

function exportCell(value: StatsCellValue) {
  if (value === null) {
    return "";
  }

  return typeof value === "number" ? String(value) : guardFormula(value);
}

function csvField(value: string) {
  return /[",\r\n]/.test(value) ? `"${value.replace(/"/g, '""')}"` : value;
}

function tsvField(value: string) {
  return value.replace(/[\t\r\n]+/g, " ");
}

/**
 * The loaded rows as CSV (RFC 4180, CRLF line ends) or TSV (for the clipboard), with a header row. Numbers are raw (no
 * thousands separators, rates as 0–100, durations in seconds); a missing value is an empty cell.
 */
export function statsDelimited<Row>(
  rows: readonly Row[],
  columns: readonly StatsColumn<Row>[],
  format: "csv" | "tsv"
) {
  const field = format === "csv" ? csvField : tsvField;
  const separator = format === "csv" ? "," : "\t";
  const lines = [
    columns.map((col) => field(statsExportLabel(col))).join(separator),
    ...rows.map((row) => columns.map((col) => field(exportCell(cellValue(row, col)))).join(separator))
  ];

  return lines.join(format === "csv" ? "\r\n" : "\n");
}

/** For example `dotaops-hero-stats-2026-12-06.csv`. */
export function statsCsvFileName(tab: StatsTableTab, now: Date) {
  const noun = { heroes: "hero", players: "player", teams: "team" }[tab];
  return `dotaops-${noun}-stats-${now.toISOString().slice(0, 10)}.csv`;
}

/**
 * The scope a link from /stats carries to a hero, player or team page: the tournament, patch and time range of the
 * URL, so the page opens on the same games. The team, position, search and minimum-games filters, the sort and the
 * page stay on /stats.
 */
export function statsLinkScope(
  state: Pick<StatsUrlState, "from" | "patchId" | "to" | "tournamentId">
): StatsDetailScope {
  return { from: state.from, patchId: state.patchId, to: state.to, tournamentId: state.tournamentId };
}

/** The hero page of a Heroes row; `null` (plain text) for a hero without a valid slug. */
export function heroRowHref(row: Pick<HeroStatsRow, "slug">, scope: StatsDetailScope) {
  return heroPagePath(row.slug, scope);
}

/** The player and team pages of a Players row; each `null` (plain text) without a profile id or a team slug. */
export function playerRowHrefs(row: Pick<PlayerStatsRow, "profileId" | "teamSlug">, scope: StatsDetailScope) {
  return { player: playerPagePath(row.profileId, scope), team: teamPagePath(row.teamSlug, scope) };
}

/** The team page of a Teams row; `null` (plain text) for a team without a valid slug. */
export function teamRowHref(row: Pick<TeamStatsRow, "slug">, scope: StatsDetailScope) {
  return teamPagePath(row.slug, scope);
}

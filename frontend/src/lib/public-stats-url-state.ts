/**
 * URL state of /stats: tab, filters, sort and paging, so every view is a shareable link. Pure and without value
 * imports, so the server page, the client page and the unit tests read the URL the same way.
 *
 * - Times are UTC instants: `from` inclusive, `to` exclusive (analytics contract §15). A bare date (`2026-08-13`) in a
 *   hand-written link is read as midnight UTC.
 * - `page` in the URL counts from 1, for people; the API counts from 0. The state holds the API's 0-based page.
 * - Defaults (Heroes tab, sort by games descending, first page, 50 rows, the first column view) are left out of the
 *   URL. The column view only changes which columns are shown, never the request.
 */

export type StatsTab = "heroes" | "players" | "teams";
export type StatsSortDirection = "asc" | "desc";

export const STATS_TABS: readonly StatsTab[] = ["heroes", "players", "teams"];

/** The sort allowlists of the API (docs/public-analytics-api.md, sections 4 to 6). */
export const STATS_SORT_KEYS: Readonly<Record<StatsTab, readonly string[]>> = {
  heroes: [
    "name",
    "games",
    "wins",
    "losses",
    "winRate",
    "radiantGames",
    "radiantWinRate",
    "direGames",
    "direWinRate",
    "pickRate",
    "bans",
    "banRate",
    "contestRate",
    "avgKills",
    "avgDeaths",
    "avgAssists",
    "kda",
    "avgGpm",
    "avgXpm",
    "avgLastHits",
    "avgDenies",
    "avgLevel",
    "avgHeroDamage",
    "avgTowerDamage",
    "avgHealing",
    "avgNetWorth"
  ],
  players: [
    "name",
    "teamName",
    "games",
    "wins",
    "losses",
    "winRate",
    "mostPlayedPosition",
    "avgKills",
    "avgDeaths",
    "avgAssists",
    "kda",
    "avgGpm",
    "avgXpm",
    "avgLastHits",
    "avgDenies",
    "avgLevel",
    "avgHeroDamage",
    "avgTowerDamage",
    "avgHealing",
    "avgNetWorth"
  ],
  teams: [
    "name",
    "games",
    "wins",
    "losses",
    "winRate",
    "series",
    "seriesWins",
    "seriesLosses",
    "avgKills",
    "avgDeaths",
    "avgAssists",
    "avgGpm",
    "avgXpm",
    "avgLastHits",
    "avgDenies",
    "avgDurationSeconds",
    "avgDurationWinsSeconds",
    "avgDurationLossesSeconds"
  ]
};

/** The column views of each tab, first one the default (labels and columns in `STATS_VIEWS`, public-stats-table.ts). */
export const STATS_VIEW_IDS: Readonly<Record<StatsTab, readonly string[]>> = {
  heroes: ["overview", "sides", "draft", "combat", "farm"],
  players: ["overview", "combat", "farm"],
  teams: ["overview", "per-game", "duration"]
};

export function defaultStatsView(tab: StatsTab) {
  return STATS_VIEW_IDS[tab][0];
}

/** Sort keys that read best A to Z (or 1 to 5) first; every other key starts descending. */
const ASCENDING_FIRST_SORT_KEYS = new Set(["name", "teamName", "mostPlayedPosition"]);

export const DEFAULT_STATS_SORT = "games";
export const DEFAULT_STATS_DIRECTION: StatsSortDirection = "desc";
export const DEFAULT_STATS_PAGE_SIZE = 50;
export const MAX_STATS_PAGE_SIZE = 200;
export const STATS_PAGE_SIZES: readonly number[] = [25, 50, 100, 200];
export const MAX_STATS_QUERY_LENGTH = 60;
export const STATS_POSITIONS: readonly number[] = [1, 2, 3, 4, 5];

export interface StatsUrlState {
  direction: StatsSortDirection;
  /** UTC instant, inclusive. */
  from: string | null;
  /** `null`: the endpoint's default (0 for heroes, 1 otherwise). */
  minGames: number | null;
  /** 0-based, as the API takes it. */
  page: number;
  patchId: number | null;
  /** 1 to 5; always `null` on the Teams tab, which doesn't take it. */
  position: number | null;
  /** Trimmed name search, at most 60 characters; `""` for none. */
  q: string;
  size: number;
  sort: string;
  tab: StatsTab;
  teamId: string | null;
  /** UTC instant, exclusive. */
  to: string | null;
  tournamentId: string | null;
  /** The column view, one of `STATS_VIEW_IDS[tab]`. */
  view: string;
}

/** Filter fields that the filter bar changes. */
export type StatsFilterPatch = Partial<
  Pick<StatsUrlState, "from" | "minGames" | "patchId" | "position" | "q" | "teamId" | "to" | "tournamentId">
>;

export interface StatsSearchParamReader {
  get: (name: string) => string | null;
}

export const DEFAULT_STATS_STATE: StatsUrlState = {
  direction: DEFAULT_STATS_DIRECTION,
  from: null,
  minGames: null,
  page: 0,
  patchId: null,
  position: null,
  q: "",
  size: DEFAULT_STATS_PAGE_SIZE,
  sort: DEFAULT_STATS_SORT,
  tab: "heroes",
  teamId: null,
  to: null,
  tournamentId: null,
  view: STATS_VIEW_IDS.heroes[0]
};

const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const DATE_PATTERN = /^\d{4}-\d{2}-\d{2}$/;
const INSTANT_PATTERN = /^\d{4}-\d{2}-\d{2}T\d{2}:\d{2}(:\d{2}(\.\d{1,9})?)?(Z|[+-]\d{2}:\d{2})$/i;
const DIGITS_PATTERN = /^\d{1,9}$/;
const DAY_MS = 86_400_000;

function clean(value: string | null | undefined) {
  return value?.trim() ?? "";
}

function uuidOrNull(value: string | null) {
  const text = clean(value);
  return UUID_PATTERN.test(text) ? text.toLowerCase() : null;
}

function wholeNumberOrNull(value: string | null, min: number, max: number) {
  const text = clean(value);

  if (!DIGITS_PATTERN.test(text)) {
    return null;
  }

  const parsed = Number(text);
  return parsed >= min && parsed <= max ? parsed : null;
}

/** An instant as `2026-08-13T00:00:00Z`: UTC, seconds always, milliseconds only when there are any. */
export function canonicalInstant(date: Date) {
  const iso = date.toISOString();
  return iso.endsWith(".000Z") ? `${iso.slice(0, -5)}Z` : iso;
}

/** A URL time: an ISO instant with `Z` or an offset, or a bare date read as midnight UTC. Anything else is `null`. */
export function parseStatsInstant(value: string | null) {
  const text = clean(value);

  if (!DATE_PATTERN.test(text) && !INSTANT_PATTERN.test(text)) {
    return null;
  }

  const parsed = new Date(DATE_PATTERN.test(text) ? `${text}T00:00:00Z` : text);
  return Number.isNaN(parsed.getTime()) ? null : canonicalInstant(parsed);
}

export function statsTabFrom(value: string | null): StatsTab {
  const text = clean(value).toLowerCase();
  return (STATS_TABS as readonly string[]).includes(text) ? (text as StatsTab) : "heroes";
}

export function isStatsSortKey(tab: StatsTab, key: string) {
  return STATS_SORT_KEYS[tab].includes(key);
}

/** The direction a column starts in when it is first clicked. */
export function defaultDirectionFor(sortKey: string): StatsSortDirection {
  return ASCENDING_FIRST_SORT_KEYS.has(sortKey) ? "asc" : "desc";
}

/** Whether the tab's endpoint takes the position filter (the Teams endpoint answers 400 to it). */
export function tabTakesPosition(tab: StatsTab) {
  return tab !== "teams";
}

/** Reads the URL. Unknown or malformed values fall back to their default instead of failing the page. */
export function parseStatsUrl(params: StatsSearchParamReader): StatsUrlState {
  const tab = statsTabFrom(params.get("tab"));
  const sortParam = clean(params.get("sort"));
  const sort = isStatsSortKey(tab, sortParam) ? sortParam : DEFAULT_STATS_SORT;
  const directionParam = clean(params.get("direction")).toLowerCase();
  const pageParam = wholeNumberOrNull(params.get("page"), 1, 1_000_000);
  const viewParam = clean(params.get("view")).toLowerCase();

  return {
    direction: directionParam === "asc" || directionParam === "desc" ? directionParam : DEFAULT_STATS_DIRECTION,
    from: parseStatsInstant(params.get("from")),
    minGames: wholeNumberOrNull(params.get("minGames"), 0, 1_000_000),
    page: pageParam === null ? 0 : pageParam - 1,
    patchId: wholeNumberOrNull(params.get("patchId"), 0, 1_000_000_000),
    position: tabTakesPosition(tab) ? wholeNumberOrNull(params.get("position"), 1, 5) : null,
    q: clean(params.get("q")).slice(0, MAX_STATS_QUERY_LENGTH),
    size: wholeNumberOrNull(params.get("size"), 1, MAX_STATS_PAGE_SIZE) ?? DEFAULT_STATS_PAGE_SIZE,
    sort,
    tab,
    teamId: uuidOrNull(params.get("teamId")),
    to: parseStatsInstant(params.get("to")),
    tournamentId: uuidOrNull(params.get("tournamentId")),
    view: STATS_VIEW_IDS[tab].includes(viewParam) ? viewParam : defaultStatsView(tab)
  };
}

function setFilterParams(params: URLSearchParams, state: StatsUrlState) {
  if (state.tournamentId) {
    params.set("tournamentId", state.tournamentId);
  }
  if (state.from) {
    params.set("from", state.from);
  }
  if (state.to) {
    params.set("to", state.to);
  }
  if (state.patchId !== null) {
    params.set("patchId", String(state.patchId));
  }
  if (state.teamId) {
    params.set("teamId", state.teamId);
  }
  if (state.position !== null && tabTakesPosition(state.tab)) {
    params.set("position", String(state.position));
  }
  if (state.minGames !== null) {
    params.set("minGames", String(state.minGames));
  }
  if (state.q) {
    params.set("q", state.q);
  }
}

/** The canonical query string of a view for the address bar. Defaults are left out. */
export function statsUrlQuery(state: StatsUrlState) {
  const params = new URLSearchParams();

  if (state.tab !== DEFAULT_STATS_STATE.tab) {
    params.set("tab", state.tab);
  }
  if (state.view !== defaultStatsView(state.tab) && STATS_VIEW_IDS[state.tab].includes(state.view)) {
    params.set("view", state.view);
  }
  setFilterParams(params, state);
  if (state.sort !== DEFAULT_STATS_SORT || state.direction !== DEFAULT_STATS_DIRECTION) {
    params.set("sort", state.sort);
    params.set("direction", state.direction);
  }
  if (state.page > 0) {
    params.set("page", String(state.page + 1));
  }
  if (state.size !== DEFAULT_STATS_PAGE_SIZE) {
    params.set("size", String(state.size));
  }

  return params.toString();
}

/** The endpoint path with its query (relative to the API base URL), for example `/public/stats/heroes?...`. */
export function statsApiPath(state: StatsUrlState) {
  const params = new URLSearchParams();

  setFilterParams(params, state);
  params.set("sort", state.sort);
  params.set("direction", state.direction);
  params.set("page", String(state.page));
  params.set("size", String(state.size));

  return `/public/stats/${state.tab}?${params.toString()}`;
}

/** `from` must be before `to` (the API answers 400 otherwise, also when they are equal). */
export function isValidStatsRange(state: Pick<StatsUrlState, "from" | "to">) {
  return !state.from || !state.to || new Date(state.from).getTime() < new Date(state.to).getTime();
}

export function hasActiveStatsFilters(state: StatsUrlState) {
  return Boolean(
    state.tournamentId ||
      state.from ||
      state.to ||
      state.patchId !== null ||
      state.teamId ||
      state.position !== null ||
      state.minGames !== null ||
      state.q
  );
}

/** A filter change: the view goes back to the first page. */
export function withStatsFilters(state: StatsUrlState, patch: StatsFilterPatch): StatsUrlState {
  const next = { ...state, ...patch, page: 0 };

  return {
    ...next,
    position: tabTakesPosition(next.tab) ? next.position : null,
    q: clean(next.q).slice(0, MAX_STATS_QUERY_LENGTH)
  };
}

/** Clears every filter, the sort and the page; keeps the tab, the column view and the page size. */
export function withoutStatsFilters(state: StatsUrlState): StatsUrlState {
  return { ...DEFAULT_STATS_STATE, size: state.size, tab: state.tab, view: state.view };
}

/**
 * Another tab keeps the filters it takes. The sort and the column view go back to the default, because the tabs have
 * different columns, and the page to the first.
 */
export function withStatsTab(state: StatsUrlState, tab: StatsTab): StatsUrlState {
  return {
    ...state,
    direction: DEFAULT_STATS_DIRECTION,
    page: 0,
    position: tabTakesPosition(tab) ? state.position : null,
    sort: DEFAULT_STATS_SORT,
    tab,
    view: defaultStatsView(tab)
  };
}

/** Another column view: the same rows, sort and page. An unknown view changes nothing. */
export function withStatsView(state: StatsUrlState, view: string): StatsUrlState {
  return STATS_VIEW_IDS[state.tab].includes(view) ? { ...state, view } : state;
}

/** A click on a column header: the same column flips its direction, another column starts in its own direction. */
export function withStatsSort(state: StatsUrlState, sortKey: string): StatsUrlState {
  if (!isStatsSortKey(state.tab, sortKey)) {
    return state;
  }

  const direction =
    state.sort === sortKey
      ? state.direction === "asc"
        ? "desc"
        : "asc"
      : defaultDirectionFor(sortKey);

  return { ...state, direction, page: 0, sort: sortKey };
}

export function withStatsPage(state: StatsUrlState, page: number): StatsUrlState {
  return { ...state, page: Math.max(0, Math.floor(page)) };
}

export function withStatsPageSize(state: StatsUrlState, size: number): StatsUrlState {
  const valid = Number.isInteger(size) && size >= 1 && size <= MAX_STATS_PAGE_SIZE;
  return valid ? { ...state, page: 0, size } : state;
}

/** A UTC instant as the `yyyy-mm-dd` of a date input. `to` is exclusive, so it shows the day before. */
export function statsDateInputValue(instant: string | null, edge: "from" | "to") {
  if (!instant) {
    return "";
  }

  const time = new Date(instant).getTime();

  if (Number.isNaN(time)) {
    return "";
  }

  return new Date(edge === "to" ? time - 1 : time).toISOString().slice(0, 10);
}

/** A date input's `yyyy-mm-dd` as a UTC instant: `from` at the start of that day, `to` at the start of the next. */
export function statsInstantOfDateInput(value: string, edge: "from" | "to") {
  if (!DATE_PATTERN.test(value)) {
    return null;
  }

  const start = new Date(`${value}T00:00:00Z`).getTime();

  if (Number.isNaN(start)) {
    return null;
  }

  return canonicalInstant(new Date(edge === "to" ? start + DAY_MS : start));
}

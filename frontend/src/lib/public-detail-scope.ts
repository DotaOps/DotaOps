import { isProfileId, isStatsSlug, statsDetailQuery } from "./public-stats-paths.ts";
import { isValidStatsRange, parseStatsInstant, statsDateInputValue } from "./public-stats-url-state.ts";

/**
 * URL state of the hero, player and team pages: the scope (tournament, patch, time range, as on /stats) and the page of
 * the games list. Pure, with only `.ts`-suffixed value imports, so the server page, the client page and the unit tests
 * read the URL the same way.
 *
 * - `from` and `to` are UTC instants (`from` inclusive, `to` exclusive). A range whose start is not before its end is
 *   dropped as a whole (the API would answer 400, and the page would look missing), and the page says so.
 * - `page` in the URL counts from 1 and is left out on the first page; the state holds the API's 0-based page.
 * - Anything else in the URL (a /stats sort, a team filter) is not part of a detail page and is dropped.
 */

export type DetailKind = "hero" | "player" | "team";

/** The scope filters of a detail page, in the canonical form of the /stats URL. */
export interface DetailScope {
  from: string | null;
  patchId: number | null;
  to: string | null;
  tournamentId: string | null;
}

export interface DetailUrlState extends DetailScope {
  /** The games list's page, 0-based. */
  page: number;
  /** The URL had a time range whose start was not before its end; it was dropped. */
  rangeDropped: boolean;
}

export interface DetailSearchParamReader {
  get: (name: string) => string | null;
}

/** Games a page of the list; the games endpoint's own default (§11). */
export const DETAIL_GAMES_PAGE_SIZE = 25;

export const EMPTY_DETAIL_SCOPE: DetailScope = { from: null, patchId: null, to: null, tournamentId: null };

const DIGITS_PATTERN = /^\d{1,9}$/;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;

function clean(value: string | null | undefined) {
  return value?.trim() ?? "";
}

function wholeNumberOrNull(value: string | null, min: number, max: number) {
  const text = clean(value);

  if (!DIGITS_PATTERN.test(text)) {
    return null;
  }

  const parsed = Number(text);
  return parsed >= min && parsed <= max ? parsed : null;
}

/** Reads the URL; malformed values are dropped instead of failing the page. */
export function parseDetailUrl(params: DetailSearchParamReader): DetailUrlState {
  const tournamentId = clean(params.get("tournamentId"));
  const from = parseStatsInstant(params.get("from"));
  const to = parseStatsInstant(params.get("to"));
  const rangeIsValid = isValidStatsRange({ from, to });
  const page = wholeNumberOrNull(params.get("page"), 1, 1_000_000);

  return {
    from: rangeIsValid ? from : null,
    page: page === null ? 0 : page - 1,
    patchId: wholeNumberOrNull(params.get("patchId"), 0, 1_000_000_000),
    rangeDropped: !rangeIsValid,
    to: rangeIsValid ? to : null,
    tournamentId: UUID_PATTERN.test(tournamentId) ? tournamentId.toLowerCase() : null
  };
}

export function detailScopeOf(state: DetailScope): DetailScope {
  return { from: state.from, patchId: state.patchId, to: state.to, tournamentId: state.tournamentId };
}

export function hasDetailScope(scope: DetailScope) {
  return Boolean(scope.tournamentId || scope.from || scope.to || scope.patchId !== null);
}

/** The scope as a query string without `?` (`tournamentId=…&patchId=…&from=…&to=…`), the cache key of a load. */
export function detailScopeQuery(scope: DetailScope) {
  return statsDetailQuery(scope).replace(/^\?/, "");
}

/** The canonical query string of the address bar, without `?`: the scope, then the games page from the second on. */
export function detailUrlQuery(state: DetailUrlState) {
  const params = new URLSearchParams(detailScopeQuery(state));

  if (state.page > 0) {
    params.set("page", String(state.page + 1));
  }

  return params.toString();
}

/** A scope change: the games list goes back to its first page. */
export function withDetailScope(state: DetailUrlState, patch: Partial<DetailScope>): DetailUrlState {
  return { ...state, ...patch, page: 0, rangeDropped: false };
}

/** Every public game: no tournament, patch or time range. */
export function withoutDetailScope(state: DetailUrlState): DetailUrlState {
  return { ...state, ...EMPTY_DETAIL_SCOPE, page: 0, rangeDropped: false };
}

export function withDetailPage(state: DetailUrlState, page: number): DetailUrlState {
  return { ...state, page: Math.max(0, Math.floor(page)) };
}

/** The endpoint of a hero page with its scope, relative to the API base URL. */
export function heroDetailApiPath(slug: string, scope: DetailScope) {
  return `/public/stats/heroes/${encodeURIComponent(slug)}${statsDetailQuery(scope)}`;
}

export function playerDetailApiPath(profileId: string, scope: DetailScope) {
  return `/public/stats/players/${encodeURIComponent(profileId.toLowerCase())}${statsDetailQuery(scope)}`;
}

export function teamDetailApiPath(slug: string, scope: DetailScope) {
  return `/public/stats/teams/${encodeURIComponent(slug)}${statsDetailQuery(scope)}`;
}

/** Whether a route key can have a page at all (the API answers 400 otherwise, which the page treats as missing). */
export function isDetailKey(kind: DetailKind, key: string) {
  return kind === "player" ? isProfileId(key) : isStatsSlug(key);
}

/** The entity filter of the games list: the hero's uuid, the player's profile id or the team's id. */
export type DetailGamesFilter = { heroId: string } | { profileId: string } | { teamId: string };

/** One page of the entity's games in the scope, newest first (`GET /api/public/games`, §11). */
export function detailGamesApiPath(filter: DetailGamesFilter, scope: DetailScope, page: number, size = DETAIL_GAMES_PAGE_SIZE) {
  const params = new URLSearchParams();

  for (const [name, value] of Object.entries(filter)) {
    params.set(name, String(value).toLowerCase());
  }

  if (scope.tournamentId) {
    params.set("tournamentId", scope.tournamentId);
  }
  if (scope.from) {
    params.set("from", scope.from);
  }
  if (scope.to) {
    params.set("to", scope.to);
  }
  if (scope.patchId !== null) {
    params.set("patchId", String(scope.patchId));
  }

  params.set("page", String(Math.max(0, Math.floor(page))));
  params.set("size", String(size));

  return `/public/games?${params.toString()}`;
}

/**
 * The time range in words, as days in UTC (`to` is exclusive, so the last day shown is the one before it):
 * `2026-03-01 to 2026-11-29`, `from 2026-03-01`, `until 2026-11-29`; `null` without a range.
 */
export function detailRangeText(scope: Pick<DetailScope, "from" | "to">) {
  const from = statsDateInputValue(scope.from, "from");
  const to = statsDateInputValue(scope.to, "to");

  if (from && to) {
    return from === to ? from : `${from} to ${to}`;
  }

  if (from) {
    return `from ${from}`;
  }

  return to ? `until ${to}` : null;
}

/** The /stats table of the page's kind with the same scope, for the "back to the table" link. */
export function statsTablePath(kind: DetailKind, scope: DetailScope) {
  const params = new URLSearchParams();

  if (kind !== "hero") {
    params.set("tab", kind === "player" ? "players" : "teams");
  }
  if (scope.tournamentId) {
    params.set("tournamentId", scope.tournamentId);
  }
  if (scope.from) {
    params.set("from", scope.from);
  }
  if (scope.to) {
    params.set("to", scope.to);
  }
  if (scope.patchId !== null) {
    params.set("patchId", String(scope.patchId));
  }

  const query = params.toString();
  return query ? `/stats?${query}` : "/stats";
}

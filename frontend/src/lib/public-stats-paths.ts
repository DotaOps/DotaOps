/**
 * Addresses of the public hero, player and team pages (docs/reference/public-analytics-api.md §15). A link from a /stats table
 * carries the table's scope (tournament, patch, time range), so the page opens on the same games; links from a game
 * page carry none. Pure, so it is unit-tested directly.
 */

/** The scope filters a detail page takes: the game filters of the stats tables, as they are in the /stats URL. */
export interface StatsDetailScope {
  from?: string | null;
  patchId?: number | string | null;
  to?: string | null;
  tournamentId?: string | null;
}

const SLUG_PATTERN = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;
const UUID_PATTERN = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i;
const MAX_SLUG_LENGTH = 80;

/** A hero or team slug the API accepts (`400` otherwise). */
export function isStatsSlug(value: string | null | undefined): value is string {
  return typeof value === "string" && value.length <= MAX_SLUG_LENGTH && SLUG_PATTERN.test(value);
}

export function isProfileId(value: string | null | undefined): value is string {
  return typeof value === "string" && UUID_PATTERN.test(value);
}

/** `?tournamentId=…&patchId=…&from=…&to=…` in that order, empty values left out; `""` when there is nothing. */
export function statsDetailQuery(scope?: StatsDetailScope | null) {
  if (!scope) {
    return "";
  }

  const params = new URLSearchParams();
  const entries: [string, number | string | null | undefined][] = [
    ["tournamentId", scope.tournamentId],
    ["patchId", scope.patchId],
    ["from", scope.from],
    ["to", scope.to]
  ];

  for (const [name, value] of entries) {
    if (value !== null && value !== undefined && value !== "") {
      params.set(name, String(value));
    }
  }

  const query = params.toString();
  return query ? `?${query}` : "";
}

/** `/stats/heroes/anti-mage`; `null` for a hero without a valid slug, which has no page. */
export function heroPagePath(slug: string | null | undefined, scope?: StatsDetailScope | null) {
  return isStatsSlug(slug) ? `/stats/heroes/${slug}${statsDetailQuery(scope)}` : null;
}

/** `/stats/players/<profile id>`; `null` without a valid profile id (an unlinked player has no page). */
export function playerPagePath(profileId: string | null | undefined, scope?: StatsDetailScope | null) {
  return isProfileId(profileId) ? `/stats/players/${profileId.toLowerCase()}${statsDetailQuery(scope)}` : null;
}

/** `/stats/teams/team-falcons`; `null` for a team without a valid slug. */
export function teamPagePath(slug: string | null | undefined, scope?: StatsDetailScope | null) {
  return isStatsSlug(slug) ? `/stats/teams/${slug}${statsDetailQuery(scope)}` : null;
}

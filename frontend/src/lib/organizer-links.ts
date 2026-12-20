import type { OrganizerTournamentStatus, TournamentStaffRole } from "./organizer-tournament-data";

export type DetailTab = "registrations" | "bracket" | "matches" | "analytics" | "settings";
export const NEW_TOURNAMENT_HREF = "/organizator?new=1";

/** Preserve old dashboard links and bookmarks when a section is renamed. */
export function tabFromParam(value?: string | null): DetailTab | null {
  switch (value) {
    case "overview":
    case "registrations":
      return "registrations";
    case "groups":
    case "bracket":
      return "bracket";
    case "import":
    case "match-controls":
    case "matches":
      return "matches";
    case "staff":
    case "settings":
      return "settings";
    case "analytics":
      return "analytics";
    default:
      return null;
  }
}

export function defaultOrganizerTab(status: OrganizerTournamentStatus, role: TournamentStaffRole): DetailTab {
  if (role === "analyst") return "analytics";
  if (role === "referee" || status === "live") return "matches";
  if (status === "finished" || status === "archived") return "bracket";
  return "registrations";
}

export function organizerHref(tournament: { id?: string | null; slug?: string | null }, tab?: DetailTab, matchId?: string) {
  const params = new URLSearchParams();
  if (tournament.id) params.set("tournamentId", tournament.id);
  if (tournament.slug) params.set("slug", tournament.slug);
  if (!params.size) return "/organizator";
  if (tab) params.set("view", tab);
  if (tab === "matches" && matchId) params.set("matchId", matchId);
  return `/organizator?${params}`;
}

type TournamentQuery = Partial<Record<"stage" | "view" | "filter", string | null>>;

/** Change just the selected controls, preserving the tournament ID, slug and any fragment. */
export function tournamentViewUrl(href: string, changes: TournamentQuery) {
  const url = new URL(href);
  for (const [key, value] of Object.entries(changes)) {
    if (value) url.searchParams.set(key, value);
    else url.searchParams.delete(key);
  }
  return url;
}

export function replaceTournamentView(changes: TournamentQuery) {
  window.history.replaceState(null, "", tournamentViewUrl(window.location.href, changes));
}

export function publicTournamentHref(slug: string, view?: string | null, stage?: string | null) {
  const path = `/turnirji/${encodeURIComponent(slug)}`;
  if (view === "registrations") return path + "?view=teams";
  if (view === "settings" || !view) return path;
  const params = new URLSearchParams({ view });
  if (view === "bracket" && stage) params.set("stage", stage);
  return path + "?" + params;
}

/** Keep the bracket in context. Otherwise let the fresh organizer record select the current phase. */
export function manageTournamentHref(id: string, slug: string, view: string | null, stage?: string | null) {
  const tab = view === "bracket" || view === "standings" ? "bracket" : undefined;
  const href = organizerHref({ id, slug }, tab);
  return tab && stage ? href + "&stage=" + encodeURIComponent(stage) : href;
}

/** An ID is authoritative even when a bookmarked slug has since been reused. */
export async function resolveOrganizerTournament<T extends { slug: string }>(
  id: string | null,
  slug: string | null,
  getById: (id: string) => Promise<T>,
  list: () => Promise<T[]>
) {
  if (id) {
    if (!/^[\da-f]{8}-[\da-f]{4}-[\da-f]{4}-[\da-f]{4}-[\da-f]{12}$/i.test(id)) return null;
    return getById(id);
  }
  if (!slug) return null;
  return (await list()).find((item) => item.slug === slug) ?? null;
}

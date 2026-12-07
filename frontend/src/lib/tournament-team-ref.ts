/** The parts of a tournament team that the matches and bracket show besides its name: its logo and its stats page. */
export interface TournamentTeamVisual {
  logoUrl: string | null;
  slug: string | null;
}

function nonEmptyText(value: unknown) {
  return typeof value === "string" && value.trim().length > 0 ? value.trim() : null;
}

/** Reads `logoUrl` and `slug` from a team in a public or organizer match or bracket response; missing parts are `null`. */
export function tournamentTeamVisual(team: unknown): TournamentTeamVisual {
  if (!team || typeof team !== "object" || Array.isArray(team)) {
    return { logoUrl: null, slug: null };
  }

  const record = team as Record<string, unknown>;

  return {
    logoUrl: nonEmptyText(record.logoUrl ?? record.logo_url),
    slug: nonEmptyText(record.slug)
  };
}

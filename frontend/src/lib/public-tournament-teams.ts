/*
 * The teams of a public tournament with their roster snapshots (38. Javne strani): the `teams` of
 * `GET /api/public/tournaments/{idOrSlug}` and `GET /api/public/tournaments/{id}/teams`. A disbanded team comes
 * without a slug and gets no link; a player without an account comes without a profile id. Pure, so it is unit-tested
 * directly.
 */

export interface PublicRosterMember {
  name: string;
  /** The player page's profile id; `null` for a player without an account. */
  profileId: string | null;
  role: string | null;
  starter: boolean;
}

export interface PublicTournamentTeam {
  id: string;
  logoUrl: string | null;
  name: string;
  roster: PublicRosterMember[];
  seedNumber: number | null;
  /** The team page's slug; `null` for a disbanded team. */
  slug: string | null;
  tag: string | null;
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}

function text(value: unknown) {
  return typeof value === "string" && value.trim() ? value.trim() : null;
}

function mapRosterMember(value: unknown): PublicRosterMember | null {
  if (!isRecord(value)) {
    return null;
  }

  const name = text(value.name);
  if (!name) {
    return null;
  }

  return {
    name,
    profileId: text(value.profileId),
    role: text(value.role),
    starter: value.starter !== false
  };
}

function mapTeam(value: unknown): PublicTournamentTeam | null {
  if (!isRecord(value)) {
    return null;
  }

  const id = text(value.id);
  const name = text(value.name);
  if (!id || !name) {
    return null;
  }

  const seed = value.seedNumber;

  return {
    id,
    logoUrl: text(value.logoUrl),
    name,
    roster: Array.isArray(value.roster)
      ? value.roster.map(mapRosterMember).filter((member): member is PublicRosterMember => member !== null)
      : [],
    seedNumber: typeof seed === "number" && Number.isInteger(seed) && seed > 0 ? seed : null,
    slug: text(value.slug),
    tag: text(value.tag)
  };
}

/** The teams in the order the API gives them (by seed); malformed entries are left out. */
export function mapPublicTournamentTeams(value: unknown): PublicTournamentTeam[] {
  return Array.isArray(value)
    ? value.map(mapTeam).filter((team): team is PublicTournamentTeam => team !== null)
    : [];
}

/** Team id (lower case) to the team page's slug, for views that only carry the team id, such as the standings. */
export function teamSlugsById(teams: readonly PublicTournamentTeam[]): Map<string, string | null> {
  return new Map(teams.map((team) => [team.id.toLowerCase(), team.slug]));
}

const ROLE_LABELS: Record<string, string> = {
  carry: "Carry",
  coach: "Coach",
  mid: "Mid",
  offlane: "Offlane",
  hard_support: "Hard support",
  roamer: "Roamer",
  substitute: "Substitute",
  support: "Support"
};

/** `"Offlane"`; an unknown role is title-cased, no role is `null`. */
export function rosterRoleLabel(role: string | null) {
  if (!role) {
    return null;
  }

  const known = ROLE_LABELS[role];
  if (known) {
    return known;
  }

  const spaced = role.replace(/[_-]+/g, " ").trim();
  return spaced ? spaced.charAt(0).toUpperCase() + spaced.slice(1) : null;
}

/** Letters and digits only, lower case: "OG", "og" and "O.G." compare equal. */
function comparable(value: string) {
  return value.toLocaleLowerCase("en").replace(/[^\p{L}\p{N}]+/gu, "");
}

/**
 * The line under a team card's name: the tag when it says something the name does not (so no "OG / OG"), then the
 * seed. `null` when there is nothing to add.
 */
export function teamCardSubtitle(team: Pick<PublicTournamentTeam, "name" | "seedNumber" | "tag">) {
  const tag = team.tag && comparable(team.tag) !== comparable(team.name) ? team.tag : null;
  const parts = [tag, team.seedNumber ? `Seed ${team.seedNumber}` : null].filter(Boolean);

  return parts.length > 0 ? parts.join(" · ") : null;
}

/** The role badge of a roster row, or `null`; on the bench "Substitute" is left out, the Bench label already says it. */
export function rosterBadge(member: Pick<PublicRosterMember, "role" | "starter">) {
  if (!member.starter && member.role === "substitute") {
    return null;
  }

  return rosterRoleLabel(member.role);
}

/** The starters, then the rest; each list keeps the API's order (starters first, by role and name). */
export function splitRoster(roster: readonly PublicRosterMember[]) {
  return {
    bench: roster.filter((member) => !member.starter),
    starters: roster.filter((member) => member.starter)
  };
}

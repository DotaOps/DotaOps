import { ApiRequestError, getApi } from "@/lib/api";
import { mapPublicTournamentGroups, type PublicTournamentGroup } from "@/lib/tournament-group-data";
import { mapPublicTournamentMatches, type TournamentMatch } from "@/lib/tournament-match-data";
import { mapPublicTournamentTeams, type PublicTournamentTeam } from "@/lib/public-tournament-teams";
import type { Tournament, TournamentStatus } from "@/lib/types";

/*
 * The public tournament list and detail (#154): `GET /api/public/tournaments` and
 * `GET /api/public/tournaments/{idOrSlug}`. The detail embeds the groups and the schedule; the standings and the
 * bracket come from the same family through tournament-group-data and tournament-bracket-data
 * (docs/api/tournament-match-api.md).
 */

interface BackendTournamentDto {
  id?: string | null;
  slug?: string | null;
  title?: string | null;
  status?: string | null;
  format?: string | null;
  teamSize?: number | null;
  settings?: {
    checkInEnabled?: boolean | null;
    teamSize?: number | null;
  } | null;
  organizer?: string | null;
  organizerNickname?: string | null;
  description?: string | null;
  imageUrl?: string | null;
  rules?: string | null;
  prizePool?: string | null;
  maxTeams?: number | null;
  registrationsCount?: number | null;
  startsAt?: string | null;
  endsAt?: string | null;
  registrationOpensAt?: string | null;
  registrationClosesAt?: string | null;
  checkInOpensAt?: string | null;
  checkInClosesAt?: string | null;
  timezone?: string | null;
  publicVisible?: boolean | null;
  publishedAt?: string | null;
  createdAt?: string | null;
  updatedAt?: string | null;
}

const validStatuses: TournamentStatus[] = [
  "draft",
  "registration",
  "published",
  "live",
  "finished",
  "archived"
];

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function normalizeStatus(status?: string | null): TournamentStatus {
  if (!validStatuses.includes(status as TournamentStatus)) {
    throw new Error("Tournament API returned an unsupported tournament status.");
  }

  return status as TournamentStatus;
}

function normalizeTeamSize(value?: number | null) {
  return value === 1 || value === 3 || value === 5 ? value : null;
}

function mapTournamentDto(value: BackendTournamentDto): Tournament {
  if (!value.id || !value.slug || !value.title) {
    throw new Error("Tournament API returned an incomplete tournament record.");
  }

  return {
    description: value.description ?? "No tournament description available.",
    checkInClosesAt: value.checkInClosesAt ?? null,
    checkInEnabled: value.settings?.checkInEnabled ?? false,
    checkInOpensAt: value.checkInOpensAt ?? null,
    endsAt: value.endsAt ?? null,
    format: value.format ?? "Format unavailable",
    teamSize: normalizeTeamSize(value.teamSize ?? value.settings?.teamSize),
    id: value.id,
    imageUrl: value.imageUrl ?? null,
    organizer: value.organizerNickname ?? value.organizer ?? "Organizer unavailable",
    prizePool: value.prizePool ?? "Not announced",
    publicVisible: value.publicVisible ?? null,
    registrationClosesAt: value.registrationClosesAt ?? null,
    registrationOpensAt: value.registrationOpensAt ?? null,
    registrationsCount: value.registrationsCount ?? 0,
    slug: value.slug,
    startsAt: value.startsAt ?? null,
    status: normalizeStatus(value.status),
    teamsCount: value.maxTeams ?? 0,
    title: value.title ?? "Untitled Tournament",
    updatedAt: value.updatedAt ?? null
  };
}

function safeMapTournamentList(value: unknown): Tournament[] {
  const items =
    Array.isArray(value)
      ? value
      : isRecord(value) && Array.isArray(value.content)
        ? value.content
        : isRecord(value) && Array.isArray(value.items)
          ? value.items
          : null;

  if (!items) {
    throw new Error("Tournament API returned an unexpected list payload shape.");
  }

  const invalidItems = items.filter((item) => !isRecord(item));

  if (invalidItems.length > 0) {
    throw new Error("Tournament API returned invalid list items.");
  }

  return items.map((item) => mapTournamentDto(item as BackendTournamentDto));
}

function safeMapTournament(value: unknown): Tournament | null {
  if (!value) {
    return null;
  }

  if (!isRecord(value)) {
    throw new Error("Tournament API returned an unexpected detail payload shape.");
  }

  return mapTournamentDto(value as BackendTournamentDto);
}

/** The API's largest page; the list follows `hasNext` so every public tournament is shown, not only the first page. */
const TOURNAMENT_PAGE_SIZE = 100;
const MAX_TOURNAMENT_PAGES = 20;

export async function getPublicTournaments(): Promise<Tournament[]> {
  const tournaments: Tournament[] = [];

  for (let page = 0; page < MAX_TOURNAMENT_PAGES; page += 1) {
    const payload = await getApi<unknown>(`/public/tournaments?page=${page}&size=${TOURNAMENT_PAGE_SIZE}`);
    tournaments.push(...safeMapTournamentList(payload));

    const meta = isRecord(payload) && isRecord(payload.page) ? payload.page : null;

    if (!meta || meta.hasNext !== true) {
      break;
    }
  }

  return tournaments;
}

/** A public tournament with the groups and the schedule its detail embeds. */
export interface PublicTournamentPage {
  groups: PublicTournamentGroup[];
  matches: TournamentMatch[];
  /** The approved teams with their roster snapshots (38. Javne strani). */
  teams: PublicTournamentTeam[];
  tournament: Tournament;
}

/**
 * The tournament page's data from one request: the detail embeds the groups with their teams and the schedule, so the
 * page does not ask for them again (#168). `null` when the tournament is not public.
 */
export async function getPublicTournamentPageBySlug(slug: string): Promise<PublicTournamentPage | null> {
  try {
    const payload = await getApi<unknown>(`/public/tournaments/${encodeURIComponent(slug)}`);
    const tournament = safeMapTournament(payload);

    if (!tournament || !isRecord(payload)) {
      return null;
    }

    return {
      groups: mapPublicTournamentGroups(payload.groups ?? []),
      matches: mapPublicTournamentMatches(payload.matches ?? []),
      teams: mapPublicTournamentTeams(payload.teams ?? []),
      tournament
    };
  } catch (error) {
    if (error instanceof ApiRequestError && error.status === 404) {
      return null;
    }

    throw error;
  }
}

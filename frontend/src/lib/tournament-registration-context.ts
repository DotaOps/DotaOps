import type { CurrentUserProfile } from "@/lib/auth";
import { canManageOrganizerTournament, listOrganizerTournaments } from "@/lib/organizer-tournament-data";
import { isOrganizerRole } from "@/lib/route-access";
import { loadTeamManagementData, type TeamManagementViewModel } from "@/lib/team-data";
import { listTeamTournamentRegistrations, type TournamentRegistration } from "@/lib/tournament-registration-data";
import type { Tournament } from "@/lib/types";

export interface TournamentRegistrationContext {
  data: TeamManagementViewModel;
  manageableTournamentId: string | null;
  registration: TournamentRegistration | null;
}

function findRegistration(registrations: TournamentRegistration[], tournament: Pick<Tournament, "id" | "slug">) {
  return registrations.find(
    (registration) => registration.tournamentId === tournament.id || registration.tournamentSlug === tournament.slug
  ) ?? null;
}

/**
 * The viewer's team, its registration for this tournament and, for organizers, whether they manage it.
 * Runs on the server (initial render) and in the browser (reload after a mutation). Null when signed out.
 */
export async function loadTournamentRegistrationContext(
  /** May be a promise so the server can start these requests while it still looks the tournament up. */
  tournamentInput: Pick<Tournament, "id" | "slug"> | Promise<Pick<Tournament, "id" | "slug">>,
  profile?: CurrentUserProfile | null
): Promise<TournamentRegistrationContext | null> {
  const data = await loadTeamManagementData(profile);

  if (!data) {
    return null;
  }

  // The team's registrations and the organizer's own list don't depend on each other.
  const [registrations, managedList, tournament] = await Promise.all([
    data.team ? listTeamTournamentRegistrations(data.team.id) : Promise.resolve([]),
    isOrganizerRole(data.currentProfile.role) ? listOrganizerTournaments().catch(() => []) : Promise.resolve([]),
    tournamentInput
  ]);
  const managed = managedList.find((item) => canManageOrganizerTournament(item)
    && (item.id === tournament.id || item.slug === tournament.slug)) ?? null;

  return {
    data,
    manageableTournamentId: managed?.id ?? null,
    registration: findRegistration(registrations, tournament)
  };
}

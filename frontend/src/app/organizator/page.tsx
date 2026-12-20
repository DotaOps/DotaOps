import { Suspense } from "react";

import { OrganizerLoading, OrganizerPage } from "@/components/organizer/organizer-page";
import { listOrganizerTournaments } from "@/lib/organizer-tournament-data";
import { isOrganizerRole } from "@/lib/route-access";
import { getServerProfile } from "@/lib/server-session";

export default async function OrganizerRoute({
  searchParams
}: Readonly<{ searchParams: Promise<{ tournamentId?: string; slug?: string; new?: string }> }>) {
  const query = await searchParams;
  // Deep links have their own detail request. Never block them on an unrelated paginated list.
  const showList = !query.tournamentId && !query.slug && query.new !== "1";
  return (
    <Suspense fallback={<OrganizerLoading />}>
      <OrganizerPage initialTournaments={showList ? await loadInitialTournaments() : undefined} />
    </Suspense>
  );
}

/** undefined hands loading to the client, which shows the sign-in, permission or retry state. */
async function loadInitialTournaments() {
  const profile = await getServerProfile();

  if (!profile || !isOrganizerRole(profile.role)) {
    return undefined;
  }

  try {
    return await listOrganizerTournaments();
  } catch {
    return undefined;
  }
}

import { Suspense } from "react";

import { OrganizerLoading, OrganizerPage } from "@/components/organizer/organizer-page";
import { listOrganizerTournaments } from "@/lib/organizer-tournament-data";
import { isOrganizerRole } from "@/lib/route-access";
import { getServerProfile } from "@/lib/server-session";

export default async function OrganizerRoute() {
  return (
    <Suspense fallback={<OrganizerLoading />}>
      <OrganizerPage initialTournaments={await loadInitialTournaments()} />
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

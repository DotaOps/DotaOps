import { TeamManagementPage } from "@/components/team-management/team-management-page";
import { loadTeamManagementData } from "@/lib/team-data";
import { getServerProfile } from "@/lib/server-session";

export default async function TeamsPage() {
  return <TeamManagementPage initialData={await loadInitialTeam()} />;
}

/** undefined hands loading to the client, which shows its own error state and retry. */
async function loadInitialTeam() {
  try {
    return await loadTeamManagementData(await getServerProfile());
  } catch {
    return undefined;
  }
}

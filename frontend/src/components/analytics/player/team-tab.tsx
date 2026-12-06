import Link from "next/link";

import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { TeamAnalyticsView } from "@/components/analytics/team/team-analytics-view";
import { EmptyState } from "@/components/ui/ui";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type { CurrentTeamAnalyticsResponse } from "@/lib/analytics-data";
import type { TeamAnalyticsFilters } from "@/lib/team-analytics-data";

/**
 * The player's current team (#169). The current-team request only says which team that is; the numbers come from
 * Team Analytics V1, which counts each player for the team they played for at the time.
 */
export function TeamTab({
  filters,
  resource
}: Readonly<{ filters: TeamAnalyticsFilters; resource: AnalyticsResource<CurrentTeamAnalyticsResponse> }>) {
  if (resource.status === "error") {
    return <PanelError message={resource.error ?? "Team analytics couldn't be loaded."} onRetry={resource.reload} />;
  }

  if (!resource.data) {
    return <PanelLoading label="Loading team analytics" />;
  }

  const team = resource.data.team;
  if (!team) {
    return (
      <EmptyState
        action={
          <Link className="ui-button ui-button-ghost ui-button-sm" href="/ekipe">
            Go to My Team
          </Link>
        }
        detail="Join or create a team to see team analytics."
        title="No active team"
      />
    );
  }

  return (
    <TeamAnalyticsView
      filters={{ from: filters.from, heroId: filters.heroId, to: filters.to, tournamentId: filters.tournamentId }}
      teamId={team.id}
      title={team.tag ? `${team.name} (${team.tag})` : team.name}
    />
  );
}

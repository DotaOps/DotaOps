"use client";

import { useMemo, useState } from "react";

import { TeamAnalyticsView } from "@/components/analytics/team/team-analytics-view";
import type { AnalyticsFilters, OrganizerTournamentAnalyticsResponse } from "@/lib/analytics-data";

/**
 * Team Analytics V1 (#169) inside an organizer's tournament drilldown: pick a team of the loaded tournament and see
 * its games in that tournament only. The backend refuses tournaments the organizer does not manage.
 */
export function OrganizerTeamAnalytics({
  analytics,
  appliedFilters
}: Readonly<{ analytics: OrganizerTournamentAnalyticsResponse; appliedFilters: AnalyticsFilters }>) {
  const teams = useMemo(() => {
    const unique = new Map<string, string>();
    for (const team of [...analytics.topTeams, ...analytics.teamComparison]) {
      unique.set(team.teamId, team.teamName);
    }
    return [...unique.entries()]
      .map(([id, name]) => ({ id, name }))
      .sort((first, second) => first.name.localeCompare(second.name));
  }, [analytics.teamComparison, analytics.topTeams]);
  const [picked, setPicked] = useState<string | null>(null);
  const teamId = picked && teams.some((team) => team.id === picked) ? picked : (teams[0]?.id ?? null);
  const teamName = teams.find((team) => team.id === teamId)?.name ?? "Team";

  return (
    <section className="analytics-terminal-panel analytics-data-panel ops-panel an-team-drilldown" data-testid="organizer-team-analytics">
      <div className="an-team-drilldown-head">
        <div>
          <span className="ui-label">Team analytics</span>
          <p className="ui-muted">One team&apos;s results, players and heroes in this tournament.</p>
        </div>
        {teams.length > 0 ? (
          <label className="an-filter-field">
            <span className="ui-label">Team</span>
            <select className="ui-input" onChange={(event) => setPicked(event.target.value || null)} value={teamId ?? ""}>
              {teams.map((team) => (
                <option key={team.id} value={team.id}>
                  {team.name}
                </option>
              ))}
            </select>
          </label>
        ) : null}
      </div>
      {teamId ? (
        <TeamAnalyticsView
          filters={{ from: appliedFilters.from, to: appliedFilters.to, tournamentId: analytics.tournamentId }}
          teamId={teamId}
          title={teamName}
        />
      ) : (
        <p className="ui-muted">No analysed teams in this tournament yet.</p>
      )}
    </section>
  );
}

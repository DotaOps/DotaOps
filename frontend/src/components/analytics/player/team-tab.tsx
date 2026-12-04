import Link from "next/link";

import {
  formatAnalyticsDateTime,
  matchTeamsLabel,
  matchWinnerLabel
} from "@/components/analytics/analytics-formatters";
import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { EmptyState, Section } from "@/components/ui/ui";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type { CurrentTeamAnalyticsResponse, TeamAnalyticsMetric } from "@/lib/analytics-data";

function TeamStats({ metric }: Readonly<{ metric: TeamAnalyticsMetric | null }>) {
  if (!metric) {
    return <p className="ui-muted">No analysed team games yet.</p>;
  }

  return (
    <div className="ui-card an-stats">
      <div className="ui-stat">
        <span className="ui-label">Team games</span>
        <strong className="ui-stat-value">{metric.gamesPlayed}</strong>
        <span className="ui-muted">
          {metric.wins}–{metric.losses} W–L
        </span>
      </div>
      <div className="ui-stat">
        <span className="ui-label">Win rate</span>
        <strong className="ui-stat-value">{metric.winRate.toFixed(1)}%</strong>
        <span className="ui-muted">team summary</span>
      </div>
      <div className="ui-stat">
        <span className="ui-label">KDA</span>
        <strong className="ui-stat-value">{metric.avgKda.toFixed(2)}</strong>
        <span className="ui-muted">
          {metric.avgKills.toFixed(1)} / {metric.avgDeaths.toFixed(1)} / {metric.avgAssists.toFixed(1)}
        </span>
      </div>
      <div className="ui-stat">
        <span className="ui-label">GPM</span>
        <strong className="ui-stat-value">{Math.round(metric.avgGpm)}</strong>
        <span className="ui-muted">XPM {Math.round(metric.avgXpm)}</span>
      </div>
    </div>
  );
}

function TeamContent({ team }: Readonly<{ team: CurrentTeamAnalyticsResponse }>) {
  if (!team.team) {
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
    <>
      <Section description="Analytics of your current team." title={team.team.name}>
        <TeamStats metric={team.teamSummary[0] ?? null} />
      </Section>

      <Section title="Roster">
        {team.rosterPerformance.length === 0 ? (
          <p className="ui-muted">No analysed games for the roster yet.</p>
        ) : (
          <div className="ui-card ui-card-flush ui-table-wrap">
            <table className="ui-table an-table">
              <thead>
                <tr>
                  <th>Player</th>
                  <th className="ui-num">Games</th>
                  <th className="ui-num">W–L</th>
                  <th className="ui-num">Win rate</th>
                  <th className="ui-num">KDA</th>
                  <th className="ui-num">GPM / XPM</th>
                </tr>
              </thead>
              <tbody>
                {team.rosterPerformance.map((player) => (
                  <tr key={`${player.profileId}-${player.tournamentId ?? "all"}`}>
                    <td>{player.displayName}</td>
                    <td className="ui-num">{player.gamesPlayed}</td>
                    <td className="ui-num">
                      {player.wins}–{player.losses}
                    </td>
                    <td className="ui-num">{player.winRate.toFixed(1)}%</td>
                    <td className="ui-num">{player.kda.toFixed(2)}</td>
                    <td className="ui-num">
                      {Math.round(player.avgGpm)} / {Math.round(player.avgXpm)}
                    </td>
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
        )}
      </Section>

      <Section title="Team matches">
        {team.recentTeamMatches.length === 0 ? (
          <p className="ui-muted">No analysed team matches yet.</p>
        ) : (
          <ul className="ui-card ui-card-flush ui-list an-team-matches">
            {team.recentTeamMatches.map((match, index) => (
              <li key={match.matchGameId ?? match.matchId ?? `match-${index}`}>
                <strong>{matchTeamsLabel(match)}</strong>
                <span className="ui-muted">
                  {matchWinnerLabel(match)} · {match.tournamentName ?? "Tournament unknown"} · {formatAnalyticsDateTime(match.playedAt)}
                </span>
              </li>
            ))}
          </ul>
        )}
      </Section>
    </>
  );
}

/** The player's current team: summary, roster and recent team matches. */
export function TeamTab({ resource }: Readonly<{ resource: AnalyticsResource<CurrentTeamAnalyticsResponse> }>) {
  if (resource.status === "error") {
    return <PanelError message={resource.error ?? "Team analytics couldn't be loaded."} onRetry={resource.reload} />;
  }

  if (!resource.data) {
    return <PanelLoading label="Loading team analytics" />;
  }

  return <TeamContent team={resource.data} />;
}

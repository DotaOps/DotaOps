"use client";

import Link from "next/link";
import { useMemo } from "react";

import { TeamBenchmarksPanel } from "@/components/analytics/benchmarks/benchmark-panels";
import { HeroIcon } from "@/components/analytics/hero-icon";
import {
  formatCount,
  formatDecimal,
  formatDuration,
  formatPlayedAt,
  formatRate,
  formatRecord,
  formatWhole
} from "@/components/analytics/personal/personal-analytics-format";
import {
  insufficientTitle,
  PanelError,
  PanelLoading,
  StateBadge,
  StateNote
} from "@/components/analytics/personal/personal-panel-states";
import { TeamInsightsPanel } from "@/components/insights/insight-feed";
import { SeriesGameLinks } from "@/components/tournaments/series-game-links";
import { rowNavigation } from "@/components/ui/row-navigation";
import { EmptyState, Section } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { usePublicGames } from "@/hooks/use-public-games";
import { ApiRequestError } from "@/lib/api";
import { publicGamesQuery } from "@/lib/public-games-data";
import { teamGameLinks } from "@/lib/public-games-model";
import { publicSeriesPath } from "@/lib/public-series-format";
import { playerPagePath } from "@/lib/public-stats-paths";
import {
  getTeamAnalytics,
  teamAnalyticsQuery,
  type TeamAnalytics,
  type TeamAnalyticsFilters,
  type TeamSeriesResult
} from "@/lib/team-analytics-data";

const seriesResultLabel: Record<TeamSeriesResult, string> = {
  LOST: "Lost",
  UNDECIDED: "Not finished",
  WON: "Won"
};

const seriesResultPill: Record<TeamSeriesResult, string> = {
  LOST: "ui-pill",
  UNDECIDED: "ui-pill ui-pill-warn",
  WON: "ui-pill ui-pill-ok"
};

/** A plain sentence for a failed team analytics request; backend text is not shown. */
export function teamAnalyticsErrorMessage(error: unknown) {
  if (error instanceof ApiRequestError) {
    switch (error.status) {
      case 400:
        return "These filters can't be used. Check the dates, and pick a tournament first.";
      case 401:
        return "Your session expired. Sign in again.";
      case 403:
        return "You can only see analytics for your own team.";
      case 404:
        return "This team no longer exists.";
      default:
        return "Team analytics couldn't be loaded. Try again in a moment.";
    }
  }

  return "Team analytics couldn't be loaded. Try again in a moment.";
}

function partialReasons(analytics: TeamAnalytics) {
  const reasons: string[] = [];
  const { incompleteGames, missingPlayedAt, unknownOutcome } = analytics.coverage;
  if (unknownOutcome) {
    reasons.push(`${unknownOutcome} ${unknownOutcome === 1 ? "game has" : "games have"} no result yet`);
  }
  if (missingPlayedAt) {
    reasons.push(`${missingPlayedAt} ${missingPlayedAt === 1 ? "game has" : "games have"} no played time`);
  }
  if (incompleteGames) {
    reasons.push(`${incompleteGames} ${incompleteGames === 1 ? "game is" : "games are"} missing player data`);
  }
  return reasons;
}

function TeamStats({ analytics }: Readonly<{ analytics: TeamAnalytics }>) {
  const { summary } = analytics;

  return (
    <div className="ui-card an-stats" data-testid="team-analytics-stats">
      <div className="ui-stat">
        <span className="ui-label">Games</span>
        <strong className="ui-stat-value">{formatCount(summary.games)}</strong>
        <span className="ui-muted">{formatRecord(summary.wins, summary.losses)} W–L</span>
      </div>
      <div className="ui-stat">
        <span className="ui-label">Game win rate</span>
        <strong className="ui-stat-value">{formatRate(summary.winRate)}</strong>
        <span className="ui-muted">finished games</span>
      </div>
      <div className="ui-stat">
        <span className="ui-label">Series</span>
        <strong className="ui-stat-value">{formatRecord(summary.seriesWon, summary.seriesLost)}</strong>
        <span className="ui-muted">{formatRate(summary.seriesWinRate)} of finished series</span>
      </div>
      <div className="ui-stat">
        <span className="ui-label">Avg game</span>
        <strong className="ui-stat-value">{formatDuration(summary.avgDurationSeconds)}</strong>
        <span className="ui-muted">
          {formatDecimal(summary.avgTeamKills, 1)} kills · {formatDecimal(summary.avgTeamDeaths, 1)} deaths
        </span>
      </div>
    </div>
  );
}

function TeamForm({ analytics }: Readonly<{ analytics: TeamAnalytics }>) {
  const { form } = analytics;
  if (form.results.length === 0) {
    return null;
  }

  return (
    <div className="an-form-window">
      <div className="an-form-sample">
        <span className="ui-mono">
          Last {form.results.length} games · {formatRecord(form.wins, form.losses)} · {formatRate(form.winRate)}
        </span>
      </div>
      <ol
        aria-label={`Newest first: ${form.results.map((result) => (result === "W" ? "win" : "loss")).join(", ")}`}
        className="an-strip"
        data-testid="team-form-strip"
      >
        {form.results.map((result, index) => (
          <li className={result === "W" ? "is-win" : "is-loss"} key={`${index}-${result}`}>
            {result}
          </li>
        ))}
      </ol>
    </div>
  );
}

type TeamLinks = ReturnType<typeof teamGameLinks>;
type LinkedStats = Readonly<{ analytics: TeamAnalytics; links: TeamLinks }>;

function RowName({ href, label }: Readonly<{ href?: string | null; label: string }>) {
  return href ? <Link className="ui-link" data-row-link href={href} prefetch={false}>{label}</Link> : label;
}

function SeriesList({ analytics, links }: LinkedStats) {
  if (analytics.series.length === 0) {
    return <p className="ui-muted">No series in this selection.</p>;
  }

  return (
    <ul className="ui-card ui-card-flush ui-list an-team-matches" data-testid="team-series">
      {analytics.series.map((series) => {
        const id = series.matchId.toLowerCase();
        const opponent = links.opponents.get(id);
        const games = links.series.get(id);
        const name = series.opponentName ?? "Unknown opponent";
        const score = series.scoreFor !== null && series.scoreAgainst !== null ? `${series.scoreFor}–${series.scoreAgainst}` : null;
        return (
          <li {...rowNavigation} key={series.matchId}>
            <strong>
              vs {opponent ? <Link className="ui-link" href={opponent} prefetch={false}>{name}</Link> : name}{" "}
              {games ? <RowName href={publicSeriesPath(series.matchId)} label={score ?? "Series"} /> : score}
            </strong>
            <span className="ui-muted">
              <span className={seriesResultPill[series.result]}>{seriesResultLabel[series.result]}</span>{" "}
              {series.tournamentName ?? "Tournament unknown"}
              {series.roundName ? ` · ${series.roundName}` : null} · {formatPlayedAt(series.playedAt)}
            </span>
            <SeriesGameLinks games={games} />
          </li>
        );
      })}
    </ul>
  );
}

function HeroPool({ analytics, links }: LinkedStats) {
  if (analytics.heroPool.length === 0) {
    return <p className="ui-muted">No heroes in this selection.</p>;
  }

  return (
    <div className="ui-card ui-card-flush ui-table-wrap">
      <table className="ui-table an-table an-stack" data-testid="team-hero-pool">
        <thead>
          <tr>
            <th>Hero</th>
            <th className="ui-num">Games</th>
            <th className="ui-num">W–L</th>
            <th className="ui-num">Win rate</th>
            <th className="ui-num">Players</th>
          </tr>
        </thead>
        <tbody>
          {analytics.heroPool.map((hero) => (
            <tr {...rowNavigation} key={hero.heroId}>
              <td>
                <span className="an-hero-cell">
                  <HeroIcon iconUrl={hero.iconUrl} name={hero.name} size={28} />
                  <RowName href={links.heroes.get(hero.heroId.toLowerCase())} label={hero.name ?? "Unknown hero"} />
                </span>
              </td>
              <td className="ui-num" data-label="Games">
                {formatCount(hero.games)}
              </td>
              <td className="ui-num" data-label="W–L">
                {formatRecord(hero.wins, hero.losses)}
              </td>
              <td className="ui-num" data-label="Win rate">
                {formatRate(hero.winRate)}
              </td>
              <td className="ui-num" data-label="Players">
                {formatCount(hero.players)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function Players({ analytics }: Readonly<{ analytics: TeamAnalytics }>) {
  if (analytics.players.length === 0) {
    return <p className="ui-muted">No player games in this selection.</p>;
  }

  return (
    <div className="ui-card ui-card-flush ui-table-wrap">
      <table className="ui-table an-table an-stack" data-testid="team-players">
        <thead>
          <tr>
            <th>Player</th>
            <th className="ui-num">Games</th>
            <th className="ui-num">W–L</th>
            <th className="ui-num">Win rate</th>
            <th className="ui-num">KDA</th>
            <th className="ui-num">GPM / XPM</th>
            <th className="ui-num">Heroes</th>
          </tr>
        </thead>
        <tbody>
          {analytics.players.map((player) => (
            <tr {...rowNavigation} key={player.profileId}>
              <td>
                <RowName href={playerPagePath(player.profileId)} label={player.displayName ?? "Unknown player"} />{" "}
                {player.currentMember ? null : (
                  <span className="ui-pill" title="Played for this team then, not on the roster now">
                    Former
                  </span>
                )}
              </td>
              <td className="ui-num" data-label="Games">
                {formatCount(player.games)}
              </td>
              <td className="ui-num" data-label="W–L">
                {formatRecord(player.wins, player.losses)}
              </td>
              <td className="ui-num" data-label="Win rate">
                {formatRate(player.winRate)}
              </td>
              <td className="ui-num" data-label="KDA">
                {formatDecimal(player.kda)}
              </td>
              <td className="ui-num" data-label="GPM / XPM">
                {formatWhole(player.avgGpm)} / {formatWhole(player.avgXpm)}
              </td>
              <td className="ui-num" data-label="Heroes">
                {formatCount(player.heroes)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

function Tournaments({ analytics, links }: LinkedStats) {
  if (analytics.tournaments.length < 2) {
    return null;
  }

  return (
    <Section description="The same games, split by tournament." title="By tournament">
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table an-table an-stack" data-testid="team-tournaments">
          <thead>
            <tr>
              <th>Tournament</th>
              <th className="ui-num">Games</th>
              <th className="ui-num">W–L</th>
              <th className="ui-num">Win rate</th>
              <th className="ui-num">Series won</th>
            </tr>
          </thead>
          <tbody>
            {analytics.tournaments.map((tournament) => (
              <tr {...rowNavigation} key={tournament.tournamentId}>
                <td>
                  <RowName
                    href={links.tournaments.get(tournament.tournamentId.toLowerCase())}
                    label={tournament.tournamentName ?? "Unknown tournament"}
                  />
                </td>
                <td className="ui-num" data-label="Games">
                  {formatCount(tournament.games)}
                </td>
                <td className="ui-num" data-label="W–L">
                  {formatRecord(tournament.wins, tournament.losses)}
                </td>
                <td className="ui-num" data-label="Win rate">
                  {formatRate(tournament.winRate)}
                </td>
                <td className="ui-num" data-label="Series won">
                  {formatCount(tournament.seriesWon)} of {formatCount(tournament.seriesPlayed)}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </Section>
  );
}

function TeamAnalyticsContent({
  analytics,
  links,
  title
}: LinkedStats & Readonly<{ title: string }>) {
  const reasons = partialReasons(analytics);
  const description =
    analytics.scope.access === "organizer"
      ? "Tournament games of this team in the selected tournament."
      : "Tournament games of your team. Players count for the team they played for in each game.";

  if (analytics.state === "EMPTY") {
    return (
      <Section action={<StateBadge state="EMPTY" />} description={description} title={title}>
        <div data-testid="team-analytics-empty">
          <EmptyState
            detail="Only tournament games linked to this team count."
            title="No team games for the selected filters."
          />
        </div>
      </Section>
    );
  }

  return (
    <>
      <Section action={<StateBadge state={analytics.state} />} description={description} title={title}>
        {analytics.state === "INSUFFICIENT_DATA" ? (
          <StateNote title={insufficientTitle(analytics.summary.games, analytics.minimumSample)} />
        ) : null}
        {analytics.state === "PARTIAL" && reasons.length > 0 ? (
          <StateNote title="Some games are left out.">
            <p>{reasons.join("; ")}.</p>
          </StateNote>
        ) : null}
        <TeamStats analytics={analytics} />
        <TeamForm analytics={analytics} />
      </Section>
      <Section description="Who played for the team in these games, including players who have since left." title="Players">
        <Players analytics={analytics} />
      </Section>
      <Section title="Hero pool">
        <HeroPool analytics={analytics} links={links} />
      </Section>
      <Section title="Series">
        <SeriesList analytics={analytics} links={links} />
      </Section>
      <Tournaments analytics={analytics} links={links} />
    </>
  );
}

/**
 * Team Analytics V1 (#169) for one team. Loads on its own and drops a stale answer when the team or the filters
 * change (#162).
 */
export function TeamAnalyticsView({
  enabled = true,
  filters,
  teamId,
  title
}: Readonly<{ enabled?: boolean; filters: TeamAnalyticsFilters; teamId: string; title: string }>) {
  const resource = useAnalyticsResource({
    enabled,
    errorMessage: teamAnalyticsErrorMessage,
    key: `${teamId}${teamAnalyticsQuery(filters)}`,
    load: (signal) => getTeamAnalytics(teamId, filters, signal)
  });
  // Links to the public game pages of the series; private tournaments have none.
  const games = usePublicGames(
    enabled ? publicGamesQuery({ teamId, tournamentId: filters.tournamentId }) : null
  );
  const links = useMemo(() => teamGameLinks(games ?? [], teamId), [games, teamId]);

  if (resource.status === "error") {
    return <PanelError message={resource.error ?? teamAnalyticsErrorMessage(null)} onRetry={resource.reload} />;
  }

  if (!resource.data) {
    return <PanelLoading label="Loading team analytics" />;
  }

  const empty = resource.data.state === "EMPTY";
  return (
    <>
      {empty ? null : <TeamInsightsPanel enabled={enabled} filters={filters} teamId={teamId} />}
      {/* The team insights link here. */}
      <div id="team-analytics">
        <TeamAnalyticsContent analytics={resource.data} links={links} title={title} />
      </div>
      {empty ? null : <TeamBenchmarksPanel enabled={enabled} filters={filters} teamId={teamId} />}
    </>
  );
}

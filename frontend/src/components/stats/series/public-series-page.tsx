"use client";

import Link from "next/link";

import { rowNavigation } from "@/components/ui/row-navigation";
import { SeriesInsightsPanel } from "@/components/insights/insight-feed";
import { GameLoadingSkeleton } from "@/components/stats/game/game-loading-skeleton";
import { SrOnly } from "@/components/stats/game/game-parts";
import { isSeriesNotFound, seriesErrorMessage } from "@/components/stats/series/series-errors";
import { SeriesPanel } from "@/components/stats/series/series-panel";
import { TeamLogo } from "@/components/stats/team-logo";
import { EmptyState } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { formatGameDate, gameTeamHref } from "@/lib/public-game-format";
import type { GameTeamRef } from "@/lib/public-game-data";
import { getPublicSeries, publicSeriesApiPath, type PublicSeries } from "@/lib/public-series-data";
import {
  bestOfLabel,
  seriesRoundLabel,
  seriesStatusLabel,
  seriesTeamLabel
} from "@/lib/public-series-format";
import { classNames } from "@/lib/utils";

// HeroIcon's styles live with the analytics page, TeamLogo's with /stats.
import "@/components/analytics/analytics.css";
import "@/components/stats/stats.css";
import "@/components/stats/game/game.css";

function SeriesTeamBlock({
  fallback,
  isWinner,
  team
}: Readonly<{ fallback: "Team A" | "Team B"; isWinner: boolean; team: GameTeamRef | null }>) {
  const name = seriesTeamLabel(team, fallback);
  const href = gameTeamHref(team);

  return (
    <div {...rowNavigation} className={classNames("gm-team", isWinner && "is-winner")}>
      <TeamLogo logoUrl={team?.logoUrl ?? null} name={name} size={48} />
      <div className="gm-team-text">
        {href ? (
          <Link className="gm-team-name gm-team-link gm-entity-link" data-row-link href={href} prefetch={false} title={name}>
            {name}
          </Link>
        ) : (
          <span className="gm-team-name" title={name}>
            {name}
          </span>
        )}
        <span className="gm-team-sub">
          {isWinner ? <span className="ui-pill ui-pill-ok gm-winner-pill">Winner</span> : null}
        </span>
      </div>
    </div>
  );
}

/** The tournament's title, a link to its page when it has a slug. */
function TournamentEyebrow({ tournament }: Readonly<{ tournament: PublicSeries["tournament"] }>) {
  if (!tournament?.title) {
    return <span>Public series</span>;
  }
  if (!tournament.slug) {
    return <span>{tournament.title}</span>;
  }
  return (
    <Link className="gm-eyebrow-link" href={`/turnirji/${encodeURIComponent(tournament.slug)}`}>
      {tournament.title}
    </Link>
  );
}

/** Tournament, round, both teams and the series score as the tournament records it. */
export function SeriesHeader({ data }: Readonly<{ data: PublicSeries }>) {
  const { series, tournament } = data;
  const round = seriesRoundLabel(series);
  const status = seriesStatusLabel(series.status);
  const nameA = seriesTeamLabel(series.teamA, "Team A");
  const nameB = seriesTeamLabel(series.teamB, "Team B");
  const winnerA = Boolean(series.winnerTeamId && series.winnerTeamId === series.teamA?.id);
  const winnerB = Boolean(series.winnerTeamId && series.winnerTeamId === series.teamB?.id);
  const date = series.startedAt ?? series.scheduledAt;

  return (
    <header className="gm-header">
      <div className="gm-header-top">
        <p className="gm-eyebrow">
          <TournamentEyebrow tournament={tournament} />
          {round ? <span>{round}</span> : null}
        </p>
        <h1 className="ui-page-title gm-title">
          <span className="gm-title-team">{nameA}</span>
          <span className="gm-title-vs"> vs </span>
          <span className="gm-title-team">{nameB}</span>
        </h1>
      </div>

      <div className="gm-result">
        <SeriesTeamBlock fallback="Team A" isWinner={winnerA} team={series.teamA} />
        <div className="gm-score">
          <SrOnly>{`Series score ${series.scoreA} to ${series.scoreB}.`}</SrOnly>
          <span aria-hidden="true" className="gm-score-value" data-testid="series-score">
            <span className={classNames(winnerA && "is-winner")}>{series.scoreA}</span>
            <span className="gm-score-sep">:</span>
            <span className={classNames(winnerB && "is-winner")}>{series.scoreB}</span>
          </span>
          <span className="gm-score-note">{bestOfLabel(series.bestOf)}</span>
        </div>
        <SeriesTeamBlock fallback="Team B" isWinner={winnerB} team={series.teamB} />
      </div>

      <dl className="gm-facts">
        <div>
          <dt>Status</dt>
          <dd>{status ?? "—"}</dd>
        </div>
        <div>
          <dt>{series.startedAt ? "Started" : "Scheduled"}</dt>
          <dd>{date ? <time dateTime={date}>{formatGameDate(date)}</time> : "—"}</dd>
        </div>
        <div>
          <dt>Format</dt>
          <dd>{bestOfLabel(series.bestOf)}</dd>
        </div>
      </dl>
    </header>
  );
}

/** "This series is not public or does not exist", for a 404 from the server or the browser. */
export function SeriesNotFound() {
  return (
    <EmptyState
      action={
        <div className="ui-row">
          <Link className="ui-button ui-button-ghost ui-button-sm" href="/turnirji">
            Tournaments
          </Link>
          <Link className="ui-button ui-button-quiet ui-button-sm" href="/stats">
            Browse the stats
          </Link>
        </div>
      }
      detail="Only series of public tournaments have a page. Check the link, or open the series from its tournament."
      title="This series is not public or does not exist."
    />
  );
}

/**
 * /stats/series/[matchId]: one public series, no login needed. The server loads it; when that fails for another reason
 * than a missing series, the browser loads it again and shows the error.
 */
export function PublicSeriesPage({ initial, matchId }: Readonly<{ initial: PublicSeries | null; matchId: string }>) {
  const key = publicSeriesApiPath(matchId);
  const resource = useAnalyticsResource<PublicSeries | null>({
    enabled: true,
    errorMessage: seriesErrorMessage,
    initial: initial ? { data: initial, key } : null,
    key,
    load: (signal) =>
      getPublicSeries(matchId, signal).catch((error: unknown) => {
        if (isSeriesNotFound(error)) {
          return null;
        }

        throw error;
      })
  });

  if (resource.status === "success" && resource.data) {
    return (
      <div className="ui-page ui-page-wide gm-page">
        <SeriesHeader data={resource.data} />
        <SeriesPanel data={resource.data} />
        <SeriesInsightsPanel matchId={matchId} />
      </div>
    );
  }

  if (resource.status === "success") {
    return (
      <div className="ui-page ui-page-wide gm-page">
        <SeriesNotFound />
      </div>
    );
  }

  if (resource.status === "error") {
    return (
      <div className="ui-page ui-page-wide gm-page">
        <p className="ui-alert ui-alert-error gm-error" role="alert">
          {resource.error}{" "}
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={resource.reload} type="button">
            Try again
          </button>
        </p>
      </div>
    );
  }

  return <GameLoadingSkeleton />;
}

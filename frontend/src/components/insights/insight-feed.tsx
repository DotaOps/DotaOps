"use client";

import Link from "next/link";

import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { PersonalEvidenceLink, PersonalHighlights } from "@/components/insights/personal-highlights";
import { PlayerProgress } from "@/components/insights/player-progress";
import { EmptyState, Section } from "@/components/ui/ui";
import { useAnalyticsResource, type AnalyticsResource } from "@/hooks/use-analytics-resource";
import { ApiRequestError } from "@/lib/api";
import {
  getMyInsights,
  getSeriesInsights,
  getTeamInsights,
  getTournamentInsights,
  type Insight,
  type InsightFeed
} from "@/lib/insight-data";
import {
  confidenceLabel,
  coverageText,
  insightDeltaText,
  insightHref,
  insightValueText,
  notEvaluatedReasonText,
  personalInsightsPath,
  populationText,
  ruleLabel,
  sampleText,
  stabilityText,
  teamInsightsPath,
  tournamentInsightsPath,
  windowText,
  withheldText,
  type PersonalInsightFilters
} from "@/lib/insight-model";
import type { TournamentAnalyticsFilters } from "@/lib/public-tournament-analytics-model";
import type { TeamAnalyticsFilters } from "@/lib/team-analytics-data";

import "./insights.css";

/*
 * The insight feed (35. Implementiraj confidence-aware Insight Feed, docs/reference/insights.md): what passed the confidence
 * check, with its evidence and a link to the numbers; what was held back and why; and the rules that could not run.
 */

const DESCRIPTION = "Key trends and standout patterns from your matches.";

type Messages = Partial<Record<400 | 401 | 403 | 404, string>>;

function errorMessage(messages: Messages) {
  return (error: unknown) => {
    const fallback = "Insights couldn't be loaded. Try again in a moment.";
    if (error instanceof ApiRequestError) {
      return messages[error.status as keyof Messages] ?? fallback;
    }
    return fallback;
  };
}

const personalMessages = errorMessage({
  400: "These filters can't be used. Check that the start date is before the end date.",
  401: "Your session expired. Sign in again.",
  403: "Insights are only available to player accounts."
});

const teamMessages = errorMessage({
  400: "These filters can't be used. Check the dates, and pick a tournament first.",
  401: "Your session expired. Sign in again.",
  403: "You can only see insights for your own team.",
  404: "This team no longer exists."
});

const publicMessages = errorMessage({
  400: "These filters can't be used.",
  404: "Insights aren't available here."
});

function EvidenceLink({ insight }: Readonly<{ insight: Insight }>) {
  const target = insightHref(insight.link, insight.rule.id);
  if (!target) {
    return null;
  }
  if (insight.link?.target === "PERSONAL_HERO" || insight.link?.target === "PERSONAL_OVERVIEW") {
    return <PersonalEvidenceLink heroId={insight.link.id}>{target.label} →</PersonalEvidenceLink>;
  }
  return target.href.startsWith("#") ? (
    <a className="ui-link ins-link" href={target.href}>
      {target.label} →
    </a>
  ) : (
    <Link className="ui-link ins-link" href={target.href}>
      {target.label} →
    </Link>
  );
}

function InsightCard({ insight }: Readonly<{ insight: Insight }>) {
  const { baseline, confidence, metric } = insight;
  const period = windowText(insight.window);
  const baselinePeriod = windowText(baseline);
  const stability = stabilityText(confidence);

  return (
    <li className="ui-card ins-card" data-level={confidence.level} data-testid="insight">
      <div className="ins-card-head">
        <span className="ui-label">{ruleLabel(insight.rule.id)}</span>
        <span className={confidence.level === "HIGH" ? "ui-pill ui-pill-ok" : "ui-pill ui-pill-warn"}>
          {confidenceLabel(confidence.level)}
        </span>
      </div>
      <p className="ins-statement">{insight.statement}</p>
      <dl className="ins-evidence">
        <div>
          <dt>{metric.label}</dt>
          <dd className="ui-mono">
            {insightValueText(insight.value, metric.unit)}
            <span className="ui-muted"> against {insightValueText(baseline.value, metric.unit)}</span>
          </dd>
        </div>
        <div>
          <dt>Difference</dt>
          <dd className="ui-mono">{insightDeltaText(insight.delta, metric.unit)}</dd>
        </div>
        <div>
          <dt>Sample</dt>
          <dd className="ui-mono">{sampleText(insight)}</dd>
        </div>
        {period ? (
          <div>
            <dt>Period</dt>
            <dd className="ui-mono">{period}</dd>
          </div>
        ) : null}
      </dl>
      <p className="ui-muted ins-baseline">
        Compared with: {baseline.label ?? "the rest of the games"}
        {baselinePeriod ? ` (${baselinePeriod})` : null}.
        {insight.sample.standaloneGames ? ` ${insight.sample.standaloneGames} of the games have no tournament context.` : null}
      </p>
      <details className="ins-details">
        <summary>How sure is this?</summary>
        <ul className="ins-facts">
          {stability ? <li>{stability}.</li> : null}
          <li>{coverageText(insight.coverage)}.</li>
          {insight.sample.minimum !== null && insight.sample.full !== null ? (
            <li>
              At least {insight.sample.minimum} games are needed; the sample counts fully from {insight.sample.full}.
            </li>
          ) : null}
        </ul>
      </details>
      <EvidenceLink insight={insight} />
    </li>
  );
}

function Trends({ feed }: Readonly<{ feed: InsightFeed }>) {
  if (feed.insights.length) {
    return (
      <ul className="ins-list">
        {feed.insights.map((insight) => <InsightCard insight={insight} key={insight.id} />)}
      </ul>
    );
  }
  if (feed.scope.type === "PERSONAL") {
    return feed.population.games > 0 && !feed.personalStats?.progress.groups.length ? (
      <p className="ui-muted" data-testid="no-confirmed-trends">
        No statistically reliable differences stand out in these games.
      </p>
    ) : null;
  }
  return (
    <div data-testid="insight-empty">
      <EmptyState
        detail="Play or import more games to uncover reliable trends and performance patterns."
        title="Not enough match data yet"
      />
    </div>
  );
}

function PersonalResults({ feed }: Readonly<{ feed: InsightFeed }>) {
  const stats = feed.personalStats;
  if (!stats || !feed.population.games) {
    return null;
  }
  if (!stats.progress.groups.length) {
    return <PersonalHighlights stats={stats} />;
  }
  return (
    <>
      <PlayerProgress stats={stats} />
      <details className="ins-details ip-records">
        <summary>Recent form, hero records and game length</summary>
        <PersonalHighlights stats={stats} />
      </details>
    </>
  );
}

function InsightFeedBody({ feed }: Readonly<{ feed: InsightFeed }>) {
  const personal = feed.scope.type === "PERSONAL";
  return (
    <>
      <p className="ui-muted ins-population" data-testid="insight-population">
        {populationText(feed)}
      </p>
      <PersonalResults feed={feed} />
      {personal && feed.insights.length > 0 ? <h3 className="ui-label">Confirmed comparisons</h3> : null}
      <Trends feed={feed} />
      {feed.notEvaluated.length > 0 && (!personal || feed.population.games > 0) ? (
        <div className="ins-skipped" data-testid="insight-not-evaluated">
          <span className="ui-label">Not checked yet</span>
          <ul>
            {feed.notEvaluated.map((entry) => (
              <li key={entry.rule.id}>
                <strong>{ruleLabel(entry.rule.id)}</strong>: {notEvaluatedReasonText(entry.reason)}. {entry.detail}
              </li>
            ))}
          </ul>
        </div>
      ) : null}
      {feed.withheld.length > 0 ? (
        <details className="ins-details ins-withheld" data-testid="insight-withheld">
          <summary>Unconfirmed comparisons ({feed.withheld.length})</summary>
          <ul>
            {feed.withheld.map((entry) => (
              <li key={entry.id}>
                <span className="ui-label">{ruleLabel(entry.rule.id)}</span> · {withheldText(entry)}
              </li>
            ))}
          </ul>
        </details>
      ) : null}
    </>
  );
}

function InsightFeedSection({
  description = DESCRIPTION,
  id,
  resource,
  title = "Insights"
}: Readonly<{ description?: string; id?: string; resource: AnalyticsResource<InsightFeed>; title?: string }>) {
  function content() {
    if (resource.status === "error") {
      return <PanelError message={resource.error ?? "Insights couldn't be loaded."} onRetry={resource.reload} />;
    }
    return resource.data ? <InsightFeedBody feed={resource.data} /> : <PanelLoading label="Loading insights" />;
  }

  return (
    <div data-testid="insight-feed" id={id}>
      <Section className="ins-section" description={description} title={title}>
        {content()}
      </Section>
    </div>
  );
}

/** The signed-in player's feed on /analitika. */
export function PersonalInsightsPanel({
  enabled = true,
  filters
}: Readonly<{ enabled?: boolean; filters: PersonalInsightFilters }>) {
  const resource = useAnalyticsResource({
    enabled,
    errorMessage: personalMessages,
    key: personalInsightsPath(filters),
    load: (signal) => getMyInsights(filters, signal)
  });
  return (
    <InsightFeedSection
      description="Your results reflect the games in your filters. Explore changes across your most played heroes and pick a focus for your next games."
      resource={resource}
    />
  );
}

/** A team's feed under Team Analytics; the hero filter does not narrow it. */
export function TeamInsightsPanel({
  enabled = true,
  filters,
  teamId
}: Readonly<{ enabled?: boolean; filters: TeamAnalyticsFilters; teamId: string }>) {
  const resource = useAnalyticsResource({
    enabled,
    errorMessage: teamMessages,
    key: teamInsightsPath(teamId, filters),
    load: (signal) => getTeamInsights(teamId, filters, signal)
  });
  return <InsightFeedSection resource={resource} />;
}

/** A public tournament's feed under the Analytics tab's filters. */
export function TournamentInsightsPanel({
  filters,
  tournamentId
}: Readonly<{ filters: TournamentAnalyticsFilters; tournamentId: string }>) {
  const resource = useAnalyticsResource({
    enabled: true,
    errorMessage: publicMessages,
    key: tournamentInsightsPath(tournamentId, filters),
    load: (signal) => getTournamentInsights(tournamentId, filters, signal)
  });
  return <InsightFeedSection resource={resource} />;
}

/** A public series' feed. */
export function SeriesInsightsPanel({ matchId }: Readonly<{ matchId: string }>) {
  const resource = useAnalyticsResource({
    enabled: true,
    errorMessage: publicMessages,
    key: `series-insights-${matchId}`,
    load: (signal) => getSeriesInsights(matchId, signal)
  });
  return <InsightFeedSection id="insights" resource={resource} />;
}

"use client";

import { useState } from "react";

import { formatCount, personalAnalyticsErrorMessage } from "@/components/analytics/personal/personal-analytics-format";
import { PanelError, PanelLoading, StateBadge, StateNote } from "@/components/analytics/personal/personal-panel-states";
import { EmptyState, Section } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { ApiRequestError } from "@/lib/api";
import {
  benchmarkMetricLabel,
  benchmarkPositionName,
  benchmarkWindows,
  getPersonalBenchmarks,
  getTeamBenchmarks,
  type BenchmarkWindow,
  type PersonalBenchmarks,
  type TeamBenchmarks
} from "@/lib/benchmark-data";
import { personalAnalyticsFilterKey, type PersonalAnalyticsFilters } from "@/lib/personal-analytics-data";
import { teamAnalyticsQuery, type TeamAnalyticsFilters } from "@/lib/team-analytics-data";

/** A plain sentence for a failed team benchmarks request; backend text is not shown. */
function teamBenchmarksErrorMessage(error: unknown) {
  if (error instanceof ApiRequestError) {
    switch (error.status) {
      case 400:
        return "These filters can't be used. Check the dates, and pick a tournament first.";
      case 401:
        return "Your session expired. Sign in again.";
      case 403:
        return "You can only see benchmarks for your own team.";
      case 404:
        return "This team or tournament no longer exists.";
      default:
        break;
    }
  }

  return "Benchmarks couldn't be loaded. Try again in a moment.";
}

const wholeMetrics = new Set([
  "gold_per_min",
  "xp_per_min",
  "hero_damage_per_min",
  "tower_damage",
  "tower_damage_per_min",
  "hero_healing_per_min"
]);
const percentMetrics = new Set(["lane_efficiency_pct", "teamfight_participation"]);

/** Whole numbers for GPM, XPM and damage, one decimal for percentages, two for small per-minute rates. */
export function formatBenchmarkValue(key: string, value: number | null) {
  if (value === null) {
    return "—";
  }
  if (wholeMetrics.has(key)) {
    return Math.round(value).toLocaleString("en-US");
  }
  if (percentMetrics.has(key)) {
    return `${value.toFixed(1)}%`;
  }
  return value.toFixed(2);
}

/** "Better than 72%", with a bar; the number is always a whole percent and higher is always better. */
function PercentileBar({ percentile }: Readonly<{ percentile: number }>) {
  return (
    <span className="an-pct" title={`Better than ${percentile}% of the group`}>
      <span aria-hidden="true" className="an-pct-track">
        <span className="an-pct-fill" style={{ width: `${percentile}%` }} />
      </span>
      <span className="ui-mono">{percentile}%</span>
    </span>
  );
}

function PersonalBenchmarksTable({ benchmarks }: Readonly<{ benchmarks: PersonalBenchmarks }>) {
  return (
    <div className="ui-card ui-card-flush ui-table-wrap">
      <table className="ui-table an-table an-stack" data-testid="personal-benchmarks">
        <thead>
          <tr>
            <th scope="col">Metric</th>
            <th className="ui-num" scope="col">Your median</th>
            <th scope="col">Better than</th>
            <th className="ui-num" scope="col">Games</th>
          </tr>
        </thead>
        <tbody>
          {benchmarks.metrics.map((metric) => (
            <tr key={metric.key}>
              <th scope="row">{benchmarkMetricLabel(metric.key)}</th>
              <td className="ui-num" data-label="Your median">
                {formatBenchmarkValue(metric.key, metric.medianValue)}
              </td>
              <td className="an-cell-full" data-label="Better than">
                {metric.percentile === null ? (
                  <span className="ui-muted">
                    Not enough data ({formatCount(metric.games)} of {benchmarks.minimumGames} games)
                  </span>
                ) : (
                  <PercentileBar percentile={metric.percentile} />
                )}
              </td>
              <td className="ui-num" data-label="Games">
                {formatCount(metric.games)}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/**
 * Personal benchmarks (#165): the median of OpenDota's per-game percentiles over the newest 10, 20 or 50 games. Loads
 * on its own and drops a stale answer when the window changes.
 */
export function PersonalBenchmarksPanel({
  filters,
  refreshVersion
}: Readonly<{ filters: PersonalAnalyticsFilters; refreshVersion: number }>) {
  const [gameWindow, setGameWindow] = useState<BenchmarkWindow>(20);
  const filterKey = personalAnalyticsFilterKey(filters);
  const resource = useAnalyticsResource({
    enabled: true,
    errorMessage: personalAnalyticsErrorMessage,
    key: `${gameWindow}|${filterKey}|${refreshVersion}`,
    load: (signal) => getPersonalBenchmarks(gameWindow, filters, signal)
  });
  const benchmarks = resource.data;

  const windowSwitch = (
    <fieldset aria-label="Games to use" className="ui-segmented">
      {benchmarkWindows.map((option) => (
        <button
          aria-pressed={option === gameWindow}
          className={option === gameWindow ? "ui-segment is-active" : "ui-segment"}
          key={option}
          onClick={() => setGameWindow(option)}
          type="button"
        >
          Last {option}
        </button>
      ))}
    </fieldset>
  );

  function renderBenchmarks() {
    if (resource.status === "error") {
      return <PanelError message={resource.error ?? personalAnalyticsErrorMessage(null)} onRetry={resource.reload} />;
    }
    if (!benchmarks) return <PanelLoading label="Loading benchmarks" />;
    if (benchmarks.state === "EMPTY") {
      return (
        <div data-testid="personal-benchmarks-empty">
          <EmptyState
            detail={filterKey === "?"
              ? "OpenDota adds benchmarks to parsed games. Import your recent matches, then check again."
              : "Try a wider time range or reset the filters to see benchmarks from more games."}
            title={filterKey === "?" ? "None of your games has benchmarks yet." : "No benchmark data for the selected filters."}
          />
        </div>
      );
    }
    return (
      <>
        {benchmarks.state === "INSUFFICIENT_DATA" && (
          <StateNote
            title={`Only ${benchmarks.gamesInWindow} of your games have benchmarks; at least ${benchmarks.minimumGames} are needed for a percentile.`}
          />
        )}
        <p className="ui-muted an-bench-note" data-testid="personal-benchmarks-sample">
          {benchmarks.gamesInWindow} games used
          {benchmarks.gamesWithoutBenchmarks > 0
            ? ` · ${benchmarks.gamesWithoutBenchmarks} older or unparsed games have no benchmarks`
            : ""}
          . Group: {benchmarks.cohort.charAt(0).toLowerCase() + benchmarks.cohort.slice(1)}.
        </p>
        <PersonalBenchmarksTable benchmarks={benchmarks} />
      </>
    );
  }

  return (
    <Section
      action={benchmarks ? <StateBadge state={benchmarks.state} /> : undefined}
      description="How your games compare with everyone on the same hero. Each game's percentile comes from OpenDota; this shows the middle one."
      title="Benchmarks"
    >
      <div className="an-bench-head">{windowSwitch}</div>
      {renderBenchmarks()}
    </Section>
  );
}

function TeamBenchmarksTable({ benchmarks, metricKey }: Readonly<{ benchmarks: TeamBenchmarks; metricKey: string }>) {
  return (
    <div className="ui-card ui-card-flush ui-table-wrap">
      <table className="ui-table an-table an-stack an-stack-wide" data-testid="team-benchmarks">
        <thead>
          <tr>
            <th scope="col">Player</th>
            <th className="ui-num" scope="col">Games</th>
            <th className="ui-num" scope="col">Value</th>
            <th className="ui-num" scope="col">Group median</th>
            <th scope="col">Better than</th>
          </tr>
        </thead>
        <tbody>
          {benchmarks.players.map((player) => {
            const metric = player.metrics.find((item) => item.key === metricKey);
            return (
              <tr key={player.profileId}>
                <th scope="row">
                  {player.displayName}
                  <span className="ui-muted an-bench-position"> · {benchmarkPositionName(player.position)}</span>
                  {player.currentMember ? null : <span className="ui-pill an-bench-pill">Former</span>}
                </th>
                <td className="ui-num" data-label="Games">
                  {formatCount(player.games)}
                </td>
                <td className="ui-num" data-label="Value">
                  {formatBenchmarkValue(metricKey, metric?.value ?? null)}
                </td>
                <td className="ui-num" data-label="Group median">
                  {formatBenchmarkValue(metricKey, metric?.cohortMedian ?? null)}
                </td>
                <td className="an-cell-full" data-label="Better than">
                  {metric && metric.percentile !== null ? (
                    <>
                      <PercentileBar percentile={metric.percentile} />
                      <span className="ui-muted an-bench-cohort">
                        {" "}
                        of {metric.cohortSize} {benchmarkPositionName(player.position)}
                      </span>
                    </>
                  ) : (
                    <span className="ui-muted">Not enough data</span>
                  )}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/**
 * Team benchmarks (#165): the team's players against everyone at the same position in the scope, with mid-rank
 * percentiles. Uses the tournament and time filters only.
 */
export function TeamBenchmarksPanel({
  enabled = true,
  filters,
  teamId
}: Readonly<{ enabled?: boolean; filters: TeamAnalyticsFilters; teamId: string }>) {
  const [metricKey, setMetricKey] = useState("gold_per_min");
  const scoped: TeamAnalyticsFilters = { ...filters, heroId: undefined };
  const resource = useAnalyticsResource({
    enabled,
    errorMessage: teamBenchmarksErrorMessage,
    key: `team-benchmarks-${teamId}${teamAnalyticsQuery(scoped)}`,
    load: (signal) => getTeamBenchmarks(teamId, scoped, signal)
  });
  const benchmarks = resource.data;
  const metricKeys = benchmarks?.players[0]?.metrics.map((metric) => metric.key) ?? [];

  function renderBenchmarks() {
    if (resource.status === "error") {
      return <PanelError message={resource.error ?? teamBenchmarksErrorMessage(null)} onRetry={resource.reload} />;
    }
    if (!benchmarks) return <PanelLoading label="Loading benchmarks" />;
    if (benchmarks.players.length === 0) {
      return (
        <div data-testid="team-benchmarks-empty">
          <EmptyState
            detail={`A player needs at least ${benchmarks.minimumGames} games at one position, and a group at least ${benchmarks.minimumCohort} players.`}
            title="Not enough games for benchmarks."
          />
        </div>
      );
    }
    return (
      <>
        <div className="an-bench-head">
          <label className="ui-field an-bench-metric">
            <span className="ui-label">Metric</span>
            <select className="ui-input" onChange={(event) => setMetricKey(event.target.value)} value={metricKey}>
              {metricKeys.map((key) => (
                <option key={key} value={key}>
                  {benchmarkMetricLabel(key)}
                </option>
              ))}
            </select>
          </label>
          <p className="ui-muted an-bench-note" data-testid="team-benchmarks-cohort">
            Group: {benchmarks.cohort.charAt(0).toLowerCase() + benchmarks.cohort.slice(1)}.
          </p>
        </div>
        <TeamBenchmarksTable benchmarks={benchmarks} metricKey={metricKey} />
      </>
    );
  }

  return (
    <Section
      description="Each player against everyone who played the same position, with their own games as the group."
      title="Benchmarks by position"
    >
      {renderBenchmarks()}
    </Section>
  );
}

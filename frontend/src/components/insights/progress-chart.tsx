"use client";

import { useId } from "react";

import type { PersonalProgress, ProgressPeriod } from "@/lib/insight-data";
import { gamesText, windowText } from "@/lib/insight-model";
import { changeText, lineSegments, metrics, metricText, reading, segmentDirection, seriesMean, type ProgressMetric } from "@/lib/personal-progress";

const monthFormat = new Intl.DateTimeFormat("en", { month: "short", year: "numeric", timeZone: "UTC" });

function periodText(point: ProgressPeriod, mode: keyof PersonalProgress) {
  return mode === "months" ? monthFormat.format(new Date(point.from)) : windowText(point);
}

function chartScale(values: (number | null)[], metric: ProgressMetric) {
  const present = values.filter((value): value is number => value !== null);
  const high = Math.max(...present);
  const low = Math.min(...present);
  const padding = Math.max((high - low) * 0.18, high * 0.06, 0.1);
  const min = metric === "winRate" ? 0 : Math.max(0, low - padding);
  const max = metric === "winRate" ? 100 : high + padding;
  const y = (value: number) => 100 - 100 * (value - min) / (max - min);
  return { min, max, y };
}

/** Points occupy equal slots, including months separated by a break in play. */
function x(i: number, count: number) {
  return 100 * (i + 0.5) / count;
}

function SeriesLines({ values, y, fillId, metric }: Readonly<{
  metric: ProgressMetric;
  values: (number | null)[];
  y: (value: number) => number;
  fillId?: string;
}>) {
  return (
    <svg aria-hidden="true" focusable="false" className="ip-lines" viewBox="0 0 100 100" preserveAspectRatio="none">
      {fillId ? (
        <defs>
          <linearGradient id={fillId} x1="0" x2="0" y1="0" y2="1">
            <stop offset="0%" stopColor="currentColor" stopOpacity=".10" />
            <stop offset="100%" stopColor="currentColor" stopOpacity=".01" />
          </linearGradient>
        </defs>
      ) : null}
      {lineSegments(values).map((part) => {
        const path = part.map((i) => `${x(i, values.length)},${y(values[i] ?? 0)}`);
        const start = x(part[0], values.length);
        const end = x(part.at(-1) ?? part[0], values.length);
        return (
          <g key={start}>
            {fillId ? <path d={`M${start},100 L${path.join(" L")} L${end},100 Z`} fill={`url(#${fillId})`} /> : null}
            {part.slice(1).map((i, offset) => (
              <path key={i} d={`M${path[offset]} L${path[offset + 1]}`}
                data-trend={segmentDirection(metric, values[i], values[i - 1])}
                vectorEffect="non-scaling-stroke" fill="none" stroke="currentColor" strokeWidth="2.5" strokeLinecap="round" />
            ))}
          </g>
        );
      })}
    </svg>
  );
}

export function HeroSparkline({ points, metric }: Readonly<{ points: ProgressPeriod[]; metric: ProgressMetric }>) {
  const values = points.map((point) => reading(point, metric).value);
  if (!lineSegments(values).some((part) => part.length > 1)) {
    return null;
  }
  return <span className="ip-spark"><SeriesLines values={values} y={chartScale(values, metric).y} metric={metric} /></span>;
}

function pointLabel(point: ProgressPeriod, mode: keyof PersonalProgress, metric: ProgressMetric) {
  const sample = reading(point, metric);
  return `${periodText(point, mode)}, ${gamesText(point.games)}, ${metrics[metric].label} ${metricText(metric, sample.value)}`;
}

function seriesDescription(mode: keyof PersonalProgress, count: number) {
  if (mode === "months") {
    return "Up to 24 active months in UTC. Months without games are skipped.";
  }
  return count === 1 ? "One group of consecutive games." : `${count} non-overlapping groups of consecutive games.`;
}

export function ProgressChart({ points, mode, metric, picked, onPick }: Readonly<{
  points: ProgressPeriod[];
  mode: keyof PersonalProgress;
  metric: ProgressMetric;
  picked: number | null;
  onPick: (index: number) => void;
}>) {
  const fillId = useId();
  const samples = points.map((point) => reading(point, metric));
  const values = samples.map((sample) => sample.value);
  const mean = seriesMean(samples);
  if (mean === null) {
    return null;
  }
  const index = Math.min(picked ?? points.length - 1, points.length - 1);
  const point = points[index];
  const sample = samples[index];
  const change = changeText(metric, sample.value, values[index - 1]);
  const trend = segmentDirection(metric, sample.value, values[index - 1]);
  const previous = mode === "months" ? "previous active month" : "previous group";
  const { min, max, y } = chartScale(values, metric);
  const axis = (position: number) => (max - (max - min) * position).toFixed(max - min < 5 ? 2 : 0);
  return (
    <figure className="ip-figure" data-testid="progress-chart">
      <figcaption className="ip-readout">
        <div aria-live="polite">
          <strong>{metricText(metric, sample.value)}</strong>
          <span>{periodText(point, mode)} · {point.wins}W {point.games - point.wins}L</span>
          {change ? <span data-trend={trend}>{change} vs {previous}</span> : null}
          {sample.games !== point.games ? <span>Measured in {sample.games} of {point.games} games</span> : null}
        </div>
        <span className="ip-mean">Period average {metricText(metric, mean)}</span>
      </figcaption>
      <div className="ip-plot">
        {[0, 0.25, 0.5, 0.75, 1].map((level) => (
          <span className="ip-gridline" aria-hidden="true" key={level} style={{ top: `${level * 100}%` }}>
            <span>{axis(level)}{metric === "winRate" ? "%" : ""}</span>
          </span>
        ))}
        <span className="ip-baseline" style={{ top: `${y(mean)}%` }} />
        <SeriesLines values={values} y={y} fillId={fillId} metric={metric} />
        {points.map((period, i) => {
          const value = values[i];
          return (
            <button type="button" className="ip-point" key={`${period.from}-${i}`}
              data-trend={segmentDirection(metric, value, values[i - 1])}
              aria-pressed={i === index} aria-label={pointLabel(period, mode, metric)}
              onMouseEnter={() => onPick(i)} onClick={() => onPick(i)} onFocus={() => onPick(i)}>
              {value !== null ? <span style={{ top: `${y(value)}%` }} /> : null}
            </button>
          );
        })}
      </div>
      <div className="ip-axis" aria-hidden="true">
        <span>{monthFormat.format(new Date(points[0].from))}</span>
        <span>{mode === "months" ? "Active months" : "Oldest → newest"}</span>
        <span>{monthFormat.format(new Date((points.at(-1) ?? points[0]).to))}</span>
      </div>
      {points.length > 1 ? (
        <div className="ip-legend">
          <span data-trend="improved">Improved</span>
          <span data-trend="declined">Declined</span>
          <span data-trend="steady">Unchanged</span>
          {metric === "deathsPerTen" ? <span>Fewer deaths are better.</span> : null}
        </div>
      ) : null}
      <p className="ui-muted ip-footnote">
        {metrics[metric].help}. {seriesDescription(mode, points.length)}
        {" "}Select a point for the dates and sample.
      </p>
    </figure>
  );
}

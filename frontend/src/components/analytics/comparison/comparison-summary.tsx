import "@/components/analytics/comparison/comparison.css";

import type { ReactNode } from "react";

import { EmptyState } from "@/components/ui/ui";
import type { ComparisonSide, ComparisonSummary } from "@/lib/analytics-data";

export type Series = "A" | "B";

/** The coloured A or B mark that ties every number to its side. */
export function SeriesMark({ series }: Readonly<{ series: Series }>) {
  return (
    <span aria-label={`Series ${series}`} className={`cmp-series cmp-${series.toLowerCase()}`}>
      {series}
    </span>
  );
}

export function formatMetric(value: number | null | undefined, digits = 1, suffix = "") {
  return typeof value === "number" && Number.isFinite(value) ? `${value.toFixed(digits)}${suffix}` : "—";
}

export function formatDelta(value: number | null | undefined, digits = 1, suffix = "") {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    return "—";
  }

  const rounded = Number(value.toFixed(digits));
  return `${rounded > 0 ? "+" : ""}${rounded.toFixed(digits)}${suffix}`;
}

/** Which side a difference (A minus B) favours, as a CSS class; none when equal or unknown. */
export function leadClass(delta: number | null | undefined, lowerIsBetter = false) {
  if (typeof delta !== "number" || !Number.isFinite(delta) || delta === 0) {
    return undefined;
  }

  return (delta > 0) !== lowerIsBetter ? "cmp-lead-a" : "cmp-lead-b";
}

const SIDE_STATE_LABEL: Record<ComparisonSide["state"], string> = {
  EMPTY: "No games",
  INSUFFICIENT_DATA: "Small sample",
  OK: "Enough games"
};

function SideCard({ side }: Readonly<{ side: ComparisonSide }>) {
  const series = side.series.toLowerCase();

  return (
    <article className={`ui-card cmp-side cmp-${series}`} data-state={side.state} data-testid={`comparison-side-${series}`}>
      <div className="cmp-side-head">
        <SeriesMark series={side.series} />
        <strong>{side.name}</strong>
      </div>
      <div className="cmp-side-sample">
        <span>
          <strong>{side.eligibleGames.toLocaleString("en-US")}</strong> {side.eligibleGames === 1 ? "game" : "games"}
        </span>
        <span className={side.state === "OK" ? "ui-pill ui-pill-ok" : "ui-pill"}>
          {SIDE_STATE_LABEL[side.state]}
        </span>
      </div>
      {side.state === "INSUFFICIENT_DATA" ? (
        <p className="ui-muted">At least {side.minimumGames} games are needed for a fair comparison.</p>
      ) : null}
      {side.unknownOutcomeGames > 0 ? (
        <p className="ui-muted">
          {side.unknownOutcomeGames} {side.unknownOutcomeGames === 1 ? "game" : "games"} without a result left out.
        </p>
      ) : null}
    </article>
  );
}

/**
 * The scope both sides use, each side's own sample, and whether they can be compared. EMPTY and NOT_COMPARABLE show
 * an empty state here; callers render their metric sections only when {@link isComparable} is true.
 */
export function ComparisonSummaryBlock({ summary }: Readonly<{ summary: ComparisonSummary }>) {
  return (
    <div className="cmp-stack" data-status={summary.status} data-testid="comparison-summary">
      <p className="cmp-scope ui-muted" data-testid="comparison-scope">
        <span className="ui-pill">{scopeLabel(summary.scope.kind)}</span>
        {summary.scope.description}
      </p>
      <div className="cmp-sides">
        <SideCard side={summary.sideA} />
        <SideCard side={summary.sideB} />
      </div>
      {summary.status === "EMPTY" ? (
        <EmptyState
          detail="Try a wider time range or another tournament."
          title="No games for either side in this scope."
        />
      ) : null}
      {summary.status === "NOT_COMPARABLE" ? (
        <EmptyState detail="Both sides need games in the same scope to be compared." title={summary.message} />
      ) : null}
      {summary.status === "INSUFFICIENT_DATA" ? (
        <div className="ui-card an-note" data-testid="comparison-insufficient">
          <strong>Small sample</strong>
          <p className="ui-muted"><output>{summary.message} The numbers are shown, but read them with care.</output></p>
        </div>
      ) : null}
    </div>
  );
}

export function isComparable(summary: ComparisonSummary | null) {
  return summary === null || summary.status === "COMPARABLE" || summary.status === "INSUFFICIENT_DATA";
}

function scopeLabel(kind: string) {
  switch (kind) {
    case "SHARED_TEAM":
      return "Shared team";
    case "ADMIN":
      return "Admin";
    default:
      return "Public";
  }
}

export interface ABMetricRow {
  a: number | null | undefined;
  b: number | null | undefined;
  delta: number | null | undefined;
  digits?: number;
  label: string;
  lowerIsBetter?: boolean;
  suffix?: string;
}

/** Metric | A | B | difference (A − B). The side ahead gets its series colour in the difference column. */
export function ABMetricTable({
  caption,
  nameA,
  nameB,
  rows,
  testId
}: Readonly<{
  caption?: ReactNode;
  nameA: string;
  nameB: string;
  rows: ABMetricRow[];
  testId?: string;
}>) {
  return (
    <>
      <div className="ui-card ui-card-flush ui-table-wrap" data-testid={testId}>
        <table className="ui-table cmp-table an-stack">
          {caption ? <caption className="an-caption">{caption}</caption> : null}
          <thead>
            <tr>
              <th scope="col">Metric</th>
              <th className="ui-num cmp-a" scope="col">
                <span className="cmp-th">
                  <SeriesMark series="A" />
                  {nameA}
                </span>
              </th>
              <th className="ui-num cmp-b" scope="col">
                <span className="cmp-th">
                  <SeriesMark series="B" />
                  {nameB}
                </span>
              </th>
              <th className="ui-num" scope="col">
                A − B
              </th>
            </tr>
          </thead>
          <tbody>
            {rows.map((row) => (
              <tr key={row.label}>
                <th scope="row">{row.label}</th>
                <td className="ui-num" data-label={`A · ${nameA}`}>
                  {formatMetric(row.a, row.digits ?? 1, row.suffix)}
                </td>
                <td className="ui-num" data-label={`B · ${nameB}`}>
                  {formatMetric(row.b, row.digits ?? 1, row.suffix)}
                </td>
                <td className={`ui-num ${leadClass(row.delta, row.lowerIsBetter) ?? ""}`} data-label="A − B">
                  {formatDelta(row.delta, row.digits ?? 1, row.suffix)}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
      <p className="cmp-delta-legend">
        A − B: <span className="cmp-lead-a">green</span> means {nameA} is ahead, <span className="cmp-lead-b">red</span> means{" "}
        {nameB} is ahead. For deaths, lower is better.
      </p>
    </>
  );
}

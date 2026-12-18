"use client";

import { useState } from "react";

import {
  formatChange,
  formatCount,
  formatDecimal,
  formatRate,
  formatRecord,
  formatWhole,
  sideLabel
} from "@/components/analytics/personal/personal-analytics-format";
import {
  insufficientTitle,
  PanelError,
  PanelLoading,
  StateBadge,
  StateNote
} from "@/components/analytics/personal/personal-panel-states";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type { PersonalFormSlice, PersonalFormWindow, PersonalRecentForm } from "@/lib/personal-analytics-data";

const WINDOW_SIZES = [5, 10, 20] as const;
type WindowSize = (typeof WINDOW_SIZES)[number];

export function ResultStrip({ results, size }: Readonly<{ results: PersonalFormSlice["results"]; size: number }>) {
  const label = results.length === 0 ? "No games" : `Newest first: ${results.map((result) => (result === "W" ? "win" : "loss")).join(", ")}`;

  return (
    <ol aria-label={label} className="an-strip" data-testid="personal-form-strip">
      {results.map((result, index) => (
        <li className={result === "W" ? "is-win" : "is-loss"} key={`${index}-${result}`}>
          {result}
        </li>
      ))}
      {Array.from({ length: Math.max(0, size - results.length) }, (_, index) => (
        <li aria-hidden="true" className="is-missing" key={`missing-${index}`} />
      ))}
    </ol>
  );
}

function WindowView({ formWindow }: Readonly<{ formWindow: PersonalFormWindow }>) {
  const { comparable, complete, current, previous, size } = formWindow;

  return (
    <div className="an-form-window" data-testid="personal-form-window">
      <div className="an-form-sample">
        <span className="ui-mono" data-testid="personal-form-sample">
          {formatCount(current.games)} of {size} games
        </span>
        {complete ? null : (
          <span className="ui-pill ui-pill-warn" data-testid="personal-form-incomplete">
            Not enough games for a {size}-game window
          </span>
        )}
      </div>
      <ResultStrip results={current.results} size={size} />

      <div className="ui-table-wrap">
        <table className="ui-table an-table an-form-table an-stack">
          <thead>
            <tr>
              <th scope="col">Last {size}</th>
              <th className="ui-num" scope="col">Now</th>
              {comparable ? (
                <>
                  <th className="ui-num" scope="col">Previous {size}</th>
                  <th className="ui-num" scope="col">Change</th>
                </>
              ) : null}
            </tr>
          </thead>
          <tbody>
            <tr>
              <th scope="row">W–L</th>
              <td className="ui-num" data-label="Now">
                {formatRecord(current.wins, current.losses)}
              </td>
              {comparable ? (
                <>
                  <td className="ui-num" data-label={`Previous ${size}`}>
                    {formatRecord(previous.wins, previous.losses)}
                  </td>
                  <td className="ui-num" />
                </>
              ) : null}
            </tr>
            <tr>
              <th scope="row">Win rate</th>
              <td className="ui-num" data-label="Now">
                {formatRate(current.winRate)}
              </td>
              {comparable ? (
                <>
                  <td className="ui-num" data-label={`Previous ${size}`}>
                    {formatRate(previous.winRate)}
                  </td>
                  <td className="ui-num" data-label="Change" data-testid="personal-form-change">
                    {formatChange(current.winRate, previous.winRate, 1, " pp")}
                  </td>
                </>
              ) : null}
            </tr>
            <tr>
              <th scope="row">KDA</th>
              <td className="ui-num" data-label="Now">
                {formatDecimal(current.kda)}
              </td>
              {comparable ? (
                <>
                  <td className="ui-num" data-label={`Previous ${size}`}>
                    {formatDecimal(previous.kda)}
                  </td>
                  <td className="ui-num" data-label="Change">
                    {formatChange(current.kda, previous.kda, 2)}
                  </td>
                </>
              ) : null}
            </tr>
            <tr>
              <th scope="row">GPM / XPM</th>
              <td className="ui-num" data-label="Now">
                {formatWhole(current.avgGpm)} / {formatWhole(current.avgXpm)}
              </td>
              {comparable ? (
                <>
                  <td className="ui-num" data-label={`Previous ${size}`}>
                    {formatWhole(previous.avgGpm)} / {formatWhole(previous.avgXpm)}
                  </td>
                  <td className="ui-num" data-label="Change">
                    {formatChange(current.avgGpm, previous.avgGpm, 0)} / {formatChange(current.avgXpm, previous.avgXpm, 0)}
                  </td>
                </>
              ) : null}
            </tr>
          </tbody>
        </table>
      </div>
      {comparable ? null : (
        <p className="ui-muted">
          No comparison yet: DotaOps compares only when both this and the previous {size} games are complete.
        </p>
      )}
    </div>
  );
}

/** Radiant vs Dire over all games in the filter, in the same card and table style as the window above. */
function SplitsTable({ splits }: Readonly<{ splits: PersonalRecentForm["splits"] }>) {
  return (
    <div className="an-subsection" data-testid="personal-splits">
      <div>
        <h3 className="ui-section-title">Splits</h3>
        <p className="ui-section-desc">All games in the filter, Radiant against Dire.</p>
      </div>
      <div className="ui-card an-form-card">
        <div className="ui-table-wrap">
          <table className="ui-table an-table an-form-table an-stack">
            <thead>
              <tr>
                <th scope="col">Side</th>
                <th className="ui-num" scope="col">Games</th>
                <th className="ui-num" scope="col">W–L</th>
                <th className="ui-num" scope="col">Win rate</th>
                <th className="ui-num" scope="col">KDA</th>
              </tr>
            </thead>
            <tbody>
              {splits.side.map((row) => (
                <tr data-testid={`personal-split-${row.key}`} key={row.key}>
                  <th scope="row">
                    {sideLabel[row.key]}
                    {row.insufficient ? <span className="ui-pill ui-pill-warn an-split-flag">Not enough games</span> : null}
                  </th>
                  <td className="ui-num" data-label="Games">
                    {formatCount(row.games)}
                  </td>
                  <td className="ui-num" data-label="W–L">
                    {formatRecord(row.wins, row.losses)}
                  </td>
                  <td className="ui-num" data-label="Win rate">
                    {formatRate(row.winRate)}
                  </td>
                  <td className="ui-num" data-label="KDA">
                    {formatDecimal(row.kda)}
                  </td>
                </tr>
              ))}
            </tbody>
          </table>
        </div>
        {splits.sideUnknownGames ? (
          <p className="ui-muted">
            {splits.sideUnknownGames} {splits.sideUnknownGames === 1 ? "game has" : "games have"} no known side.
          </p>
        ) : null}
      </div>
    </div>
  );
}

function FormBody({ form, size }: Readonly<{ form: PersonalRecentForm; size: WindowSize }>) {
  const formWindow = form.windows.find((candidate) => candidate.size === size) ?? null;

  return (
    <>
      {form.state === "INSUFFICIENT_DATA" ? (
        <StateNote title={insufficientTitle(form.totalGames, form.minimumSample)}>
          <p>The results below are raw; no trend is shown.</p>
        </StateNote>
      ) : null}
      {form.state === "PARTIAL" ? (
        <StateNote title="Some games are left out of recent form.">
          <p>Games without a played time can&apos;t be ordered. The snapshot&apos;s coverage lists what is missing.</p>
        </StateNote>
      ) : null}

      <div className="ui-card an-form-card">
        {formWindow ? <WindowView formWindow={formWindow} /> : <p className="ui-muted">No data for the last {size} games.</p>}
      </div>

      <SplitsTable splits={form.splits} />
    </>
  );
}

/**
 * Recent form (#164): the newest 5/10/20 games, a change against the previous window only when both are complete,
 * and side/context splits that say when a split is too small. Independent of the snapshot.
 */
export function PersonalFormPanel({ resource }: Readonly<{ resource: AnalyticsResource<PersonalRecentForm> }>) {
  const [size, setSize] = useState<WindowSize>(5);
  const form = resource.data;

  function body() {
    if (resource.status === "error") {
      return <PanelError message={resource.error ?? "This couldn't be loaded."} onRetry={resource.reload} />;
    }

    if (!form) {
      return <PanelLoading label="Loading your recent form" />;
    }

    switch (form.state) {
      case "EMPTY":
        return <p className="ui-muted">No games to show recent form for.</p>;
      case "INSUFFICIENT_DATA":
      case "PARTIAL":
      case "OK":
        return <FormBody form={form} size={size} />;
    }
  }

  return (
    <section aria-busy={resource.status === "loading"} className="ui-section" data-testid="personal-form">
      <div className="ui-section-head">
        <div>
          <h2 className="ui-section-title">
            Recent form {form && resource.status !== "error" && form.state !== "OK" ? <StateBadge state={form.state} /> : null}
          </h2>
          <p className="ui-section-desc">Your newest games with a known played time, compared with the games just before them.</p>
        </div>
        <fieldset aria-label="Window size" className="ui-segmented an-form-sizes">
          {WINDOW_SIZES.map((option) => (
            <button
              aria-pressed={option === size}
              className={option === size ? "ui-segment is-active" : "ui-segment"}
              key={option}
              onClick={() => setSize(option)}
              type="button"
            >
              Last {option}
            </button>
          ))}
        </fieldset>
      </div>
      {body()}
    </section>
  );
}

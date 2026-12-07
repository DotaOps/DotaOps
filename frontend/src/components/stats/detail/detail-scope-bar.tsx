"use client";

import { RotateCcw, X } from "lucide-react";

import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type { DetailScopeCounts } from "@/lib/public-detail-data";
import { detailScopeCountText, detailScopeText, patchLabel } from "@/lib/public-detail-model";
import {
  detailRangeText,
  hasDetailScope,
  withDetailScope,
  withoutDetailScope,
  type DetailKind,
  type DetailUrlState
} from "@/lib/public-detail-scope";
import type { StatsFilterOptions } from "@/lib/public-stats-data";

function ScopeSelect({
  allLabel,
  disabled,
  label,
  onChange,
  options,
  unknownLabel,
  value
}: Readonly<{
  allLabel: string;
  disabled: boolean;
  label: string;
  onChange: (value: string | null) => void;
  options: ReadonlyArray<{ id: string; label: string }>;
  unknownLabel: string;
  value: string | null;
}>) {
  const known = value === null || options.some((option) => option.id === value);

  return (
    <label className="dt-field">
      <span className="ui-label">{label}</span>
      <select
        className="ui-input"
        disabled={disabled}
        onChange={(event) => onChange(event.target.value || null)}
        value={value ?? ""}
      >
        <option value="">{allLabel}</option>
        {known ? null : <option value={value ?? ""}>{unknownLabel}</option>}
        {options.map((option) => (
          <option key={option.id} value={option.id}>
            {option.label}
          </option>
        ))}
      </select>
    </label>
  );
}

/**
 * The scope of a detail page: which games its numbers and its games list count. The visitor picks a tournament and a
 * patch, and can clear a time range that came with the link (the page has no date fields; /stats has them). Every
 * change reloads the numbers and the games.
 */
export function DetailScopeBar({
  busy,
  counts,
  filters,
  kind,
  navigate,
  rangeDropped,
  state
}: Readonly<{
  busy: boolean;
  counts: DetailScopeCounts | null;
  filters: AnalyticsResource<StatsFilterOptions>;
  kind: DetailKind;
  navigate: (next: DetailUrlState) => void;
  rangeDropped: boolean;
  state: DetailUrlState;
}>) {
  const options = filters.data;
  const listsUnavailable = filters.status === "error" || (filters.status !== "loading" && !options);
  const tournament = options?.tournaments.find((entry) => entry.id === state.tournamentId) ?? null;
  const patch = options?.patches.find((entry) => entry.id === state.patchId) ?? null;
  const range = detailRangeText(state);
  const countText = counts ? detailScopeCountText(kind, counts) : null;
  const scopeText = detailScopeText(state, {
    patch: patch ? patchLabel(patch) : null,
    tournament: tournament?.title ?? null
  });

  return (
    <section aria-busy={busy || undefined} aria-label="Scope" className="dt-scope">
      <p className="dt-scope-text">
        <span className="dt-scope-label">Scope</span>
        <span className="dt-scope-value">{scopeText}</span>
        {countText ? <span className="ui-muted dt-scope-count">{countText}</span> : null}
        {busy ? <span className="ui-muted dt-scope-count">Loading…</span> : null}
      </p>

      <div className="dt-scope-fields">
        <ScopeSelect
          allLabel="All tournaments"
          disabled={listsUnavailable && !state.tournamentId}
          label="Tournament"
          onChange={(tournamentId) => navigate(withDetailScope(state, { tournamentId }))}
          options={(options?.tournaments ?? []).map((entry) => ({ id: entry.id, label: entry.title }))}
          unknownLabel="Selected tournament"
          value={state.tournamentId}
        />
        <ScopeSelect
          allLabel="All patches"
          disabled={listsUnavailable && state.patchId === null}
          label="Patch"
          onChange={(patchId) => navigate(withDetailScope(state, { patchId: patchId === null ? null : Number(patchId) }))}
          options={(options?.patches ?? []).map((entry) => ({ id: String(entry.id), label: patchLabel(entry) }))}
          unknownLabel={state.patchId === null ? "Selected patch" : `Patch id ${state.patchId}`}
          value={state.patchId === null ? null : String(state.patchId)}
        />
        {range ? (
          <span className="dt-chip" title="Only games in this time range (UTC days, both included)">
            <span className="dt-chip-text">Dates: {range}</span>
            <button
              aria-label="Clear the time range"
              className="dt-chip-remove"
              onClick={() => navigate(withDetailScope(state, { from: null, to: null }))}
              title="Clear the time range"
              type="button"
            >
              <X aria-hidden="true" size={14} />
            </button>
          </span>
        ) : null}
        {hasDetailScope(state) ? (
          <button
            className="ui-button ui-button-ghost ui-button-sm dt-scope-reset"
            onClick={() => navigate(withoutDetailScope(state))}
            type="button"
          >
            <RotateCcw aria-hidden="true" size={14} />
            All games
          </button>
        ) : null}
      </div>

      {rangeDropped ? (
        <p className="ui-muted dt-scope-note" role="note">
          The link&apos;s time range ended before it started, so it is not used.
        </p>
      ) : null}
      {listsUnavailable ? (
        <p className="ui-muted dt-scope-note">
          The tournament and patch lists couldn&apos;t be loaded.{" "}
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={filters.reload} type="button">
            Try again
          </button>
        </p>
      ) : null}
    </section>
  );
}

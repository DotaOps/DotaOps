"use client";

import { useState } from "react";

import {
  DEFAULT_ANALYTICS_FILTERS,
  hasActiveFilters,
  type AnalyticsRange,
  type AnalyticsUrlFilters
} from "@/lib/analytics-url-state";
import { classNames } from "@/lib/utils";

export interface AnalyticsTabItem<Tab extends string> {
  id: Tab;
  label: string;
}

export function AnalyticsTabs<Tab extends string>({
  active,
  onChange,
  tabs
}: Readonly<{
  active: Tab;
  onChange: (tab: Tab) => void;
  tabs: readonly AnalyticsTabItem<Tab>[];
}>) {
  return (
    <div aria-label="Analytics sections" className="ui-segmented an-tabs" role="tablist">
      {tabs.map((tab) => (
        <button
          aria-selected={active === tab.id}
          className={classNames("ui-segment", active === tab.id && "is-active")}
          key={tab.id}
          onClick={() => onChange(tab.id)}
          role="tab"
          type="button"
        >
          {tab.label}
        </button>
      ))}
    </div>
  );
}

export interface FilterOption {
  id: string;
  label: string;
}

const RANGE_LABELS: Record<AnalyticsRange, string> = {
  "30d": "Last 30 days",
  "90d": "Last 90 days",
  all: "All time",
  custom: "Custom range"
};

const RANGE_ORDER: readonly AnalyticsRange[] = ["all", "30d", "90d", "custom"];

const DAY_MS = 86_400_000;

function pad(value: number) {
  return String(value).padStart(2, "0");
}

/** A UTC instant as the viewer's local date (yyyy-mm-dd) for a date input. */
function localDateOf(instant: string | null, shiftDays = 0) {
  if (!instant) {
    return "";
  }

  const date = new Date(new Date(instant).getTime() + shiftDays * DAY_MS);
  return Number.isNaN(date.getTime()) ? "" : `${date.getFullYear()}-${pad(date.getMonth() + 1)}-${pad(date.getDate())}`;
}

/** Local midnight of a yyyy-mm-dd date as a UTC instant, optionally a day later (the range is half-open). */
function instantOfLocalDate(value: string, nextDay: boolean) {
  if (!/^\d{4}-\d{2}-\d{2}$/.test(value)) {
    return null;
  }

  const [year, month, day] = value.split("-").map(Number);
  const date = new Date(year, month - 1, day + (nextDay ? 1 : 0));
  return Number.isNaN(date.getTime()) ? null : date.toISOString();
}

function SelectWithCurrent({
  allLabel,
  label,
  onChange,
  options,
  value
}: Readonly<{
  allLabel: string;
  label: string;
  onChange: (value: string | null) => void;
  options: FilterOption[];
  value: string | null;
}>) {
  const known = value === null || options.some((option) => option.id === value);

  return (
    <label className="an-filter-field">
      <span className="ui-label">{label}</span>
      <select className="ui-input" onChange={(event) => onChange(event.target.value || null)} value={value ?? ""}>
        <option value="">{allLabel}</option>
        {known ? null : <option value={value ?? ""}>Selected {label.toLowerCase()}</option>}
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
 * One row of filters under the tabs. Changes apply at once and are written to the URL by the caller. The custom
 * range is picked as local dates and stored as UTC instants, `to` exclusive.
 */
export function AnalyticsFilterBar({
  filters,
  onChange,
  teams,
  tournaments
}: Readonly<{
  filters: AnalyticsUrlFilters;
  onChange: (filters: AnalyticsUrlFilters) => void;
  /** Omit both to show only the time range. */
  teams?: FilterOption[];
  tournaments?: FilterOption[];
}>) {
  const [customOpen, setCustomOpen] = useState(filters.range === "custom");
  const showCustom = customOpen || filters.range === "custom";
  const rangeValue: AnalyticsRange = showCustom ? "custom" : filters.range;

  function changeRange(range: AnalyticsRange) {
    if (range === "custom") {
      setCustomOpen(true);
      return;
    }

    setCustomOpen(false);
    onChange({ ...filters, from: null, range, to: null });
  }

  function changeDate(field: "from" | "to", value: string) {
    const instant = instantOfLocalDate(value, field === "to");
    const next = { ...filters, [field]: instant, range: "custom" as const };

    onChange(next.from || next.to ? next : { ...next, range: "all" });
  }

  const ownImportsHidden = Boolean(teams && (filters.teamId || filters.tournamentId));

  return (
    <div className="an-filters" data-testid="analytics-filter-bar">
      <label className="an-filter-field">
        <span className="ui-label">Time</span>
        <select
          className="ui-input"
          onChange={(event) => changeRange(event.target.value as AnalyticsRange)}
          value={rangeValue}
        >
          {RANGE_ORDER.map((range) => (
            <option key={range} value={range}>
              {RANGE_LABELS[range]}
            </option>
          ))}
        </select>
      </label>
      {showCustom ? (
        <>
          <label className="an-filter-field">
            <span className="ui-label">From</span>
            <input className="ui-input" onChange={(event) => changeDate("from", event.target.value)} type="date" value={localDateOf(filters.from)} />
          </label>
          <label className="an-filter-field">
            <span className="ui-label">To</span>
            <input className="ui-input" onChange={(event) => changeDate("to", event.target.value)} type="date" value={localDateOf(filters.to, -1)} />
          </label>
        </>
      ) : null}
      {teams ? (
        <SelectWithCurrent
          allLabel="All teams"
          label="Team"
          onChange={(teamId) => onChange({ ...filters, teamId })}
          options={teams}
          value={filters.teamId}
        />
      ) : null}
      {tournaments ? (
        <SelectWithCurrent
          allLabel="All tournaments"
          label="Tournament"
          onChange={(tournamentId) => onChange({ ...filters, tournamentId })}
          options={tournaments}
          value={filters.tournamentId}
        />
      ) : null}
      {hasActiveFilters(filters) || showCustom ? (
        <button
          className="ui-button ui-button-quiet ui-button-sm an-filter-reset"
          onClick={() => {
            setCustomOpen(false);
            onChange(DEFAULT_ANALYTICS_FILTERS);
          }}
          type="button"
        >
          Reset
        </button>
      ) : null}
      {ownImportsHidden ? (
        <p className="ui-muted an-filter-note">Own imports are hidden while a team or tournament is selected.</p>
      ) : null}
    </div>
  );
}

"use client";

import { RotateCcw, Search, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";

import type { AnalyticsResourceStatus } from "@/hooks/use-analytics-resource";
import type { StatsFilterOptions } from "@/lib/public-stats-data";
import {
  MAX_STATS_QUERY_LENGTH,
  STATS_POSITIONS,
  hasActiveStatsFilters,
  isStatsTableTab,
  statsDateInputValue,
  statsInstantOfDateInput,
  tabTakesPosition,
  type StatsFilterPatch,
  type StatsTableTab,
  type StatsUrlState
} from "@/lib/public-stats-url-state";

const POSITION_NAMES: Record<number, string> = {
  1: "Carry",
  2: "Mid",
  3: "Offlane",
  4: "Soft support",
  5: "Hard support"
};

const SEARCH_PLACEHOLDERS: Record<StatsTableTab, string> = {
  heroes: "Hero name",
  players: "Player name",
  teams: "Team name or tag"
};

/** The endpoints' own minimum when the filter is empty (docs/reference/public-analytics-api.md, section 2). */
const DEFAULT_MIN_GAMES: Record<StatsTableTab, number> = {
  heroes: 0,
  players: 1,
  teams: 1
};

const TYPING_DELAY_MS = 400;

function normalizeQuery(value: string) {
  return value.trim().slice(0, MAX_STATS_QUERY_LENGTH);
}

function normalizeMinGames(value: string) {
  const text = value.trim();
  return /^\d{1,6}$/.test(text) ? String(Number(text)) : "";
}

/**
 * A typed field that writes to the URL after a short pause (or at once on Enter), so typing doesn't send a request per
 * key. A value that reaches the URL from elsewhere (Reset filters) replaces the draft; the field's own value, arriving
 * while the visitor already typed on, doesn't.
 */
function useTypedField(external: string, normalize: (value: string) => string, commit: (value: string) => void) {
  const [draft, setDraft] = useState(external);
  const [seenExternal, setSeenExternal] = useState(external);
  const [committed, setCommitted] = useState(external);
  const commitRef = useRef(commit);

  if (seenExternal !== external) {
    setSeenExternal(external);
    if (external !== committed && normalize(draft) !== external) {
      setDraft(external);
    }
  }

  useEffect(() => {
    commitRef.current = commit;
  });

  useEffect(() => {
    if (normalize(draft) === external) {
      return;
    }

    const timer = window.setTimeout(() => {
      setCommitted(normalize(draft));
      commitRef.current(normalize(draft));
    }, TYPING_DELAY_MS);
    return () => window.clearTimeout(timer);
  }, [draft, external, normalize]);

  function flush() {
    if (normalize(draft) !== external) {
      setCommitted(normalize(draft));
      commitRef.current(normalize(draft));
    }
  }

  return { draft, flush, setDraft };
}

function OptionSelect({
  allLabel,
  disabled,
  label,
  onChange,
  options,
  unknownLabel,
  value
}: Readonly<{
  allLabel: string;
  disabled?: boolean;
  label: string;
  onChange: (value: string | null) => void;
  options: ReadonlyArray<{ id: string; label: string }>;
  unknownLabel: string;
  value: string | null;
}>) {
  const known = value === null || options.some((option) => option.id === value);

  return (
    <label className="st-field">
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
 * Filters of /stats. Every change is written to the URL at once (typed fields after a short pause); the page then
 * loads the table again from the first page. Dates are UTC days: the end day is included. The Matches tab has no
 * search, position or minimum games; it has a hero filter, and a player filter set by links, shown as a chip.
 */
export function StatsFilterBar({
  onChange,
  onReset,
  onRetryOptions,
  options,
  optionsStatus,
  playerName,
  state
}: Readonly<{
  onChange: (patch: StatsFilterPatch) => void;
  onReset: () => void;
  onRetryOptions: () => void;
  options: StatsFilterOptions | null;
  optionsStatus: AnalyticsResourceStatus;
  /** The name of the `profileId` player, when a loaded game has it. */
  playerName?: string | null;
  state: StatsUrlState;
}>) {
  const search = useTypedField(state.q, normalizeQuery, (q) => onChange({ q }));
  const minGames = useTypedField(
    state.minGames === null ? "" : String(state.minGames),
    normalizeMinGames,
    (value) => onChange({ minGames: value === "" ? null : Number(value) })
  );
  const listsUnavailable = optionsStatus === "error" || (optionsStatus !== "loading" && !options);
  const fromValue = statsDateInputValue(state.from, "from");
  const toValue = statsDateInputValue(state.to, "to");

  const tournamentOptions = (options?.tournaments ?? []).map((tournament) => ({ id: tournament.id, label: tournament.title }));
  const patchOptions = (options?.patches ?? []).map((patch) => ({
    id: String(patch.id),
    label: patch.name ? `Patch ${patch.name}` : `Patch id ${patch.id}`
  }));
  const teamOptions = (options?.teams ?? []).map((team) => ({
    id: team.id,
    label: team.tag && team.tag !== team.name ? `${team.name} (${team.tag})` : team.name
  }));
  const heroOptions = (options?.heroes ?? []).map((hero) => ({ id: hero.id, label: hero.name }));
  const table = isStatsTableTab(state.tab) ? state.tab : null;

  return (
    <div className="st-filters" data-testid="stats-filter-bar">
      {table ? (
        <label className="st-field st-field-search">
          <span className="ui-label">Search</span>
          <span className="st-search">
            <Search aria-hidden="true" size={16} />
            <input
              className="ui-input"
              maxLength={MAX_STATS_QUERY_LENGTH}
              onBlur={search.flush}
              onChange={(event) => search.setDraft(event.target.value)}
              onKeyDown={(event) => {
                if (event.key === "Enter") {
                  search.flush();
                }
              }}
              placeholder={SEARCH_PLACEHOLDERS[table]}
              type="search"
              value={search.draft}
            />
          </span>
        </label>
      ) : null}
      <OptionSelect
        allLabel="All tournaments"
        disabled={listsUnavailable && !state.tournamentId}
        label="Tournament"
        onChange={(tournamentId) => onChange({ tournamentId })}
        options={tournamentOptions}
        unknownLabel="Selected tournament"
        value={state.tournamentId}
      />
      <label className="st-field st-field-date">
        <span className="ui-label">From (UTC)</span>
        <input
          className="ui-input"
          max={toValue || undefined}
          onChange={(event) => onChange({ from: statsInstantOfDateInput(event.target.value, "from") })}
          type="date"
          value={fromValue}
        />
      </label>
      <label className="st-field st-field-date">
        <span className="ui-label">To (UTC)</span>
        <input
          className="ui-input"
          min={fromValue || undefined}
          onChange={(event) => onChange({ to: statsInstantOfDateInput(event.target.value, "to") })}
          type="date"
          value={toValue}
        />
      </label>
      <OptionSelect
        allLabel="All patches"
        disabled={listsUnavailable && state.patchId === null}
        label="Patch"
        onChange={(patchId) => onChange({ patchId: patchId === null ? null : Number(patchId) })}
        options={patchOptions}
        unknownLabel={state.patchId === null ? "Selected patch" : `Patch id ${state.patchId}`}
        value={state.patchId === null ? null : String(state.patchId)}
      />
      <OptionSelect
        allLabel="All teams"
        disabled={listsUnavailable && !state.teamId}
        label="Team"
        onChange={(teamId) => onChange({ teamId })}
        options={teamOptions}
        unknownLabel="Selected team"
        value={state.teamId}
      />
      {table ? null : (
        <OptionSelect
          allLabel="All heroes"
          disabled={listsUnavailable && !state.heroId}
          label="Hero"
          onChange={(heroId) => onChange({ heroId })}
          options={heroOptions}
          unknownLabel="Selected hero"
          value={state.heroId}
        />
      )}
      {tabTakesPosition(state.tab) ? (
        <OptionSelect
          allLabel="All positions"
          label="Position"
          onChange={(position) => onChange({ position: position === null ? null : Number(position) })}
          options={STATS_POSITIONS.map((position) => ({
            id: String(position),
            label: `${position} · ${POSITION_NAMES[position]}`
          }))}
          unknownLabel="Selected position"
          value={state.position === null ? null : String(state.position)}
        />
      ) : null}
      {table ? (
        <label className="st-field st-field-narrow">
          <span className="ui-label">Min. games</span>
          <input
            className="ui-input"
            inputMode="numeric"
            min={0}
            onBlur={minGames.flush}
            onChange={(event) => minGames.setDraft(event.target.value)}
            onKeyDown={(event) => {
              if (event.key === "Enter") {
                minGames.flush();
              }
            }}
            placeholder={String(DEFAULT_MIN_GAMES[table])}
            type="number"
            value={minGames.draft}
          />
        </label>
      ) : null}
      {state.profileId ? (
        <span className="st-chip" title={playerName ? `Games of ${playerName}` : "Games of one player"}>
          <span className="st-chip-text">{playerName ? `Player: ${playerName}` : "Player"}</span>
          <button
            aria-label="Remove the player filter"
            className="st-chip-remove"
            onClick={() => onChange({ profileId: null })}
            title="Remove the player filter"
            type="button"
          >
            <X aria-hidden="true" size={14} />
          </button>
        </span>
      ) : null}
      {hasActiveStatsFilters(state) ? (
        <button className="ui-button ui-button-ghost ui-button-sm st-reset" onClick={onReset} type="button">
          <RotateCcw aria-hidden="true" size={14} />
          Reset filters
        </button>
      ) : null}
      {listsUnavailable ? (
        <p className="ui-muted st-filter-note">
          The {table ? "tournament, patch and team" : "tournament, patch, team and hero"} lists couldn&apos;t be loaded.
          The other filters still work.{" "}
          <button className="ui-button ui-button-quiet ui-button-sm" onClick={onRetryOptions} type="button">
            Try again
          </button>
        </p>
      ) : null}
    </div>
  );
}

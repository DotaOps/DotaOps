"use client";

import { usePathname, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";

import { PanelError } from "@/components/analytics/personal/personal-panel-states";
import { GamesResults } from "@/components/stats/games-list";
import { StatsFilterBar } from "@/components/stats/stats-filter-bar";
import { StatsResults, type StatsTableControls } from "@/components/stats/stats-table";
import { statsErrorMessage } from "@/components/stats/stats-errors";
import { PageHeader } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { publicGamesPlayerName } from "@/lib/public-games-model";
import {
  getPublicStatsFilters,
  getPublicStatsTab,
  type StatsFilterOptions,
  type StatsTabResult
} from "@/lib/public-stats-data";
import { statsLinkScope } from "@/lib/public-stats-table";
import {
  STATS_TABS,
  hasActiveStatsFilters,
  isValidStatsRange,
  parseStatsUrl,
  statsApiPath,
  statsUrlQuery,
  withStatsFilters,
  withStatsPage,
  withStatsPageSize,
  withStatsSort,
  withStatsTab,
  withStatsView,
  withoutStatsFilters,
  type StatsTab,
  type StatsUrlState
} from "@/lib/public-stats-url-state";
import { classNames } from "@/lib/utils";

// HeroIcon's styles live with the analytics page.
import "@/components/analytics/analytics.css";
import "@/components/stats/stats.css";

const TAB_LABELS: Record<StatsTab, string> = {
  heroes: "Heroes",
  matches: "Matches",
  players: "Players",
  teams: "Teams"
};

const FILTERS_KEY = "public-stats-filters";

/** What the server already loaded for the URL; a missing part is loaded in the browser. */
export interface PublicStatsInitial {
  filters: StatsFilterOptions | null;
  table: { data: StatsTabResult; key: string } | null;
}

/**
 * /stats: login-free hero, player and team tables over public tournament games (public analytics plan §5.1), and the
 * list of those games on the Matches tab (§5.2). The tab, filters, sort and page live in the URL; changing them
 * rewrites the URL in place and loads the table in the browser.
 */
export function PublicStatsPage({ initial }: Readonly<{ initial: PublicStatsInitial }>) {
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const searchKey = searchParams.toString();
  const state = useMemo(() => parseStatsUrl(new URLSearchParams(searchKey)), [searchKey]);
  const canonicalQuery = statsUrlQuery(state);
  const rangeIsValid = isValidStatsRange(state);
  const requestKey = statsApiPath(state);
  // Hero, player and team links carry the tournament, patch and time range; the other filters stay on /stats.
  const linkScope = useMemo(() => statsLinkScope(state), [state]);

  const navigate = useCallback(
    (next: StatsUrlState) => {
      const query = statsUrlQuery(next);
      // The history API keeps useSearchParams in step without rendering the page on the server again.
      window.history.replaceState(null, "", `${pathname}${query ? `?${query}` : ""}`);
    },
    [pathname]
  );

  // Hand-written or old links (bare dates, unknown values, defaults written out) are rewritten to the canonical form.
  useEffect(() => {
    if (canonicalQuery !== searchKey) {
      window.history.replaceState(null, "", `${pathname}${canonicalQuery ? `?${canonicalQuery}` : ""}`);
    }
  }, [canonicalQuery, pathname, searchKey]);

  const filterOptions = useAnalyticsResource<StatsFilterOptions>({
    enabled: true,
    errorMessage: statsErrorMessage,
    initial: initial.filters ? { data: initial.filters, key: FILTERS_KEY } : null,
    key: FILTERS_KEY,
    load: (signal) => getPublicStatsFilters(signal)
  });
  const table = useAnalyticsResource<StatsTabResult>({
    enabled: rangeIsValid,
    errorMessage: statsErrorMessage,
    initial: initial.table,
    key: requestKey,
    load: (signal) => getPublicStatsTab(state, signal)
  });

  // While the next sort, page or filter loads, the last table of the same tab stays on screen, marked as loading.
  const [lastTable, setLastTable] = useState<StatsTabResult | null>(table.data);
  if (table.data && table.data !== lastTable) {
    setLastTable(table.data);
  }
  const isLoading = table.status === "loading";
  const shownTable = table.data ?? (isLoading && lastTable?.tab === state.tab ? lastTable : null);
  // The player filter has no list of its own: its chip takes the name from a loaded game of that player.
  const playerName = shownTable?.tab === "matches" ? publicGamesPlayerName(shownTable.items, state.profileId) : null;

  const controls: StatsTableControls = {
    busy: isLoading,
    direction: state.direction,
    hasFilters: hasActiveStatsFilters(state),
    hasPosition: state.position !== null,
    onFirstPage: () => navigate(withStatsPage(state, 0)),
    onPage: (page) => navigate(withStatsPage(state, page)),
    onPageSize: (size) => navigate(withStatsPageSize(state, size)),
    onReset: () => navigate(withoutStatsFilters(state)),
    onSort: (sortKey) => navigate(withStatsSort(state, sortKey)),
    onView: (view) => navigate(withStatsView(state, view)),
    sort: state.sort,
    view: state.view
  };

  return (
    <div className="ui-page ui-page-wide st-page">
      <PageHeader
        subtitle="Heroes, players, teams and games of public tournaments. Click a table column to sort; the link keeps your filters."
        title="Stats"
      />

      <div className="st-toolbar">
        <div aria-label="Stats tables" className="ui-segmented" role="tablist">
          {STATS_TABS.map((tab) => (
            <button
              aria-selected={state.tab === tab}
              className={classNames("ui-segment", state.tab === tab && "is-active")}
              key={tab}
              onClick={() => {
                if (tab !== state.tab) {
                  navigate(withStatsTab(state, tab));
                }
              }}
              role="tab"
              type="button"
            >
              {TAB_LABELS[tab]}
            </button>
          ))}
        </div>
        <StatsFilterBar
          onChange={(patch) => navigate(withStatsFilters(state, patch))}
          onReset={() => navigate(withoutStatsFilters(state))}
          onRetryOptions={filterOptions.reload}
          options={filterOptions.data}
          optionsStatus={filterOptions.status}
          playerName={playerName}
          state={state}
        />
      </div>

      <div className="st-body" role="tabpanel">
        {!rangeIsValid ? (
          <p className="ui-alert ui-alert-error" role="alert">
            The end date must be on or after the start date.
          </p>
        ) : table.status === "error" ? (
          <PanelError message={table.error ?? statsErrorMessage(null)} onRetry={table.reload} />
        ) : shownTable?.tab === "matches" ? (
          <GamesResults controls={controls} linkScope={linkScope} result={shownTable} />
        ) : shownTable ? (
          <StatsResults controls={controls} linkScope={linkScope} result={shownTable} />
        ) : (
          <div
            aria-busy="true"
            aria-label={state.tab === "matches" ? "Loading games" : `Loading ${TAB_LABELS[state.tab].toLowerCase()} stats`}
            role="status"
          >
            <span aria-hidden="true" className="ui-bone st-bone-table" />
          </div>
        )}
      </div>
    </div>
  );
}

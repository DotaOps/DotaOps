"use client";

import { RefreshCw } from "lucide-react";
import { usePathname, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";

import { analyticsErrorMessage } from "@/components/analytics/analytics-errors";
import { AnalyticsFilterBar, AnalyticsTabs, type AnalyticsTabItem, type FilterOption } from "@/components/analytics/analytics-shell";
import { PlayerComparisonPanel } from "@/components/analytics/comparison/player-comparison-panel";
import { OwnImportNotices, OwnImportsSection } from "@/components/analytics/personal/own-match-imports-panel";
import { formatPlayedAt, personalAnalyticsErrorMessage } from "@/components/analytics/personal/personal-analytics-format";
import { PersonalBenchmarksPanel } from "@/components/analytics/benchmarks/benchmark-panels";
import { PersonalFormPanel } from "@/components/analytics/personal/personal-form-panel";
import { SnapshotLists, SnapshotSummary } from "@/components/analytics/personal/personal-snapshot-panel";
import { HeroesTab } from "@/components/analytics/player/heroes-tab";
import { TeamTab } from "@/components/analytics/player/team-tab";
import { PageHeader, Section } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { useOwnMatchImports } from "@/hooks/use-own-match-imports";
import {
  getMyPlayerHeroPerformance,
  getMyTeamAnalytics,
  getMyTeamLookups,
  type PlayerAnalyticsMetric
} from "@/lib/analytics-data";
import {
  analyticsFiltersKey,
  analyticsUrlQuery,
  hasActiveFilters,
  parseAnalyticsUrl,
  replaceAnalyticsUrl,
  playerTabFrom,
  resolveAnalyticsFilters,
  type AnalyticsUrlFilters,
  type PlayerAnalyticsTab
} from "@/lib/analytics-url-state";
import {
  getPersonalAnalyticsSnapshot,
  getPersonalRecentForm,
  type PersonalAnalyticsSnapshot,
  type PersonalRecentForm
} from "@/lib/personal-analytics-data";
import type { CurrentUserProfile } from "@/lib/profile-mapping";
import { getPublicTournaments } from "@/lib/tournament-data";

/** Me data the server already loaded for the URL's filters; a missing part is loaded in the browser. */
export interface PlayerAnalyticsInitial {
  form: PersonalRecentForm | null;
  key: string;
  snapshot: PersonalAnalyticsSnapshot | null;
}

const NO_PLAYERS: PlayerAnalyticsMetric[] = [];

const PLAYER_TABS: readonly AnalyticsTabItem<PlayerAnalyticsTab>[] = [
  { id: "me", label: "Me" },
  { id: "heroes", label: "Heroes" },
  { id: "team", label: "Team" },
  { id: "compare", label: "Compare" }
];

interface FilterLookups {
  teams: FilterOption[];
  tournaments: FilterOption[];
}

async function loadFilterLookups(): Promise<FilterLookups> {
  const [teams, tournaments] = await Promise.all([
    getMyTeamLookups(100).catch(() => []),
    getPublicTournaments().catch(() => [])
  ]);

  return {
    teams: teams.map((team) => ({ id: team.teamId, label: team.tag ? `${team.name} (${team.tag})` : team.name })),
    tournaments: tournaments.map((tournament) => ({ id: tournament.id, label: tournament.title }))
  };
}

function subtitleOf(snapshot: PersonalAnalyticsSnapshot | null) {
  if (!snapshot || snapshot.state === "EMPTY" || snapshot.summary.games === null) {
    return "Your games, heroes and team.";
  }

  const games = `${snapshot.summary.games} ${snapshot.summary.games === 1 ? "game" : "games"}`;
  return snapshot.asOf ? `${games} · as of ${formatPlayedAt(snapshot.asOf)}` : games;
}

/**
 * The player's analytics: Me (snapshot, recent form, own imports), Heroes, Team and Compare. Each tab loads only
 * while it is open (#162); the filter bar applies to Me and Heroes and lives in the URL.
 */
export function PlayerAnalytics({
  initialMe,
  profile
}: Readonly<{
  initialMe: PlayerAnalyticsInitial | null;
  profile: CurrentUserProfile | null;
}>) {
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const searchKey = searchParams.toString();
  const url = useMemo(() => parseAnalyticsUrl(new URLSearchParams(searchKey), true), [searchKey]);
  const tab = playerTabFrom(url.rawTab, url.heroId);
  const { filters, heroId } = url;
  const filtersKey = analyticsFiltersKey(filters);
  const canonicalQuery = analyticsUrlQuery({ defaultTab: "me", filters, heroId, tab });

  const navigate = useCallback(
    (next: { filters?: AnalyticsUrlFilters; heroId?: string | null; tab?: PlayerAnalyticsTab }) => {
      const query = analyticsUrlQuery({
        defaultTab: "me",
        filters: next.filters ?? filters,
        heroId: next.heroId === undefined ? heroId : next.heroId,
        tab: next.tab ?? tab
      });
      replaceAnalyticsUrl(pathname, query);
    },
    [filters, heroId, pathname, tab]
  );

  // Old links (tab=overview, local times, limit=…) are rewritten to the canonical form once.
  useEffect(() => {
    if (canonicalQuery !== searchKey) {
      replaceAnalyticsUrl(pathname, canonicalQuery);
    }
  }, [canonicalQuery, pathname, searchKey]);

  // Rolling ranges (last 30/90 days) are measured from when the page opened, so a view's filters stay stable.
  const [openedAt] = useState(() => Date.now());
  const [refreshVersion, setRefreshVersion] = useState(0);
  const resolvedFilters = useMemo(
    () => resolveAnalyticsFilters(filters, openedAt, { includeTeamAndTournament: true }),
    [filters, openedAt]
  );
  const resolveFilters = () => resolvedFilters;

  const snapshot = useAnalyticsResource({
    enabled: tab === "me",
    errorMessage: personalAnalyticsErrorMessage,
    initial: initialMe?.snapshot ? { data: initialMe.snapshot, key: initialMe.key } : null,
    key: filtersKey,
    load: (signal) => getPersonalAnalyticsSnapshot(resolveFilters(), signal)
  });
  const form = useAnalyticsResource({
    enabled: tab === "me",
    errorMessage: personalAnalyticsErrorMessage,
    initial: initialMe?.form ? { data: initialMe.form, key: initialMe.key } : null,
    key: filtersKey,
    load: (signal) => getPersonalRecentForm(resolveFilters(), signal)
  });
  const heroes = useAnalyticsResource({
    enabled: tab === "heroes",
    errorMessage: analyticsErrorMessage,
    key: filtersKey,
    load: (signal) => getMyPlayerHeroPerformance({ ...resolveFilters(), limit: 100 }, signal)
  });
  const team = useAnalyticsResource({
    enabled: tab === "team" || tab === "compare",
    errorMessage: analyticsErrorMessage,
    key: "current-team",
    load: () => getMyTeamAnalytics()
  });
  const lookups = useAnalyticsResource({
    enabled: tab === "me" || tab === "heroes" || tab === "team",
    errorMessage: () => "",
    key: "filter-lookups",
    load: loadFilterLookups
  });
  const imports = useOwnMatchImports({
    enabled: true,
    onImportsSettled: () => {
      snapshot.reload();
      form.reload();
      setRefreshVersion((version) => version + 1);
    }
  });

  function refresh() {
    switch (tab) {
      case "me":
        snapshot.reload();
        form.reload();
        setRefreshVersion((version) => version + 1);
        void imports.reload();
        break;
      case "heroes":
        heroes.reload();
        setRefreshVersion((version) => version + 1);
        break;
      case "team":
        team.reload();
        break;
      case "compare":
        team.reload();
        setRefreshVersion((version) => version + 1);
        break;
    }
  }

  const filterBar = (
    <AnalyticsFilterBar
      filters={filters}
      key={filtersKey}
      onChange={(next) => navigate({ filters: next })}
      teams={lookups.data?.teams ?? []}
      tournaments={lookups.data?.tournaments ?? []}
    />
  );

  return (
    <div className="ui-page ui-page-wide an-page">
      <PageHeader
        actions={
          <>
            <button className="ui-button ui-button-ghost" onClick={refresh} type="button">
              <RefreshCw aria-hidden="true" size={16} />
              Refresh
            </button>
            <button className="ui-button ui-button-primary" disabled={imports.busy} onClick={() => void imports.start()} type="button">
              {imports.busy ? "Starting…" : "Import my recent matches"}
            </button>
          </>
        }
        subtitle={subtitleOf(snapshot.data)}
        title="Analytics"
      />

      <OwnImportNotices imports={imports} />

      <div className="an-toolbar">
        <AnalyticsTabs active={tab} onChange={(next) => navigate({ tab: next })} tabs={PLAYER_TABS} />
        {tab === "heroes" ? filterBar : null}
        {tab === "team" ? (
          <AnalyticsFilterBar
            filters={filters}
            key={filtersKey}
            onChange={(next) => navigate({ filters: next })}
            tournaments={lookups.data?.tournaments ?? []}
          />
        ) : null}
      </div>

      <div className="an-tabpanel" role="tabpanel">
        {tab === "me" ? (
          <>
            <SnapshotSummary resource={snapshot} />
            <PersonalFormPanel resource={form} />
            <PersonalBenchmarksPanel filters={resolvedFilters} refreshVersion={refreshVersion} />
            <SnapshotLists
              filtered={hasActiveFilters(filters)}
              heroLink={{
                href: (id) => `${pathname}?${analyticsUrlQuery({ defaultTab: "me", filters, heroId: id, tab: "heroes" })}`,
                onSelect: (id) => navigate({ heroId: id, tab: "heroes" })
              }}
              resource={snapshot}
            />
            {/* On Me the filters sit just above the imports, after the numbers they change. */}
            <Section description="Change which games the numbers above count." title="Filters">
              {filterBar}
            </Section>
            <OwnImportsSection imports={imports} />
          </>
        ) : null}
        {tab === "heroes" ? (
          <HeroesTab
            filters={resolvedFilters}
            onSelectHero={(nextHeroId) => navigate({ heroId: nextHeroId })}
            refreshVersion={refreshVersion}
            resource={heroes}
            selectedHeroId={heroId}
          />
        ) : null}
        {tab === "team" ? <TeamTab filters={resolvedFilters} resource={team} /> : null}
        {tab === "compare" ? (
          <PlayerComparisonPanel
            appliedFilters={{}}
            currentProfile={profile}
            currentProfileId={profile?.profileId ?? ""}
            fallbackPlayers={team.data?.rosterPerformance ?? NO_PLAYERS}
            refreshVersion={refreshVersion}
          />
        ) : null}
      </div>
    </div>
  );
}

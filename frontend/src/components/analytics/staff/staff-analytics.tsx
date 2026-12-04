"use client";

import {
  Activity,
  BarChart3,
  Clock3,
  DatabaseZap,
  RefreshCw,
  ShieldCheck,
  Swords,
  Trophy,
  UsersRound
} from "lucide-react";
import { usePathname, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";

import { AnalyticsEmptyBlock } from "@/components/analytics/analytics-empty-block";
import { analyticsErrorMessage } from "@/components/analytics/analytics-errors";
import { countMetricValue, safeMetricNumber } from "@/components/analytics/analytics-formatters";
import { AnalyticsFilterBar, AnalyticsTabs, type AnalyticsTabItem } from "@/components/analytics/analytics-shell";
import { HeroMatrix, MatchHistoryList } from "@/components/analytics/analytics-tables";
import { ComparisonCards } from "@/components/analytics/comparison/comparison-cards";
import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { OrganizerTeamAnalytics } from "@/components/analytics/team/organizer-team-analytics";
import { SectionHeader } from "@/components/section-header";
import { TelemetryCard } from "@/components/telemetry-card";
import { PageHeader } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import {
  compareAnalyticsTeams,
  getOrganizerAnalytics,
  getOrganizerTournamentAnalytics,
  getOrganizerTournamentLookups,
  getPublicAnalyticsSnapshot,
  refreshAnalyticsAdmin,
  type AnalyticsFilters,
  type AnalyticsRefreshResult,
  type AnalyticsSnapshot,
  type HeroAnalyticsMetric,
  type OrganizerAnalyticsResponse,
  type OrganizerTournamentAnalyticsResponse,
  type OrganizerTournamentLookup,
  type PlayerAnalyticsMetric,
  type RecentImportMetric,
  type TeamAnalyticsMetric,
  type TeamComparisonResponse,
  type TournamentAnalyticsMetric
} from "@/lib/analytics-data";
import {
  analyticsFiltersKey,
  analyticsUrlQuery,
  parseAnalyticsUrl,
  replaceAnalyticsUrl,
  resolveAnalyticsFilters,
  staffTabFrom,
  type AnalyticsUrlFilters,
  type StaffAnalyticsTab
} from "@/lib/analytics-url-state";
import { formatPercent } from "@/lib/utils";

const STAFF_TABS: readonly AnalyticsTabItem<StaffAnalyticsTab>[] = [
  { id: "overview", label: "Overview" },
  { id: "drilldown", label: "Tournament drilldown" },
  { id: "compare", label: "Compare" },
  { id: "public", label: "Public" }
];

/** Organizer and admin analytics keep only the time filter; team and tournament are chosen inside the tabs. */
function timeOnly(filters: AnalyticsUrlFilters): AnalyticsUrlFilters {
  return { ...filters, teamId: null, tournamentId: null };
}

function publicSummaryOf(snapshot: AnalyticsSnapshot) {
  const topHero = [...snapshot.heroes].sort((a, b) => b.gamesPlayed - a.gamesPlayed)[0] ?? null;
  const avgDuration = average(snapshot.tournaments.map((tournament) => tournament.avgDurationSeconds ?? 0));
  const avgKda = average([
    ...snapshot.teams.map((team) => team.avgKda),
    ...snapshot.players.map((player) => player.kda),
    ...snapshot.heroes.map((hero) => hero.kda)
  ]);
  const analyzedMatches = snapshot.tournaments.reduce((total, tournament) => total + tournament.gamesPlayed, 0);

  return { analyzedMatches, avgDuration, avgKda, topHero };
}

/**
 * Organizer and admin analytics. The shell (header, tabs, time filter) matches the player view; the tab content is
 * the existing organizer workspace, loaded per tab.
 */
export function StaffAnalytics({ mode }: Readonly<{ mode: "admin" | "organizer" }>) {
  const pathname = usePathname();
  const searchParams = useSearchParams();
  const searchKey = searchParams.toString();
  const url = useMemo(() => parseAnalyticsUrl(new URLSearchParams(searchKey), true), [searchKey]);
  const tab = staffTabFrom(url.rawTab);
  const filters = useMemo(() => timeOnly(url.filters), [url.filters]);
  const filtersKey = analyticsFiltersKey(filters);
  const canonicalQuery = analyticsUrlQuery({ defaultTab: "overview", filters, heroId: null, tab });
  const [openedAt] = useState(() => Date.now());
  const appliedFilters = useMemo<AnalyticsFilters>(
    () => resolveAnalyticsFilters(filters, openedAt, { includeTeamAndTournament: false }),
    [filters, openedAt]
  );
  const [tournamentDrilldown, setTournamentDrilldown] = useState<OrganizerTournamentAnalyticsResponse | null>(null);
  const [isRefreshing, setIsRefreshing] = useState(false);
  const [refreshResult, setRefreshResult] = useState<AnalyticsRefreshResult | null>(null);
  const [refreshError, setRefreshError] = useState<string | null>(null);

  const navigate = useCallback(
    (next: { filters?: AnalyticsUrlFilters; tab?: StaffAnalyticsTab }) => {
      const query = analyticsUrlQuery({
        defaultTab: "overview",
        filters: timeOnly(next.filters ?? filters),
        heroId: null,
        tab: next.tab ?? tab
      });
      replaceAnalyticsUrl(pathname, query);
    },
    [filters, pathname, tab]
  );

  useEffect(() => {
    if (canonicalQuery !== searchKey) {
      replaceAnalyticsUrl(pathname, canonicalQuery);
    }
  }, [canonicalQuery, pathname, searchKey]);

  const organizer = useAnalyticsResource({
    enabled: tab === "overview",
    errorMessage: analyticsErrorMessage,
    key: filtersKey,
    load: () => getOrganizerAnalytics(appliedFilters)
  });
  const publicAggregate = useAnalyticsResource({
    enabled: tab === "public",
    errorMessage: analyticsErrorMessage,
    key: filtersKey,
    load: () => getPublicAnalyticsSnapshot(appliedFilters)
  });

  async function refreshAnalytics() {
    setIsRefreshing(true);
    setRefreshResult(null);
    setRefreshError(null);

    try {
      setRefreshResult(await refreshAnalyticsAdmin());
      organizer.reload();
    } catch (error) {
      setRefreshError(analyticsErrorMessage(error));
    } finally {
      setIsRefreshing(false);
    }
  }

  function refresh() {
    if (tab === "overview") {
      organizer.reload();
    } else if (tab === "public") {
      publicAggregate.reload();
    }
  }

  function content() {
    if (tab === "public") {
      if (publicAggregate.status === "error") {
        return <PanelError message={publicAggregate.error ?? "Analytics unavailable."} onRetry={publicAggregate.reload} />;
      }

      return publicAggregate.data ? (
        <PublicAggregatePanel
          publicAggregateError={null}
          publicSummary={publicSummaryOf(publicAggregate.data)}
          snapshot={publicAggregate.data}
        />
      ) : (
        <PanelLoading label="Loading public analytics" />
      );
    }

    if (tab === "overview") {
      if (organizer.status === "error") {
        return <PanelError message={organizer.error ?? "Analytics unavailable."} onRetry={organizer.reload} />;
      }

      if (!organizer.data) {
        return <PanelLoading label="Loading analytics" />;
      }
    }

    return (
      <OrganizerRoleAnalyticsPanel
        activeTab={tab}
        analytics={organizer.data}
        appliedFilters={appliedFilters}
        canRefreshAnalytics={mode === "admin"}
        isRefreshing={isRefreshing}
        mode={mode}
        onRefreshAnalytics={refreshAnalytics}
        onTournamentDrilldownChange={setTournamentDrilldown}
        refreshResult={refreshResult}
        tournamentDrilldown={tournamentDrilldown}
      />
    );
  }

  return (
    <div className="ui-page ui-page-wide an-page">
      <PageHeader
        actions={
          <button className="ui-button ui-button-ghost" onClick={refresh} type="button">
            <RefreshCw aria-hidden="true" size={16} />
            Refresh
          </button>
        }
        subtitle={mode === "admin" ? "All tournaments on DotaOps." : "Tournaments you manage."}
        title="Analytics"
      />
      {refreshError ? <p className="ui-alert ui-alert-error" role="alert">{refreshError}</p> : null}
      <div className="an-toolbar">
        <AnalyticsTabs active={tab} onChange={(next) => navigate({ tab: next })} tabs={STAFF_TABS} />
        {tab === "overview" || tab === "public" ? (
          <AnalyticsFilterBar filters={filters} key={filtersKey} onChange={(next) => navigate({ filters: next })} />
        ) : null}
      </div>
      <div className="analytics-terminal real-analytics-dashboard an-staff" role="tabpanel">
        {content()}
      </div>
    </div>
  );
}

function secondsToDuration(value: number | null) {
  if (!value || value <= 0) {
    return "No data";
  }

  const minutes = Math.floor(value / 60);
  const seconds = Math.round(value % 60);
  return `${minutes}:${String(seconds).padStart(2, "0")}`;
}

function numberOrNoData(value: number, digits = 1) {
  return value > 0 ? value.toFixed(digits) : "No data";
}

function integerOrNoData(value: number) {
  return value > 0 ? value.toLocaleString("en-US") : "No data";
}

function average(values: number[]) {
  const usable = values.filter((value) => Number.isFinite(value) && value > 0);

  if (usable.length === 0) {
    return 0;
  }

  return usable.reduce((total, value) => total + value, 0) / usable.length;
}

function allEmpty(snapshot: AnalyticsSnapshot) {
  return (
    snapshot.heroes.length === 0 &&
    snapshot.players.length === 0 &&
    snapshot.teams.length === 0 &&
    snapshot.tournaments.length === 0
  );
}


function OrganizerRoleAnalyticsPanel({
  activeTab,
  analytics,
  appliedFilters,
  canRefreshAnalytics,
  isRefreshing,
  mode,
  onRefreshAnalytics,
  onTournamentDrilldownChange,
  refreshResult,
  tournamentDrilldown
}: Readonly<{
  activeTab: string;
  /** Null outside the overview tab, which is the only one that reads it. */
  analytics: OrganizerAnalyticsResponse | null;
  appliedFilters: AnalyticsFilters;
  canRefreshAnalytics: boolean;
  isRefreshing: boolean;
  mode: "admin" | "organizer";
  onRefreshAnalytics: () => Promise<void>;
  onTournamentDrilldownChange: (analytics: OrganizerTournamentAnalyticsResponse | null) => void;
  refreshResult: AnalyticsRefreshResult | null;
  tournamentDrilldown: OrganizerTournamentAnalyticsResponse | null;
}>) {
  if (activeTab === "drilldown") {
    return (
      <OrganizerTournamentDrilldown
        analytics={tournamentDrilldown}
        appliedFilters={appliedFilters}
        onAnalyticsChange={onTournamentDrilldownChange}
      />
    );
  }

  if (activeTab === "compare") {
    return tournamentDrilldown ? (
      <TeamComparisonPanel appliedFilters={appliedFilters} analytics={tournamentDrilldown} />
    ) : (
      <section className="analytics-terminal-panel analytics-data-panel ops-panel">
        <SectionHeader
          eyebrow="Team comparison"
          title="Team vs Team"
          description="Load a tournament drilldown first, then compare analyzed teams from that response."
        />
        <AnalyticsEmptyBlock
          title="No tournament drilldown selected."
          detail="Open the Tournament Drilldown tab and load a managed tournament before comparing teams."
        />
      </section>
    );
  }

  if (!analytics) {
    return null;
  }

  return (
    <section className="analytics-terminal-panel analytics-data-panel ops-panel">
      <SectionHeader
        eyebrow={mode === "admin" ? "Admin analytics" : "Organizer analytics"}
        title={mode === "admin" ? "Global Analytics Overview" : "Organizer Operations Overview"}
        description={
          mode === "admin"
            ? "Admin/global analytics counts from the organizer analytics endpoint."
            : "Operational analytics scoped to tournaments you can manage."
        }
      />
      <section className="analytics-telemetry-grid">
        <TelemetryCard
          icon={Trophy}
          label="Tournaments"
          value={countMetricValue(analytics.tournaments)}
          delta={mode === "admin" ? "global scope" : "managed workspace"}
          tone="cyan"
        />
        <TelemetryCard
          icon={UsersRound}
          label="Pending registrations"
          value={countMetricValue(analytics.pendingRegistrations)}
          delta="registration queue"
          tone="gold"
        />
        <TelemetryCard
          icon={ShieldCheck}
          label="Approved registrations"
          value={countMetricValue(analytics.approvedRegistrations)}
          delta="accepted teams"
          tone="green"
        />
        <TelemetryCard
          icon={Activity}
          label="Active/published"
          value={countMetricValue(analytics.activePublishedTournaments)}
          delta="published or live"
          tone="green"
        />
        <TelemetryCard
          icon={DatabaseZap}
          label="Processed games"
          value={countMetricValue(analytics.processedMatchGames)}
          delta="imported match data"
          tone="red"
        />
        <TelemetryCard
          icon={RefreshCw}
          label="Import jobs"
          value={countMetricValue(analytics.importJobs)}
          delta="analytics pipeline"
          tone="cyan"
        />
      </section>
      {analytics.tournaments === 0 &&
      analytics.pendingRegistrations === 0 &&
      analytics.approvedRegistrations === 0 &&
      analytics.activePublishedTournaments === 0 &&
      analytics.processedMatchGames === 0 &&
      analytics.importJobs === 0 ? (
        <AnalyticsEmptyBlock
          title="No organizer analytics yet."
          detail="Create or publish tournaments and import match data to populate this role-specific overview."
        />
      ) : null}
      <div className="analytics-overview-note">
        <strong>Tournament-level analytics are available in the Tournament Drilldown tab.</strong>
        <p>Team comparison uses the selected tournament analytics response and stays scoped to available official data.</p>
      </div>
      {canRefreshAnalytics ? (
        <section className="analytics-admin-panel ops-panel">
          <SectionHeader
            eyebrow="Admin operation"
            title="Analytics Refresh"
            description="Refreshes official analytics aggregates. This action is only visible to admin accounts."
            action={
              <button className="button ops-button-primary" disabled={isRefreshing} onClick={() => void onRefreshAnalytics()} type="button">
                <RefreshCw size={16} />
                {isRefreshing ? "Refreshing..." : "Refresh Analytics Engine"}
              </button>
            }
          />
          {refreshResult ? (
            <div className="analytics-refresh-result">
              <span className="ops-badge">{refreshResult.status}</span>
              <strong>{refreshResult.message}</strong>
              <p className="ops-mono">
                {refreshResult.durationMs === null ? "Duration unavailable" : `${refreshResult.durationMs}ms`}
              </p>
            </div>
          ) : null}
        </section>
      ) : null}
    </section>
  );
}

function OrganizerTournamentDrilldown({
  analytics,
  appliedFilters,
  onAnalyticsChange
}: Readonly<{
  analytics: OrganizerTournamentAnalyticsResponse | null;
  appliedFilters: AnalyticsFilters;
  onAnalyticsChange: (analytics: OrganizerTournamentAnalyticsResponse | null) => void;
}>) {
  const [error, setError] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [isLoadingLookups, setIsLoadingLookups] = useState(false);
  const [isSlowLoading, setIsSlowLoading] = useState(false);
  const [tournamentId, setTournamentId] = useState("");
  const [tournamentLookups, setTournamentLookups] = useState<OrganizerTournamentLookup[]>([]);

  useEffect(() => {
    let cancelled = false;

    async function loadTournamentLookups() {
      setIsLoadingLookups(true);
      setError(null);

      try {
        const lookups = await getOrganizerTournamentLookups(100);

        if (!cancelled) {
          setTournamentLookups(lookups);
          setTournamentId((current) => current || lookups[0]?.tournamentId || "");
        }
      } catch (error) {
        if (!cancelled) {
          setError(analyticsErrorMessage(error));
        }
      } finally {
        if (!cancelled) {
          setIsLoadingLookups(false);
        }
      }
    }

    void loadTournamentLookups();

    return () => {
      cancelled = true;
    };
  }, []);

  async function loadTournamentAnalytics() {
    const cleanTournamentId = tournamentId.trim();

    if (!cleanTournamentId) {
      setError("Select a tournament to load organizer tournament analytics.");
      onAnalyticsChange(null);
      return;
    }

    setError(null);
    setIsLoading(true);
    setIsSlowLoading(false);
    const slowTimer = window.setTimeout(() => setIsSlowLoading(true), 900);

    try {
      const response = await getOrganizerTournamentAnalytics(cleanTournamentId, appliedFilters);
      onAnalyticsChange(response);
    } catch (error) {
      onAnalyticsChange(null);
      setError(analyticsErrorMessage(error));
    } finally {
      window.clearTimeout(slowTimer);
      setIsLoading(false);
      setIsSlowLoading(false);
    }
  }

  return (
    <section className="analytics-terminal-panel analytics-data-panel analytics-drilldown-panel ops-panel">
      <SectionHeader
        eyebrow="Tournament analytics drilldown"
        title="Organizer Tournament Scope"
        description="Load analytics for one managed tournament. This uses the existing organizer tournament analytics endpoint."
      />
      <form
        className="analytics-drilldown-form"
        onSubmit={(event) => {
          event.preventDefault();
          void loadTournamentAnalytics();
        }}
      >
        <label>
          <span>Tournament</span>
          <select
            disabled={isLoadingLookups || tournamentLookups.length === 0}
            value={tournamentId}
            onChange={(event) => setTournamentId(event.target.value)}
          >
            <option value="">
              {isLoadingLookups ? "Loading tournaments..." : "Select tournament"}
            </option>
            {tournamentLookups.map((tournament) => (
              <option key={tournament.tournamentId} value={tournament.tournamentId}>
                {tournament.title} ({tournament.status})
              </option>
            ))}
          </select>
        </label>
        <button className="button ops-button-primary" disabled={isLoading} type="submit">
          {isLoading ? "Loading..." : "Apply drilldown"}
        </button>
        <p className="ops-mono">Uses your manageable tournament lookup.</p>
      </form>
      {!isLoadingLookups && tournamentLookups.length === 0 && !error ? (
        <AnalyticsEmptyBlock
          title="No manageable tournaments found."
          detail="Tournament analytics drilldown becomes available after you create or manage a tournament."
        />
      ) : null}
      {isSlowLoading ? <p className="analytics-slow-query">Still loading analytics...</p> : null}
      {error ? <AnalyticsEmptyBlock title="Tournament analytics unavailable." detail={error} /> : null}
      {analytics ? <OrganizerTournamentAnalyticsView analytics={analytics} appliedFilters={appliedFilters} /> : null}
    </section>
  );
}

function OrganizerTournamentAnalyticsView({
  analytics,
  appliedFilters
}: Readonly<{
  analytics: OrganizerTournamentAnalyticsResponse;
  appliedFilters: AnalyticsFilters;
}>) {
  return (
    <div className="analytics-drilldown-results">
      <section className="analytics-telemetry-grid">
        <TelemetryCard
          icon={DatabaseZap}
          label="Games processed"
          value={countMetricValue(analytics.gamesProcessed)}
          delta="organizer tournament"
          tone="cyan"
        />
        <TelemetryCard
          icon={Activity}
          label="Missing imports"
          value={countMetricValue(analytics.matchesWithoutImport)}
          delta="matches without import"
          tone="gold"
        />
        <TelemetryCard
          icon={ShieldCheck}
          label="Import coverage"
          value={formatPercent(analytics.importCoveragePercent)}
          delta="processed coverage"
          tone="green"
        />
        <TelemetryCard
          icon={Clock3}
          label="Avg duration"
          value={secondsToDuration(analytics.avgDurationSeconds)}
          delta="analyzed games"
          tone="red"
        />
      </section>

      {analytics.tournamentSummary ? (
        <TournamentMatrix tournaments={[analytics.tournamentSummary]} />
      ) : (
        <AnalyticsEmptyBlock
          title="Tournament summary unavailable."
          detail="No tournament summary is available for this drilldown."
        />
      )}

      <section className="analytics-terminal-grid analytics-terminal-grid-secondary">
        <div className="analytics-terminal-panel analytics-data-panel ops-panel">
          <SectionHeader
            eyebrow="Top teams"
            title="Analyzed Teams"
            description="Team rows returned by the organizer tournament analytics endpoint."
          />
          <TeamMatrix teams={analytics.topTeams} />
        </div>
        <div className="analytics-terminal-panel analytics-data-panel ops-panel">
          <SectionHeader
            eyebrow="Hero metrics"
            title="Tournament Hero Pool"
            description="Hero performance rows scoped to this tournament."
          />
          <HeroMatrix heroes={analytics.heroMetrics} />
        </div>
      </section>

      <OrganizerTeamAnalytics analytics={analytics} appliedFilters={appliedFilters} />

      <TeamComparisonPanel analytics={analytics} appliedFilters={appliedFilters} />

      <section className="analytics-terminal-panel analytics-data-panel ops-panel">
        <SectionHeader
          eyebrow="Recent imports"
          title="Import Job Signal"
          description="Recent match import jobs linked to this tournament."
        />
        <RecentImportsList imports={analytics.recentImports} />
      </section>
    </div>
  );
}

function PublicAggregatePanel({
  publicAggregateError,
  publicSummary,
  snapshot
}: Readonly<{
  publicAggregateError: string | null;
  publicSummary: {
    analyzedMatches: number;
    avgDuration: number;
    avgKda: number;
    topHero: HeroAnalyticsMetric | null;
  };
  snapshot: AnalyticsSnapshot;
}>) {
  return (
    <>
      <section className="analytics-terminal-panel analytics-data-panel ops-panel">
        <SectionHeader
          eyebrow="Public analytics aggregate"
          title="Aggregated Tournament Metrics"
          description="These panels use public tournament aggregates and the same applied filters as the analytics workspace."
        />
        {publicAggregateError ? (
          <AnalyticsEmptyBlock title="Public aggregate unavailable." detail={publicAggregateError} />
        ) : null}
        {!publicAggregateError && allEmpty(snapshot) ? (
          <AnalyticsEmptyBlock
            title="No imported match analytics yet."
            detail="Import OpenDota matches first. Analytics will appear after processing."
          />
        ) : null}
      </section>

      {!publicAggregateError ? (
        <>
          <section className="analytics-telemetry-grid">
            <TelemetryCard
              icon={DatabaseZap}
              label="Public analyzed matches"
              value={integerOrNoData(publicSummary.analyzedMatches)}
              delta="aggregated metric"
              tone="cyan"
            />
            <TelemetryCard
              icon={Clock3}
              label="Avg duration"
              value={secondsToDuration(publicSummary.avgDuration)}
              delta="public tournament aggregate"
              tone="green"
            />
            <TelemetryCard
              icon={Swords}
              label="Avg KDA"
              value={numberOrNoData(publicSummary.avgKda)}
              delta="teams / players / heroes"
              tone="gold"
            />
            <TelemetryCard
              icon={BarChart3}
              label="Top hero"
              value={publicSummary.topHero?.localizedName ?? "No data"}
              delta={publicSummary.topHero ? `${publicSummary.topHero.gamesPlayed} games` : "missing metrics"}
              tone="red"
            />
          </section>

          <section className="analytics-terminal-panel analytics-data-panel ops-panel">
            <SectionHeader
              eyebrow="Hero performance"
              title="Hero Performance Matrix"
              description="Win rate, KDA, and damage metrics from official hero analytics."
            />
            <HeroMatrix heroes={snapshot.heroes} />
          </section>

          <section className="analytics-terminal-grid analytics-terminal-grid-secondary">
            <div className="analytics-terminal-panel analytics-data-panel ops-panel">
              <SectionHeader
                eyebrow="Team aggregate"
                title="Team Power Index"
                description="Team-level win rate, KDA, and economy aggregates."
              />
              <TeamMatrix teams={snapshot.teams} />
            </div>

            <div className="analytics-terminal-panel analytics-data-panel ops-panel">
              <SectionHeader
                eyebrow="Player telemetry"
                title="Player Performance"
                description="Public player metrics from imported match player records."
              />
              <PlayerMatrix players={snapshot.players} />
            </div>
          </section>

          <section className="analytics-terminal-panel analytics-data-panel ops-panel">
            <SectionHeader
              eyebrow="Tournament aggregates"
              title="Tournament Analytics"
              description="Official tournament summaries and most picked heroes."
            />
            <TournamentMatrix tournaments={snapshot.tournaments} />
          </section>
        </>
      ) : null}
    </>
  );
}

function TeamComparisonPanel({
  analytics,
  appliedFilters
}: Readonly<{
  analytics: OrganizerTournamentAnalyticsResponse;
  appliedFilters: AnalyticsFilters;
}>) {
  const [comparison, setComparison] = useState<TeamComparisonResponse | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [isComparing, setIsComparing] = useState(false);
  const [leftId, setLeftId] = useState("");
  const [rightId, setRightId] = useState("");
  const teams = useMemo(() => {
    const unique = new Map<string, TeamAnalyticsMetric>();

    for (const team of [...analytics.teamComparison, ...analytics.topTeams]) {
      unique.set(team.teamId, team);
    }

    return [...unique.values()];
  }, [analytics.teamComparison, analytics.topTeams]);

  const effectiveLeftId = leftId || teams[0]?.teamId || "";
  const effectiveRightId =
    (rightId && rightId !== effectiveLeftId ? rightId : "") ||
    teams.find((team) => team.teamId !== effectiveLeftId)?.teamId ||
    "";

  useEffect(() => {
    let cancelled = false;

    async function runComparison() {
      if (!effectiveLeftId || !effectiveRightId || effectiveLeftId === effectiveRightId) {
        setComparison(null);
        return;
      }

      setIsComparing(true);
      setError(null);

      try {
        const response = await compareAnalyticsTeams({
          filters: {
            from: appliedFilters.from,
            heroId: appliedFilters.heroId,
            limit: appliedFilters.limit,
            to: appliedFilters.to,
            tournamentId: analytics.tournamentId
          },
          teamAId: effectiveLeftId,
          teamBId: effectiveRightId
        });

        if (!cancelled) {
          setComparison(response);
        }
      } catch (error) {
        if (!cancelled) {
          setComparison(null);
          setError(analyticsErrorMessage(error));
        }
      } finally {
        if (!cancelled) {
          setIsComparing(false);
        }
      }
    }

    void runComparison();

    return () => {
      cancelled = true;
    };
  }, [analytics.tournamentId, appliedFilters.from, appliedFilters.heroId, appliedFilters.limit, appliedFilters.to, effectiveLeftId, effectiveRightId]);

  if (teams.length < 2) {
    return (
      <section className="analytics-terminal-panel analytics-data-panel ops-panel">
        <SectionHeader
          eyebrow="Team comparison"
          title="Team vs Team"
          description="Compare two teams from the selected tournament."
        />
        <AnalyticsEmptyBlock
          title="Team comparison requires at least two analyzed teams."
          detail="The selected tournament analytics response returned fewer than two team rows."
        />
      </section>
    );
  }

  const leftTeam = comparison?.teamA ?? null;
  const rightTeam = comparison?.teamB ?? null;

  return (
    <section className="analytics-terminal-panel analytics-data-panel ops-panel">
      <SectionHeader
        eyebrow="Team comparison"
        title="Team vs Team"
        description="Compare two teams from the selected tournament."
      />
      <div className="analytics-comparison-controls">
        <label>
          <span>Team A</span>
          <select value={effectiveLeftId} onChange={(event) => setLeftId(event.target.value)}>
            {teams.map((team) => (
              <option key={`left-${team.teamId}`} value={team.teamId}>
                {team.teamName}
              </option>
            ))}
          </select>
        </label>
        <label>
          <span>Team B</span>
          <select value={effectiveRightId} onChange={(event) => setRightId(event.target.value)}>
            {teams
              .filter((team) => team.teamId !== effectiveLeftId)
              .map((team) => (
                <option key={`right-${team.teamId}`} value={team.teamId}>
                  {team.teamName}
                </option>
              ))}
          </select>
        </label>
      </div>
      {isComparing ? <p className="analytics-slow-query">Comparing teams...</p> : null}
      {error ? <AnalyticsEmptyBlock title="Team comparison unavailable." detail={error} /> : null}
      {!error && comparison && leftTeam && rightTeam ? (
        <>
          <span className="ops-badge">Access scope: {comparison.filters.accessScope}</span>
          <ComparisonCards
            left={{
              metrics: teamComparisonMetrics(leftTeam),
              name: leftTeam.teamName,
              subtitle: leftTeam.tournamentName ?? "Selected tournament"
            }}
            right={{
              metrics: teamComparisonMetrics(rightTeam),
              name: rightTeam.teamName,
              subtitle: rightTeam.tournamentName ?? "Selected tournament"
            }}
          />
          {comparison.heroMetrics.length > 0 ? (
            <section className="analytics-terminal-panel analytics-data-panel ops-panel">
              <SectionHeader
                eyebrow="Hero metrics"
                title="Compared Team Hero Pool"
                description="Hero performance returned for the selected team comparison."
              />
              <HeroMatrix heroes={comparison.heroMetrics} />
            </section>
          ) : null}
          <section className="analytics-terminal-panel analytics-data-panel ops-panel">
            <SectionHeader
              eyebrow="Recent matches"
              title="Team Match History"
              description="Recent matches returned by the team comparison endpoint."
            />
            <MatchHistoryList emptyText="No recent team matches returned." matches={comparison.recentMatches} />
          </section>
        </>
      ) : null}
    </section>
  );
}

function teamComparisonMetrics(team: TeamAnalyticsMetric) {
  return [
    { label: "Games", value: countMetricValue(team.gamesPlayed) },
    { label: "W-L", value: `${team.wins}-${team.losses}` },
    { label: "Win rate", value: formatPercent(team.winRate) },
    { label: "KDA", value: safeMetricNumber(team.avgKda, 2) },
    {
      label: "K/D/A",
      value: `${safeMetricNumber(team.avgKills)} / ${safeMetricNumber(team.avgDeaths)} / ${safeMetricNumber(team.avgAssists)}`
    },
    { label: "GPM/XPM", value: `${safeMetricNumber(team.avgGpm)} / ${safeMetricNumber(team.avgXpm)}` }
  ];
}

function RecentImportsList({ imports }: Readonly<{ imports: RecentImportMetric[] }>) {
  if (imports.length === 0) {
    return (
      <AnalyticsEmptyBlock
        title="No recent imports."
        detail="Recent import jobs will appear once this tournament has match import activity."
      />
    );
  }

  return (
    <div className="analytics-real-stack">
      {imports.slice(0, 8).map((item) => (
        <article className="analytics-rank-row" key={item.id}>
          <span className="ops-mono">{item.status.slice(0, 2).toUpperCase()}</span>
          <div>
            <strong>{item.dotaMatchId ?? "No Dota match ID"}</strong>
            <p>{item.createdAt ?? "Created time unavailable"}</p>
          </div>
          <div>
            <span>{item.status}</span>
            <em>{item.errorCode ?? "No error"}</em>
          </div>
        </article>
      ))}
    </div>
  );
}

function TeamMatrix({ teams }: Readonly<{ teams: TeamAnalyticsMetric[] }>) {
  if (teams.length === 0) {
    return <AnalyticsEmptyBlock title="No team metrics available." detail="Team comparison stays empty until imported team match data is processed." />;
  }

  return (
    <div className="analytics-real-stack">
      {[...teams]
        .sort((a, b) => b.winRate - a.winRate)
        .slice(0, 8)
        .map((team, index) => (
          <article className="analytics-rank-row" key={`${team.teamId}-${team.tournamentId ?? "global"}`}>
            <span className="ops-mono">#{String(index + 1).padStart(2, "0")}</span>
            <div>
              <strong>{team.teamName}</strong>
              <p>{team.tournamentName ?? "Tournament aggregate"}</p>
            </div>
            <div>
              <span>{formatPercent(team.winRate)}</span>
              <em>KDA {team.avgKda.toFixed(2)}</em>
            </div>
          </article>
        ))}
    </div>
  );
}

function PlayerMatrix({ players }: Readonly<{ players: PlayerAnalyticsMetric[] }>) {
  if (players.length === 0) {
    return <AnalyticsEmptyBlock title="No player metrics available." detail="Player telemetry will populate from imported OpenDota player records." />;
  }

  return (
    <div className="analytics-real-stack">
      {players.slice(0, 8).map((player) => (
        <article className="analytics-rank-row" key={`${player.profileId}-${player.tournamentId ?? "global"}`}>
          <span className="ops-mono">{player.displayName.slice(0, 2).toUpperCase()}</span>
          <div>
            <strong>{player.displayName}</strong>
            <p>{player.teamName ?? "No team"} / {player.tournamentName ?? "Tournament aggregate"}</p>
          </div>
          <div>
            <span>{player.kda.toFixed(2)}</span>
            <em>{formatPercent(player.winRate)} WR</em>
          </div>
        </article>
      ))}
    </div>
  );
}

function TournamentMatrix({ tournaments }: Readonly<{ tournaments: TournamentAnalyticsMetric[] }>) {
  if (tournaments.length === 0) {
    return <AnalyticsEmptyBlock title="No tournament metrics available." detail="Tournament aggregates require processed match analytics." />;
  }

  return (
    <div className="analytics-real-table-wrap">
      <table className="analytics-real-table">
        <thead>
          <tr>
            <th>Tournament</th>
            <th>Matches</th>
            <th>Duration</th>
            <th>Avg KDA</th>
            <th>Teams</th>
            <th>Top Heroes</th>
          </tr>
        </thead>
        <tbody>
          {tournaments.map((tournament) => (
            <tr key={tournament.tournamentId}>
              <td>
                <strong>{tournament.tournamentName}</strong>
                <span>Official metric</span>
              </td>
              <td>{tournament.gamesPlayed}</td>
              <td>{secondsToDuration(tournament.avgDurationSeconds)}</td>
              <td>{tournament.avgKda.toFixed(2)}</td>
              <td>{tournament.teamsCount}</td>
              <td>
                {tournament.mostPickedHeroes.length > 0
                  ? tournament.mostPickedHeroes
                    .slice(0, 3)
                    .map((hero) => hero.localizedName)
                    .join(", ")
                  : "No data"}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}


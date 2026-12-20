"use client";

import { ArrowLeft, RefreshCw } from "lucide-react";
import Link, { useLinkStatus } from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useCallback, useEffect, useMemo, useState } from "react";

import { manageTournamentHref, publicTournamentHref, replaceTournamentView } from "@/lib/organizer-links";
import { loginHref } from "@/lib/route-access";
import { useCurrentUserProfile } from "@/components/current-user-profile-context";
import { useMatchFilters } from "@/components/tournaments/match-filters";
import { usePublicSeriesGames } from "@/components/tournaments/series-game-links";
import { TournamentAnalyticsView } from "@/components/tournaments/tournament-analytics";
import { TournamentBanner } from "@/components/tournaments/tournament-image";
import { TournamentNotFound } from "@/components/tournaments/tournament-not-found";
import {
  TournamentRegistration,
  registrationStatusLabel,
  registrationStatusPill
} from "@/components/tournaments/tournament-registration";
import { StagesView } from "@/components/tournaments/tournament-stages";
import { MatchesView, StandingsView, TeamsView } from "@/components/tournaments/tournament-views";
import {
  useTournamentRegistration,
  type TournamentRegistrationState
} from "@/components/tournaments/use-tournament-registration";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { EmptyState } from "@/components/ui/ui";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import type { TournamentRegistrationContext } from "@/lib/tournament-registration-context";
import type { TournamentAnalyticsMetric } from "@/lib/analytics-data";
import {
  getPublicTournamentStandings,
  type PublicGroupsStandingsData
} from "@/lib/tournament-group-data";
import { getPublicTournamentBracket, type TournamentBracket } from "@/lib/tournament-bracket-data";
import type { TournamentMatch } from "@/lib/tournament-match-data";
import { bracketTabStages, playoffTeamIds, scheduleSections, stageLabel, tournamentStages } from "@/lib/tournament-stages";
import { getPublicTournamentPage } from "@/lib/tournament-data";
import { publicGamesQuery } from "@/lib/public-games-data";
import { teamSlugsById, type PublicTournamentTeam } from "@/lib/public-tournament-teams";
import {
  formatTournamentFormat,
  hasAnnouncedPrize,
  tournamentPhase,
  tournamentPhaseLabel
} from "@/lib/tournament-phase";
import type { Tournament } from "@/lib/types";
import { classNames, formatDateTime } from "@/lib/utils";

import "./tournaments.css";

type DetailTab = "matches" | "standings" | "bracket" | "teams" | "analytics";

const PLACEHOLDER_DESCRIPTION = "No tournament description available.";

interface TournamentDetailProps {
  analytics: TournamentAnalyticsMetric | null;
  initialBracket: TournamentBracket | null;
  initialGroups: PublicGroupsStandingsData;
  initialMatches: TournamentMatch[];
  initialRegistration?: TournamentRegistrationContext | null;
  /** The approved teams with their roster snapshots, from the same detail request as the schedule. */
  initialTeams: PublicTournamentTeam[];
  loadErrors: string[];
  referenceTime: number;
  tournament: Tournament;
}

function tournamentView(
  tournament: Tournament,
  tabs: ReadonlyArray<{ id: DetailTab }>,
  stages: ReturnType<typeof bracketTabStages>,
  phase: ReturnType<typeof tournamentPhase>,
  chosenTab: string | null
) {
  const isClosed = phase === "finished";
  const robin = tournament.format === "round_robin";
  let preferred: DetailTab = "matches";
  if ((isClosed || phase === "live") && stages.length) preferred = "bracket";
  if (isClosed && robin) preferred = "standings";
  const defaultTab = tabs.find((tab) => tab.id === preferred)?.id ?? tabs[0]?.id ?? null;
  const qualifiers = isClosed && robin ? 1 : 0;
  const activeTab = chosenTab && tabs.some((tab) => tab.id === chosenTab) ? chosenTab : defaultTab;
  return { activeTab, qualifiers };
}

function tournamentSummary(tournament: Tournament, phase: ReturnType<typeof tournamentPhase>) {
  let phaseClass = "ui-pill";
  if (phase === "live") phaseClass += " ui-pill-accent";
  if (phase === "registration") phaseClass += " ui-pill-ok";
  const facts = [
    formatTournamentFormat(tournament.format),
    tournament.teamSize ? `${tournament.teamSize}v${tournament.teamSize}` : null,
    tournament.startsAt ? `Starts ${formatDateTime(tournament.startsAt)}` : "Start date TBD",
    tournament.teamsCount > 0
      ? `${tournament.registrationsCount} / ${tournament.teamsCount} teams`
      : `${tournament.registrationsCount} teams`,
    hasAnnouncedPrize(tournament.prizePool) ? tournament.prizePool : null
  ].filter(Boolean);
  return { facts, phaseClass };
}

export function TournamentDetail({
  analytics,
  initialBracket,
  initialGroups,
  initialMatches,
  initialRegistration,
  initialTeams,
  loadErrors,
  referenceTime,
  tournament: initialTournament
}: Readonly<TournamentDetailProps>) {
  const shellProfile = useCurrentUserProfile();
  const [latestTournament, setLatestTournament] = useState<{ baseline: Tournament; value: Tournament | null } | null>(null);
  const [lastRefreshAt, setLastRefreshAt] = useState(0);
  const lastPublicCheck = latestTournament?.baseline === initialTournament ? latestTournament : null;
  const tournament = lastPublicCheck?.value ?? initialTournament;
  const isUnavailable = lastPublicCheck?.value === null;
  const now = Math.max(lastRefreshAt, referenceTime);
  const registration = useTournamentRegistration(tournament, now, shellProfile, initialRegistration);
  const [groups, setGroups] = useState(initialGroups);
  const [bracket, setBracket] = useState(initialBracket);
  const [matches, setMatches] = useState(initialMatches);
  const { controls, filtered, limit, more } = useMatchFilters(matches);
  const [teams, setTeams] = useState(initialTeams);
  const teamSlugs = useMemo(() => teamSlugsById(teams), [teams]);
  const playoffTeams = useMemo(() => tournament.format === "groups_playoff" ? playoffTeamIds(matches) : undefined,
    [matches, tournament.format]);
  const sections = useMemo(() => scheduleSections(filtered, limit), [filtered, limit]);
  const stages = useMemo(() => bracketTabStages(tournamentStages(matches, groups.groups)), [groups.groups, matches]);
  const router = useRouter();
  const [positionsOpen, setPositionsOpen] = useState(false);
  const [panelOpen, setPanelOpen] = useState(false);
  const searchParams = useSearchParams();
  const chosenTab = searchParams.get("view");
  // Links to the game pages; loaded in the browser and left out when the request fails.
  const [gamesRefresh, setGamesRefresh] = useState(0);
  const gamesBySeries = usePublicSeriesGames(publicGamesQuery({ tournamentId: tournament.id }), gamesRefresh);
  const phase = tournamentPhase(tournament);
  const isClosed = phase === "finished";

  const reloadRegistration = registration.reload;
  const shouldReloadRegistration = registration.state === "ready" || registration.state === "error";
  const tournamentId = tournament.id;

  const refresh = useCallback(async () => {
    // One detail request carries the tournament, its groups and its schedule (#168).
    const page = await getPublicTournamentPage(initialTournament.id);
    const currentTournament = page?.tournament ?? null;
    setLatestTournament({ baseline: initialTournament, value: currentTournament });
    if (!page || (page.tournament.status === "finished" && isClosed)) {
      return;
    }

    setLastRefreshAt(Date.now());
    setGamesRefresh((current) => current + 1);
    setMatches(page.matches);
    setTeams(page.teams);
    const [standingsResult, bracketResult] = await Promise.allSettled([
      getPublicTournamentStandings(tournamentId),
      getPublicTournamentBracket(tournamentId),
      shouldReloadRegistration ? reloadRegistration() : Promise.resolve()
    ]);

    setGroups((current) => ({
      groups: page.groups,
      standings: standingsResult.status === "fulfilled" ? standingsResult.value : current.standings
    }));
    if (bracketResult.status === "fulfilled") setBracket(bracketResult.value);
    const failed = [standingsResult, bracketResult].find((result) => result.status === "rejected");

    if (failed?.status === "rejected") {
      throw failed.reason;
    }
  }, [initialTournament, isClosed, reloadRegistration, shouldReloadRegistration, tournamentId]);

  const live = useTournamentLiveRefresh({
    enabled: !isUnavailable,
    hiddenIntervalMs: 60_000,
    intervalMs: isClosed ? 60_000 : 30_000,
    label: "public tournament",
    onRefresh: refresh
  });

  if (isUnavailable) {
    return <TournamentNotFound />;
  }

  const rankedGroups = groups.groups.filter((group) => group.format !== "knockout");
  const tabs: Array<{ count: number; id: DetailTab; label: string }> = [
    { count: matches.length, id: "matches" as const, label: "Matches" },
    { count: rankedGroups.length, id: "standings" as const, label: "Standings" },
    { count: stages.length, id: "bracket" as const, label: "Bracket" },
    { count: teams.length, id: "teams" as const, label: "Teams" },
    { count: matches.length, id: "analytics" as const, label: "Analytics" }
  ].filter((tab) => tab.count > 0);
  const { activeTab, qualifiers } = tournamentView(tournament, tabs, stages, phase, chosenTab);

  const { facts, phaseClass } = tournamentSummary(tournament, phase);

  return (
    <div className="ui-page td">
      <Link className="ui-link td-back" href="/turnirji">
        <ArrowLeft aria-hidden="true" size={14} /> Tournaments
      </Link>

      <header className="td-header">
        <TournamentBanner imageUrl={tournament.imageUrl} />
        <div className="td-header-main">
          <div className="ui-row">
            <h1 className="ui-page-title">{tournament.title}</h1>
            <span className={phaseClass}>
              {tournamentPhaseLabel(tournament, now)}
            </span>
          </div>
          <p className="td-facts-line">{facts.join(" · ")}</p>
          {tournament.description && tournament.description !== PLACEHOLDER_DESCRIPTION && (
            <p className="td-description">{tournament.description}</p>
          )}
        </div>
        <HeaderAction
          activeTab={activeTab}
          onOpen={() => registration.positionProblem ? setPositionsOpen(true) : setPanelOpen(true)}
          panelOpen={panelOpen}
          registration={registration}
          tournament={tournament}
        />
      </header>

      {positionsOpen && registration.positionProblem && (
        <ConfirmDialog title="Set your team’s positions" confirmLabel="Set positions" isWorking={false}
          onCancel={() => setPositionsOpen(false)} onConfirm={() => {
            setPositionsOpen(false);
            router.push("/ekipe");
          }}>
          <p>{registration.positionProblem}</p>
        </ConfirmDialog>
      )}
      {panelOpen && (
        <TournamentRegistration onClose={() => setPanelOpen(false)} registration={registration} tournament={tournament} />
      )}

      {loadErrors.length > 0 && (
        <p className="ui-alert ui-alert-error">Some tournament data couldn&apos;t be loaded: {loadErrors.join(" ")}</p>
      )}

      {tabs.length > 0 && activeTab ? (
        <section className="ui-section">
          <div className="td-tabbar">
            <div aria-label="Tournament views" className="tl-filters" role="tablist">
              {tabs.map((tab) => (
                <button
                  aria-selected={activeTab === tab.id}
                  className={classNames("tl-filter", activeTab === tab.id && "is-active")}
                  key={tab.id}
                  onClick={() => replaceTournamentView({ view: tab.id })}
                  role="tab"
                  type="button"
                >
                  {tab.label}
                </button>
              ))}
            </div>
            {!isClosed && <LiveStatus live={live} />}
          </div>
          <div role="tabpanel">
            {activeTab === "matches" && (
              <div className="ui-stack">
                {matches.length > 8 || filtered.length < matches.length ? controls : null}
                {filtered.length ? (
                  sections.map(({ stage, rows }) => (
                    <section key={stage} className="ui-section">
                      {sections.length > 1 && <h2 className="ui-section-title">{stageLabel(stage)}</h2>}
                      <MatchesView gamesBySeries={gamesBySeries} matches={rows} />
                    </section>
                  ))
                ) : <p className="ui-muted">No matches found for these filters.</p>}
                {more(filtered.length)}
              </div>
            )}
            {activeTab === "standings" && (
              <StandingsView
                advanceCount={qualifiers}
                playoffTeams={playoffTeams}
                groups={rankedGroups}
                standings={groups.standings}
                teamSlugs={teamSlugs}
              />
            )}
            {activeTab === "bracket" && (
              <StagesView
                bracket={bracket}
                matches={matches}
                refreshKey={lastRefreshAt}
                stages={stages}
                standings={groups.standings}
                teamSlugs={teamSlugs}
                tournamentId={tournament.id}
              />
            )}
            {activeTab === "teams" && <TeamsView teams={teams} />}
            {activeTab === "analytics" && <TournamentAnalyticsView tournamentId={tournament.id} />}
          </div>
        </section>
      ) : (
        <EmptyState
          detail="Matches, standings, the bracket and the teams show up here once the organizer publishes them."
          title="Nothing to show yet."
        />
      )}

      {analytics && analytics.gamesPlayed > 0 && <StatsSection analytics={analytics} tournamentId={tournament.id} />}
    </div>
  );
}

function ApplicationAction({ registration, canReapply, onOpen, panelOpen }: Readonly<{
  registration: NonNullable<TournamentRegistrationState["registration"]>;
  canReapply: boolean;
  onOpen: () => void;
  panelOpen: boolean;
}>) {
  const status = registration.displayStatus;
  return (
    <div className="td-cta">
      <span className={registrationStatusPill(status)}>
        {registration.status === "approved" ? "Registered" : "Application"} · {registrationStatusLabel(status)}
      </span>
      {!panelOpen ? (
        <button className={canReapply ? "ui-button ui-button-primary" : "ui-button ui-button-ghost"} onClick={onOpen} type="button">
          {canReapply ? "Reapply" : "View registration"}
        </button>
      ) : null}
    </div>
  );
}

function ManageTournamentLabel() {
  const { pending } = useLinkStatus();
  return <span aria-live="polite">{pending ? "Opening tournament…" : "Manage tournament"}</span>;
}

function HeaderAction({
  activeTab,
  onOpen,
  panelOpen,
  registration: reg,
  tournament
}: Readonly<{
  activeTab: string | null;
  onOpen: () => void;
  panelOpen: boolean;
  registration: TournamentRegistrationState;
  tournament: Tournament;
}>) {
  const stage = useSearchParams().get("stage");
  if (reg.state === "loading") {
    return <span aria-hidden="true" className="ui-bone td-cta-bone" />;
  }

  if (reg.manageableTournamentId) {
    const href = manageTournamentHref(reg.manageableTournamentId, tournament.slug, activeTab, stage);
    return (
      <Link className="ui-button ui-button-primary" href={href}>
        <ManageTournamentLabel />
      </Link>
    );
  }

  if (reg.registration) {
    return <ApplicationAction onOpen={onOpen} panelOpen={panelOpen} registration={reg.registration} canReapply={reg.canReapply} />;
  }

  if (!reg.acceptsRegistrations || reg.full) {
    return null;
  }

  if (reg.state === "anonymous") {
    return (
      <Link className="ui-button ui-button-primary" href={loginHref(publicTournamentHref(tournament.slug, activeTab))}>
        Sign in to register
      </Link>
    );
  }

  if (reg.state !== "ready" || reg.isOrganizer) {
    return null;
  }

  if (!reg.hasTeam) {
    return (
      <Link className="ui-button ui-button-ghost" href="/ekipe">
        Join a team to register
      </Link>
    );
  }

  if (!reg.isCaptain) {
    return <span className="ui-muted td-cta-note">Only your captain can register {reg.data?.team?.name}.</span>;
  }

  return panelOpen ? null : (
    <button className="ui-button ui-button-primary" onClick={onOpen} type="button">
      Register your team
    </button>
  );
}

function LiveStatus({ live }: Readonly<{ live: ReturnType<typeof useTournamentLiveRefresh> }>) {
  const [now, setNow] = useState(() => Date.now());

  useEffect(() => {
    const timer = window.setInterval(() => setNow(Date.now()), 10_000);

    return () => window.clearInterval(timer);
  }, []);

  const isFailing = live.status === "error" || live.status === "reconnecting";
  let label = "Live updates on";

  if (isFailing) {
    label = "Reconnecting…";
  } else if (live.lastUpdated) {
    const seconds = Math.max(0, Math.round((now - live.lastUpdated.getTime()) / 1000));
    if (seconds < 10) label = "Updated just now";
    else if (seconds < 60) label = `Updated ${seconds}s ago`;
    else label = `Updated ${Math.round(seconds / 60)}m ago`;
  }

  return (
    <button
      className={classNames("ui-button ui-button-quiet ui-button-sm td-live", isFailing && "is-failing")}
      onClick={() => void live.refreshNow()}
      title="Refresh now"
      type="button"
    >
      <RefreshCw aria-hidden="true" size={13} />
      {label}
    </button>
  );
}

function StatsSection({ analytics, tournamentId }: Readonly<{ analytics: TournamentAnalyticsMetric; tournamentId: string }>) {
  const duration = analytics.avgDurationSeconds && analytics.avgDurationSeconds > 0
    ? `${Math.floor(analytics.avgDurationSeconds / 60)}:${String(Math.round(analytics.avgDurationSeconds % 60)).padStart(2, "0")}`
    : "—";
  const stats: Array<[string, string]> = [
    ["Games analyzed", String(analytics.gamesPlayed)],
    ["Avg game length", duration],
    ["Avg KDA", analytics.avgKda > 0 ? analytics.avgKda.toFixed(2) : "—"],
    ["Heroes picked", String(analytics.heroesPickedCount)]
  ];

  return (
    <section className="ui-section">
      <div className="ui-section-head">
        <h2 className="ui-section-title">Stats</h2>
        <Link className="ui-link" href={`/stats?tournamentId=${encodeURIComponent(tournamentId)}`}>Full stats</Link>
      </div>
      <div className="ui-card td-stats">
        {stats.map(([label, value]) => (
          <div className="ui-stat" key={label}>
            <span className="ui-label">{label}</span>
            <strong className="td-stat-value">{value}</strong>
          </div>
        ))}
      </div>
      {analytics.mostPickedHeroes.length > 0 ? (
        <p className="ui-muted">
          Most picked: {analytics.mostPickedHeroes.slice(0, 5).map((hero) => `${hero.localizedName} (${hero.picks})`).join(", ")}
        </p>
      ) : null}
    </section>
  );
}

"use client";

import Link from "next/link";
import { useRouter, useSearchParams } from "next/navigation";
import { useMemo } from "react";

import { publicTournamentHref } from "@/lib/organizer-links";
import { TournamentThumb } from "@/components/tournaments/tournament-image";
import { EmptyState } from "@/components/ui/ui";
import { useTournamentLiveRefresh } from "@/hooks/use-tournament-live-refresh";
import {
  acceptsRegistrationChanges,
  compareTournaments,
  formatShortDate,
  formatTournamentFormat,
  hasAnnouncedPrize,
  tournamentPhase,
  tournamentPhaseLabel,
  type TournamentFilter
} from "@/lib/tournament-phase";
import type { Tournament } from "@/lib/types";
import { classNames } from "@/lib/utils";

const filters: Array<{ label: string; value: TournamentFilter }> = [
  { label: "All", value: "all" },
  { label: "Open", value: "registration" },
  { label: "Upcoming", value: "upcoming" },
  { label: "Live", value: "live" },
  { label: "Finished", value: "finished" }
];

const pillClass: Record<Exclude<TournamentFilter, "all">, string> = {
  finished: "ui-pill",
  live: "ui-pill ui-pill-accent",
  registration: "ui-pill ui-pill-ok",
  upcoming: "ui-pill"
};

export function RetryTournaments() {
  const router = useRouter();
  return (
    <button className="ui-button ui-button-ghost ui-button-sm" type="button" onClick={() => router.refresh()}>
      Try again
    </button>
  );
}

export function TournamentList({ referenceTime, tournaments }: Readonly<{ referenceTime: number; tournaments: Tournament[] }>) {
  const search = useSearchParams();
  const filter = filters.find((option) => option.value === search.get("filter"))?.value ?? "all";

  function setFilter(next: TournamentFilter) {
    const url = new URL(window.location.href);
    if (next === "all") url.searchParams.delete("filter");
    else url.searchParams.set("filter", next);
    window.history.replaceState(null, "", url);
  }
  const router = useRouter();

  useTournamentLiveRefresh({
    enabled: tournaments.some((tournament) => acceptsRegistrationChanges(tournament.status)),
    hiddenIntervalMs: 0,
    intervalMs: 30_000,
    label: "public tournament list",
    onRefresh: () => router.refresh()
  });

  const sorted = useMemo(
    () => [...tournaments].sort(compareTournaments(referenceTime)),
    [referenceTime, tournaments]
  );
  const counts = useMemo(() => {
    const next: Record<TournamentFilter, number> = { all: 0, finished: 0, live: 0, registration: 0, upcoming: 0 };

    for (const tournament of tournaments) {
      next.all += 1;
      next[tournamentPhase(tournament)] += 1;
    }

    return next;
  }, [tournaments]);
  const visible = filter === "all" ? sorted : sorted.filter((tournament) => tournamentPhase(tournament) === filter);

  return (
    <div className="ui-stack tl">
      <fieldset aria-label="Filter tournaments" className="tl-filters">
        {filters.map((option) => (
          <button
            aria-pressed={filter === option.value}
            className={classNames("tl-filter", filter === option.value && "is-active")}
            disabled={option.value !== "all" && counts[option.value] === 0}
            key={option.value}
            onClick={() => setFilter(option.value)}
            type="button"
          >
            {option.label}
            <span>{counts[option.value]}</span>
          </button>
        ))}
      </fieldset>

      {visible.length === 0 ? (
        <EmptyState title="No tournaments in this view." />
      ) : (
        <ul aria-live="polite" className="ui-card ui-card-flush tl-rows">
          <li aria-hidden="true" className="tl-row tl-row-head">
            <span>Tournament</span>
            <span>Starts</span>
            <span>Teams</span>
            <span>Status</span>
          </li>
          {visible.map((tournament) => {
            const phase = tournamentPhase(tournament);
            const fill = tournament.teamsCount > 0
              ? Math.min(100, Math.round((tournament.registrationsCount / tournament.teamsCount) * 100))
              : 0;

            return (
              <li key={tournament.id}>
                <Link className="tl-row" href={publicTournamentHref(tournament.slug)}>
                  <span className="tl-title-cell">
                    <TournamentThumb imageUrl={tournament.imageUrl} title={tournament.title} />
                    <span className="tl-title">
                      <strong>{tournament.title}</strong>
                      <span className="ui-muted">
                        {formatTournamentFormat(tournament.format)}
                        {tournament.teamSize ? ` · ${tournament.teamSize}v${tournament.teamSize}` : ""}
                        {hasAnnouncedPrize(tournament.prizePool) ? ` · ${tournament.prizePool}` : ""}
                      </span>
                    </span>
                  </span>
                  <span className="tl-cell">
                    <span className="tl-cell-label">Starts</span>
                    {formatShortDate(tournament.startsAt)}
                  </span>
                  <span className="tl-cell tl-teams">
                    <span className="tl-cell-label">Teams</span>
                    <span className="tl-teams-count" title="Approved teams">
                      {tournament.registrationsCount}
                      {tournament.teamsCount > 0 ? <span className="ui-muted"> / {tournament.teamsCount}</span> : null}
                    </span>
                    {tournament.teamsCount > 0 ? (
                      <span aria-hidden="true" className="tl-meter">
                        <span style={{ width: `${fill}%` }} />
                      </span>
                    ) : null}
                  </span>
                  <span className="tl-cell">
                    <span className={pillClass[phase]}>{tournamentPhaseLabel(tournament, referenceTime)}</span>
                  </span>
                </Link>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

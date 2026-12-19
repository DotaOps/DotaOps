"use client";

import {
  formatLabel,
  formatWhen,
  organizerHref,
  tournamentStatusPill,
  tournamentStatusText,
  useOrganizerTimeZone
} from "@/components/organizer/organizer-shared";
import { EmptyState, PageHeader } from "@/components/ui/ui";
import type { OrganizerTournament, OrganizerTournamentStatus } from "@/lib/organizer-tournament-data";

const statusRank: Record<OrganizerTournamentStatus, number> = {
  archived: 5,
  draft: 3,
  finished: 4,
  live: 0,
  published: 1,
  registration: 1
};

function startTime(tournament: OrganizerTournament) {
  return tournament.startsAt ? new Date(tournament.startsAt).getTime() : Number.MAX_SAFE_INTEGER;
}

/** Tournaments needing a review first, then live, open, drafts, finished and archived. */
export function OrganizerList({
  onCreate,
  onOpen,
  pendingById,
  tournaments
}: {
  onCreate: () => void;
  onOpen: (href: string) => void;
  pendingById: Record<string, number>;
  tournaments: OrganizerTournament[];
}) {
  const timeZone = useOrganizerTimeZone();
  const ordered = [...tournaments].sort((left, right) => {
    const pendingDiff = Number((pendingById[right.id] ?? 0) > 0) - Number((pendingById[left.id] ?? 0) > 0);
    const rankDiff = statusRank[left.status] - statusRank[right.status];
    const isPast = statusRank[left.status] >= 4;

    return pendingDiff || rankDiff || (isPast ? startTime(right) - startTime(left) : startTime(left) - startTime(right));
  });
  const totalPending = Object.values(pendingById).reduce((sum, count) => sum + count, 0);

  return (
    <div className="ui-page ui-page-full org">
      <PageHeader
        actions={
          <button className="ui-button ui-button-primary" onClick={onCreate} type="button">
            New tournament
          </button>
        }
        subtitle={
          totalPending > 0
            ? `${totalPending} ${totalPending === 1 ? "registration is" : "registrations are"} waiting for your review.`
            : tournaments.length > 0
              ? "Nothing waiting for review."
              : undefined
        }
        title="Organizer"
      />

      {ordered.length === 0 ? (
        <EmptyState
          action={
            <button className="ui-button ui-button-primary" onClick={onCreate} type="button">
              Create your first tournament
            </button>
          }
          detail="Set the format and dates, then publish it to open registration."
          title="No tournaments yet."
        />
      ) : (
        <ul className="ui-card ui-card-flush org-list">
          {ordered.map((tournament) => {
            const pending = pendingById[tournament.id] ?? 0;
            const when = formatWhen(tournament.startsAt, timeZone);
            const href = organizerHref(tournament, tournament.viewerRole === "analyst" ? "analytics"
              : tournament.viewerRole === "referee" || (tournament.status === "live" && pending === 0) ? "matches" : "registrations");

            return (
              <li key={tournament.id}>
                <a
                  className="org-list-row"
                  href={href}
                  onClick={(event) => {
                    if (event.metaKey || event.ctrlKey || event.shiftKey || event.button !== 0) return;
                    event.preventDefault();
                    onOpen(href);
                  }}
                >
                  <span className="org-list-main">
                    <span className="org-list-title">{tournament.title}</span>
                    <span className="ui-muted org-sub">
                      {[formatLabel(tournament.format), when ? `Starts ${when}` : "No start date",
                        tournament.viewerRole === "analyst" ? "Analyst" : tournament.viewerRole === "referee" ? "Referee" : null]
                        .filter(Boolean).join(" · ")}
                    </span>
                  </span>
                  <span className="org-list-teams ui-num ui-muted" title="Approved teams">
                    {tournament.registrationsCount}/{tournament.maxTeams}
                  </span>
                  <span className="org-list-status">
                    {pending > 0 ? <span className="ui-pill ui-pill-warn">{pending} to review</span> : null}
                    <span className={tournamentStatusPill(tournament)}>{tournamentStatusText(tournament)}</span>
                  </span>
                </a>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

"use client";

import Link from "next/link";

import {
  formatLabel,
  formatWhen,
  tournamentStatusPill,
  tournamentStatusText,
  useOrganizerTimeZone
} from "@/components/organizer/organizer-shared";
import { EmptyState, PageHeader } from "@/components/ui/ui";
import { defaultOrganizerTab, NEW_TOURNAMENT_HREF, organizerHref } from "@/lib/organizer-links";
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

function reviewSummary(count: number, hasTournaments: boolean) {
  if (count === 0) return hasTournaments ? "Nothing waiting for review." : undefined;
  if (count === 1) return "1 registration is waiting for your review.";
  return `${count} registrations are waiting for your review.`;
}

function staffLabel(role: OrganizerTournament["viewerRole"]) {
  if (role === "analyst") return "Analyst";
  if (role === "referee") return "Referee";
  return null;
}

/** Tournaments needing a review first, then live, open, drafts, finished and archived. */
export function OrganizerList({
  pendingById,
  tournaments
}: Readonly<{
  pendingById: Record<string, number>;
  tournaments: OrganizerTournament[];
}>) {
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
          <Link className="ui-button ui-button-primary" href={NEW_TOURNAMENT_HREF}>
            New tournament
          </Link>
        }
        subtitle={reviewSummary(totalPending, tournaments.length > 0)}
        title="Organizer"
      />

      {ordered.length === 0 ? (
        <EmptyState
          action={
            <Link className="ui-button ui-button-primary" href={NEW_TOURNAMENT_HREF}>
              Create your first tournament
            </Link>
          }
          detail="Set the format and dates, then publish it to open registration."
          title="No tournaments yet."
        />
      ) : (
        <ul className="ui-card ui-card-flush org-list">
          {ordered.map((tournament) => {
            const pending = pendingById[tournament.id] ?? 0;
            const when = formatWhen(tournament.startsAt, timeZone);
            const view = pending > 0 ? "registrations" : defaultOrganizerTab(tournament.status, tournament.viewerRole);
            const href = organizerHref(tournament, view);

            return (
              <li key={tournament.id}>
                <Link className="org-list-row" href={href}>
                  <span className="org-list-main">
                    <span className="org-list-title">{tournament.title}</span>
                    <span className="ui-muted org-sub">
                      {[formatLabel(tournament.format), when ? `Starts ${when}` : "No start date",
                        staffLabel(tournament.viewerRole)]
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
                </Link>
              </li>
            );
          })}
        </ul>
      )}
    </div>
  );
}

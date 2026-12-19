"use client";

import { formatWhen } from "@/components/organizer/organizer-shared";
import { EmptyState } from "@/components/ui/ui";
import type { OrganizerTournament } from "@/lib/organizer-tournament-data";
import { acceptsRegistrationChanges, isTournamentWindowOpen } from "@/lib/tournament-phase";
import type { TournamentRegistration } from "@/lib/tournament-registration-data";

export type ReviewAction = "approve" | "check-in" | "reject" | "waitlist";

function teamLine(registration: TournamentRegistration) {
  return [
    registration.attempt === 2 ? "Final application" : null,
    registration.captainNickname ? `Captain ${registration.captainNickname}` : null,
    registration.members.length > 0 ? `${registration.members.length} players` : null,
    formatWhen(registration.createdAt)
  ]
    .filter(Boolean)
    .join(" · ");
}

function TeamCell({ registration }: { registration: TournamentRegistration }) {
  return (
    <div className="org-reg-team">
      <span className="org-reg-name">
        {registration.teamName}
        {registration.teamTag ? <span className="ui-muted"> {registration.teamTag}</span> : null}
      </span>
      <span className="ui-muted org-sub">{teamLine(registration)}</span>
      {registration.members.length > 0 ? (
        <details className="org-roster">
          <summary>Roster</summary>
          {registration.members.map((member) => member.displayName || member.nickname).join(" · ")}
        </details>
      ) : null}
      {registration.message ? <span className="org-reg-message">&ldquo;{registration.message}&rdquo;</span> : null}
    </div>
  );
}

/** Pending reviews first, then accepted teams, with the rest folded away. */
export function OrganizerRegistrations({
  isMutating,
  onReview,
  referenceTime,
  registrations,
  tournament
}: {
  isMutating: boolean;
  onReview: (registration: TournamentRegistration, action: ReviewAction) => void;
  referenceTime: number;
  registrations: TournamentRegistration[];
  tournament: OrganizerTournament;
}) {
  const pending = registrations.filter((registration) => registration.status === "pending");
  const accepted = registrations
    .filter((registration) => registration.status === "approved")
    .sort((left, right) => (left.seedNumber ?? 999) - (right.seedNumber ?? 999));
  const waitlisted = registrations.filter((registration) => registration.status === "waitlisted");
  const rejected = registrations.filter((registration) => registration.status === "rejected");
  const full = accepted.length >= tournament.maxTeams;
  const checkedIn = accepted.filter((registration) => registration.displayStatus === "checked-in").length;
  const canReview = acceptsRegistrationChanges(tournament.status);
  const canCheckIn = canReview && tournament.settings.checkInEnabled &&
    isTournamentWindowOpen(referenceTime, tournament.checkInOpensAt, tournament.checkInClosesAt);
  const canRejectNoShow = canReview && tournament.settings.checkInEnabled &&
    Boolean(tournament.checkInClosesAt && Date.parse(tournament.checkInClosesAt) < referenceTime);

  if (registrations.length === 0) {
    return (
      <EmptyState
        detail={
          tournament.status === "draft"
            ? "Publish the tournament to open registration."
            : "Teams that register show up here for review."
        }
        title="No registrations yet."
      />
    );
  }

  return (
    <div className="ui-stack org-stack-lg">
      {full && canReview && pending.length + waitlisted.length > 0 ? (
        <p className="ui-alert">All slots are taken. You can still review applications or add teams to the waitlist.</p>
      ) : null}
      {pending.length > 0 ? (
        <section className="ui-section">
          <h2 className="ui-section-title">Waiting for review</h2>
          <ul className="ui-card ui-card-flush org-rows">
            {pending.map((registration) => (
              <li className="org-row" key={registration.id}>
                <TeamCell registration={registration} />
                <div className="org-row-actions">
                  <button
                    className="ui-button ui-button-quiet ui-button-sm"
                    disabled={isMutating || !canReview}
                    onClick={() => onReview(registration, "waitlist")}
                    type="button"
                  >
                    Waitlist
                  </button>
                  <button
                    className="ui-button ui-button-quiet ui-button-sm"
                    disabled={isMutating || !canReview}
                    onClick={() => onReview(registration, "reject")}
                    type="button"
                  >
                    Reject
                  </button>
                  <button
                    className="ui-button ui-button-primary ui-button-sm"
                    disabled={isMutating || !canReview || full}
                    onClick={() => onReview(registration, "approve")}
                    type="button"
                  >
                    Approve
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      <section className="ui-section">
        <div className="ui-section-head">
          <h2 className="ui-section-title">Accepted</h2>
          <span className="ui-muted">
            {accepted.length} of {tournament.maxTeams} slots
            {tournament.settings.checkInEnabled ? ` · ${checkedIn} checked in` : ""}
          </span>
        </div>
        {accepted.length === 0 ? (
          <p className="ui-muted">No teams accepted yet.</p>
        ) : (
          <ul className="ui-card ui-card-flush org-rows">
            {accepted.map((registration) => {
              const isCheckedIn = registration.displayStatus === "checked-in";

              return (
                <li className="org-row" key={registration.id}>
                  <span className="org-seed ui-muted">{registration.seedNumber ?? "–"}</span>
                  <TeamCell registration={registration} />
                  <div className="org-row-actions">
                    {isCheckedIn ? (
                      <span className="ui-pill ui-pill-ok">Checked in</span>
                    ) : null}
                    {!isCheckedIn && canCheckIn ? (
                      <button
                        className="ui-button ui-button-ghost ui-button-sm"
                        disabled={isMutating}
                        onClick={() => onReview(registration, "check-in")}
                        type="button"
                      >
                        Check in
                      </button>
                    ) : null}
                    {!isCheckedIn && canReview && !canRejectNoShow ? (
                      <button
                        className="ui-button ui-button-quiet ui-button-sm"
                        disabled={isMutating}
                        onClick={() => onReview(registration, "waitlist")}
                        type="button"
                      >
                        Move to waitlist
                      </button>
                    ) : null}
                    {!isCheckedIn && canRejectNoShow ? (
                      <button
                        className="ui-button ui-button-quiet ui-button-sm"
                        disabled={isMutating}
                        onClick={() => onReview(registration, "reject")}
                        type="button"
                      >
                        Reject
                      </button>
                    ) : null}
                  </div>
                </li>
              );
            })}
          </ul>
        )}
      </section>

      {waitlisted.length > 0 ? (
        <section className="ui-section">
          <h2 className="ui-section-title">Waitlist ({waitlisted.length})</h2>
          <ul className="ui-card ui-card-flush org-rows">
            {waitlisted.map((registration) => (
              <li className="org-row" key={registration.id}>
                <TeamCell registration={registration} />
                {canReview ? (
                  <div className="org-row-actions">
                    <button className="ui-button ui-button-quiet ui-button-sm" disabled={isMutating}
                      onClick={() => onReview(registration, "reject")} type="button">Reject</button>
                    <button className="ui-button ui-button-ghost ui-button-sm" disabled={isMutating || full}
                      onClick={() => onReview(registration, "approve")} type="button">Approve</button>
                  </div>
                ) : null}
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      {rejected.length > 0 ? (
        <details className="org-fold">
          <summary>Rejected ({rejected.length})</summary>
          <ul className="ui-card ui-card-flush org-rows">
            {rejected.map((registration) => (
              <li className="org-row" key={registration.id}>
                <TeamCell registration={registration} />
                <span className="ui-muted">{registration.attempt === 1 ? "Rejected · 1 of 2" : "No attempts left"}</span>
              </li>
            ))}
          </ul>
        </details>
      ) : null}
    </div>
  );
}

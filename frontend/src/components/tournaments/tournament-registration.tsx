"use client";

import { AlertTriangle } from "lucide-react";
import Link from "next/link";
import { useState } from "react";
import type { SubmitEvent } from "react";

import type { TournamentRegistrationState } from "@/components/tournaments/use-tournament-registration";
import type { RegistrationStatus } from "@/lib/tournament-registration-data";
import type { Tournament } from "@/lib/types";
import { formatDateTime } from "@/lib/utils";

const statusText: Record<RegistrationStatus, string> = {
  approved: "Approved",
  "checked-in": "Checked in",
  pending: "Pending review",
  rejected: "Rejected",
  waitlisted: "Waitlisted"
};

const statusPill: Record<RegistrationStatus, string> = {
  approved: "ui-pill ui-pill-ok",
  "checked-in": "ui-pill ui-pill-ok",
  pending: "ui-pill ui-pill-warn",
  rejected: "ui-pill ui-pill-accent",
  waitlisted: "ui-pill ui-pill-warn"
};

export function registrationStatusLabel(status: RegistrationStatus) {
  return statusText[status];
}

export function registrationStatusPill(status: RegistrationStatus) {
  return statusPill[status];
}

function registrationFacts(tournament: Tournament, registration: NonNullable<TournamentRegistrationState["registration"]>) {
  const facts: Array<[string, string]> = [
    ["Submitted", registration.createdAt ? formatDateTime(registration.createdAt) : "—"],
    ["Reviewed", registration.reviewedAt ? formatDateTime(registration.reviewedAt) : "Not yet"],
    ["Seed", registration.seedNumber ? `#${registration.seedNumber}` : "Not assigned"]
  ];
  if (tournament.checkInEnabled && registration.status === "approved") {
    facts.push(["Attendance", registration.checkedInAt
      ? `Confirmed · ${formatDateTime(registration.checkedInAt)}`
      : "Not confirmed by the organizer"]);
  }
  return facts;
}

/** Register form for captains, or the team's registration status once submitted. */
export function TournamentRegistration({
  onClose,
  registration: reg,
  tournament
}: Readonly<{
  onClose: () => void;
  registration: TournamentRegistrationState;
  tournament: Tournament;
}>) {
  const [contactEmail, setContactEmail] = useState("");
  const [message, setMessage] = useState("");

  async function onSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();

    if (await reg.submit({ contactEmail, message })) {
      setContactEmail("");
      setMessage("");
    }
  }

  const submitLabel = reg.canReapply ? "Send final application" : "Send registration";
  const feedback = (
    <>
      {reg.error && <p className="ui-alert ui-alert-error" role="alert">{reg.error}</p>}
      {reg.notice && <output className="ui-alert ui-alert-success">{reg.notice}</output>}
    </>
  );

  if (reg.registration && !reg.canReapply) {
    const registration = reg.registration;
    const facts = registrationFacts(tournament, registration);

    return (
      <section aria-label="Your registration" className="ui-card td-panel">
        <div className="ui-section-head">
          <div>
            <h2 className="ui-section-title">{registration.teamName}</h2>
            <p className="ui-section-desc">Your team&apos;s registration</p>
          </div>
          <span className={statusPill[registration.displayStatus]}>{statusText[registration.displayStatus]}</span>
        </div>
        {(registration.status === "pending" || registration.status === "waitlisted") && (
          <p className="ui-section-desc">Your team gets a slot when the organizer approves your application.</p>
        )}
        {registration.status === "rejected" && (
          <p className="ui-section-desc">
            {registration.attempt >= 2
              ? "Both applications were rejected. Your team has no attempts left for this tournament."
              : "The captain can reapply once while registration is open and a slot is available."}
          </p>
        )}
        <dl className="td-facts">
          {facts.map(([label, value]) => (
            <div key={label}>
              <dt className="ui-label">{label}</dt>
              <dd>{value}</dd>
            </div>
          ))}
        </dl>
        {feedback}
        <div className="ui-row">
          <button className="ui-button ui-button-quiet" onClick={onClose} type="button">
            Close
          </button>
        </div>
      </section>
    );
  }

  return (
    <form aria-label="Register your team" className="ui-card td-panel" onSubmit={onSubmit}>
      <div className="ui-section-head">
        <div>
          <h2 className="ui-section-title">Register {reg.data?.team?.name ?? "your team"}</h2>
          <p className="ui-section-desc">
            {reg.rosterCount} {reg.rosterCount === 1 ? "player" : "players"} on the roster
            {tournament.registrationClosesAt ? ` · closes ${formatDateTime(tournament.registrationClosesAt)}` : ""}
          </p>
        </div>
      </div>

      {reg.canReapply && (
        <p className="ui-alert">Your first application was rejected. Check your roster before sending the final application.</p>
      )}

      {reg.warnings.length > 0 && (
        <ul className="td-warnings">
          {reg.warnings.map((warning) => (
            <li key={warning.text}>
              <AlertTriangle aria-hidden="true" size={16} />
              <span>{warning.text}</span>
              {warning.fix && (
                <Link className="ui-link" href={warning.fix.href}>
                  {warning.fix.label}
                </Link>
              )}
            </li>
          ))}
        </ul>
      )}

      <div className="ui-form-grid">
        <label className="ui-field">
          <span>Contact email (optional)</span>
          <input
            className="ui-input"
            onChange={(event) => setContactEmail(event.target.value)}
            placeholder="captain@team.gg"
            type="email"
            value={contactEmail}
          />
          <span className="ui-field-hint">Where the organizer can reach your team.</span>
        </label>
        <label className="ui-field ui-field-wide">
          <span>Message to the organizer</span>
          <textarea
            className="ui-input"
            maxLength={1000}
            onChange={(event) => setMessage(event.target.value)}
            placeholder="Optional"
            rows={3}
            value={message}
          />
        </label>
      </div>

      {feedback}

      <div className="ui-row">
        <button className="ui-button ui-button-primary" disabled={!reg.canSubmit || reg.isMutating} type="submit">
          {reg.isMutating ? "Sending…" : submitLabel}
        </button>
        <button className="ui-button ui-button-quiet" onClick={onClose} type="button">
          Cancel
        </button>
      </div>
    </form>
  );
}

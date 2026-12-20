"use client";

import { useState } from "react";

import { useOrganizerFeedback } from "@/hooks/use-organizer-feedback";
import { apiProblem } from "@/components/organizer/organizer-shared";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import {
  listTournamentStaff,
  removeTournamentStaff,
  type TournamentStaffMember
} from "@/lib/organizer-tournament-data";

const staffRoles = {
  owner: "Owner",
  organizer: "Organizer",
  referee: "Referee",
  analyst: "Analyst"
};

export function OrganizerStaff({ archived, tournamentId }: Readonly<{ archived: boolean; tournamentId: string }>) {
  const [selected, setSelected] = useState<TournamentStaffMember | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useOrganizerFeedback();
  const staff = useAnalyticsResource({
    enabled: true,
    errorMessage: (error_) => apiProblem(error_, "Staff couldn't be loaded.").message,
    key: tournamentId,
    load: () => listTournamentStaff(tournamentId)
  });

  async function remove(member: TournamentStaffMember) {
    if (busy || archived) return;
    setBusy(true);
    setError(null);
    try {
      await removeTournamentStaff(tournamentId, member.profileId);
      staff.reload();
    } catch (error_) {
      setError(apiProblem(error_, "The staff member couldn't be removed.").message);
    } finally {
      setBusy(false);
      setSelected(null);
    }
  }

  // Keep existing access visible and revocable while new staff assignments are hidden.
  if (!staff.error && !staff.data?.some((member) => member.role !== "owner")) return null;

  return (
    <section className="ui-section ui-stack">
      <h2 className="ui-section-title">Tournament staff</h2>
      {error || staff.error ? <p className="ui-alert ui-alert-error" role="alert">{error ?? staff.error}</p> : null}
      {staff.status === "error" ? (
        <button className="ui-button ui-button-quiet" onClick={staff.reload} type="button">Try again</button>
      ) : null}
      {staff.data ? (
        <ul className="ui-card ui-card-flush org-rows">
          {staff.data.map((member) => (
            <li className="org-row" key={member.profileId}>
              <span className="org-reg-name">{member.nickname}</span>
              <div className="org-row-actions">
                <span className="ui-pill">{staffRoles[member.role]}</span>
                {member.removable && !archived ? (
                  <button
                    className="ui-button ui-button-quiet ui-button-sm"
                    disabled={busy}
                    onClick={() => setSelected(member)}
                    type="button"
                  >
                    Remove
                  </button>
                ) : null}
              </div>
            </li>
          ))}
        </ul>
      ) : null}
      {selected ? (
        <ConfirmDialog
          confirmLabel="Remove"
          danger
          isWorking={busy}
          onCancel={() => setSelected(null)}
          onConfirm={() => void remove(selected)}
          title={`Remove ${selected.nickname}?`}
        >
          <p className="ui-muted">This removes their staff access to this tournament.</p>
        </ConfirmDialog>
      ) : null}
    </section>
  );
}

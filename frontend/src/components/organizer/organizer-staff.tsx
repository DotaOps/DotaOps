"use client";

import { useState } from "react";
import type { FormEvent } from "react";

import { apiProblem } from "@/components/organizer/organizer-shared";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import {
  addTournamentStaff,
  listTournamentStaff,
  removeTournamentStaff,
  type TournamentStaffMember,
  type TournamentStaffRole
} from "@/lib/organizer-tournament-data";

const staffRoles = {
  owner: "Owner",
  organizer: "Organizer",
  referee: "Referee",
  analyst: "Analyst"
};
type AssignableRole = Exclude<TournamentStaffRole, "owner">;

export function OrganizerStaff({ archived, tournamentId }: { archived: boolean; tournamentId: string }) {
  const [nickname, setNickname] = useState("");
  const [role, setRole] = useState<AssignableRole>("organizer");
  const [selected, setSelected] = useState<TournamentStaffMember | null>(null);
  const [busy, setBusy] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const staff = useAnalyticsResource({
    enabled: true,
    errorMessage: (caught) => apiProblem(caught, "Staff couldn't be loaded.").message,
    key: tournamentId,
    load: () => listTournamentStaff(tournamentId)
  });

  async function mutate(action: () => Promise<unknown>, success: string) {
    if (busy || archived) return false;
    setBusy(true);
    setError(null);
    setNotice(null);
    try {
      await action();
      staff.reload();
      setNotice(success);
      return true;
    } catch (caught) {
      setError(apiProblem(caught, "The staff assignment couldn't be changed.").message);
      return false;
    } finally {
      setBusy(false);
    }
  }

  async function add(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    const target = nickname.trim();
    if (target && await mutate(() => addTournamentStaff(tournamentId, target, role), "Staff assignment added.")) {
      setNickname("");
    }
  }

  return (
    <section className="ui-section ui-stack">
      <h2 className="ui-section-title">Tournament staff</h2>
      {error || staff.error ? <p className="ui-alert ui-alert-error" role="alert">{error ?? staff.error}</p> : null}
      {notice ? <p className="ui-alert ui-alert-success" role="status">{notice}</p> : null}
      {staff.status === "loading" && !staff.data ? <span aria-hidden="true" className="ui-bone org-block-bone" /> : null}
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
      {!archived && staff.data ? (
        <form className="ui-row" onSubmit={(event) => void add(event)}>
          <label className="ui-field">
            <span>Organizer nickname</span>
            <input className="ui-input" disabled={busy} maxLength={60} onChange={(event) => setNickname(event.target.value)} required value={nickname} />
          </label>
          <label className="ui-field">
            <span>Staff role</span>
            <select className="ui-input" disabled={busy} onChange={(event) => setRole(event.target.value as AssignableRole)} value={role}>
              <option value="organizer">Organizer</option>
              <option value="referee">Referee</option>
              <option value="analyst">Analyst</option>
            </select>
          </label>
          <button className="ui-button ui-button-ghost" disabled={busy || !nickname.trim()} type="submit">Add staff</button>
        </form>
      ) : null}
      {selected ? (
        <ConfirmDialog
          confirmLabel="Remove"
          danger
          isWorking={busy}
          onCancel={() => setSelected(null)}
          onConfirm={() => void mutate(
            () => removeTournamentStaff(tournamentId, selected.profileId), "Staff assignment removed."
          ).then(() => setSelected(null))}
          title={`Remove ${selected.nickname}?`}
        >
          <p className="ui-muted">This removes their staff access to this tournament.</p>
        </ConfirmDialog>
      ) : null}
    </section>
  );
}

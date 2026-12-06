"use client";

import { useState } from "react";
import type { FormEvent } from "react";

import { roleLabel } from "@/components/team-management/team-shared";
import { PageHeader } from "@/components/ui/ui";
import type { CreateTeamInput, TeamInvitation, TeamJoinRequest, TeamSummary } from "@/lib/team-data";

const emptyTeam: CreateTeamInput = { description: "", name: "", region: "", slug: "", tag: "" };

/** For players without a team: answer invitations first, then create or ask to join. */
export function TeamNoTeam({
  availableTeams,
  canCreateTeam,
  canRequestTeamMembership,
  feedback,
  incomingInvitations,
  isMutating,
  onCancelJoinRequest,
  onCreateTeam,
  onInvitationAction,
  onRequestTeamMembership,
  outgoingJoinRequests
}: {
  availableTeams: TeamSummary[];
  canCreateTeam: boolean;
  canRequestTeamMembership: boolean;
  feedback: React.ReactNode;
  incomingInvitations: TeamInvitation[];
  isMutating: boolean;
  onCancelJoinRequest: (requestId: string) => void;
  onCreateTeam: (input: CreateTeamInput) => Promise<boolean>;
  onInvitationAction: (action: "accept" | "decline", invitationId: string) => void;
  onRequestTeamMembership: (teamId: string, message: string) => Promise<boolean>;
  outgoingJoinRequests: TeamJoinRequest[];
}) {
  const [isCreating, setIsCreating] = useState(false);
  const [teamInput, setTeamInput] = useState<CreateTeamInput>(emptyTeam);
  const [joinTeamId, setJoinTeamId] = useState("");
  const [joinMessage, setJoinMessage] = useState("");

  const pendingInvitations = incomingInvitations.filter((invitation) => invitation.status === "pending");
  const pendingRequests = outgoingJoinRequests.filter((request) => request.status === "pending");
  const requestedTeamIds = new Set(pendingRequests.map((request) => request.teamId));
  const joinableTeams = availableTeams.filter((team) => !requestedTeamIds.has(team.id));

  function setField(field: keyof CreateTeamInput, value: string) {
    setTeamInput((current) => ({ ...current, [field]: value }));
  }

  async function submitCreate(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();

    if (await onCreateTeam(teamInput)) {
      setTeamInput(emptyTeam);
      setIsCreating(false);
    }
  }

  async function submitJoin(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();

    if (joinTeamId && (await onRequestTeamMembership(joinTeamId, joinMessage))) {
      setJoinTeamId("");
      setJoinMessage("");
    }
  }

  return (
    <div className="ui-page ui-page-full mt">
      <PageHeader subtitle="You're not on a team yet." title="My team" />

      {feedback}

      {pendingInvitations.length > 0 ? (
        <section className="ui-section">
          <h2 className="ui-section-title">
            {pendingInvitations.length === 1 ? "You have an invitation" : `You have ${pendingInvitations.length} invitations`}
          </h2>
          <ul className="ui-card ui-card-flush ui-list">
            {pendingInvitations.map((invitation) => (
              <li key={invitation.id}>
                <div>
                  <strong>{invitation.teamName ?? "A team"}</strong>
                  <p className="ui-muted mt-sub">
                    {[roleLabel(invitation.proposedRole), invitation.inviterNickname ? `from ${invitation.inviterNickname}` : null]
                      .filter(Boolean)
                      .join(" · ")}
                  </p>
                </div>
                <div className="ui-row">
                  <button
                    className="ui-button ui-button-quiet ui-button-sm"
                    disabled={isMutating}
                    onClick={() => onInvitationAction("decline", invitation.id)}
                    type="button"
                  >
                    Decline
                  </button>
                  <button
                    className="ui-button ui-button-primary ui-button-sm"
                    disabled={isMutating}
                    onClick={() => onInvitationAction("accept", invitation.id)}
                    type="button"
                  >
                    Join team
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </section>
      ) : null}

      <div className="ui-grid-2 mt-choices">
        {canCreateTeam ? (
          <section className="ui-card">
            <div>
              <h2 className="ui-section-title">Create a team</h2>
              <p className="ui-section-desc">You&apos;ll be the owner and can invite players.</p>
            </div>

            {isCreating ? (
              <form className="ui-stack" onSubmit={submitCreate}>
                <label className="ui-field">
                  <span>Team name</span>
                  <input
                    autoFocus
                    className="ui-input"
                    disabled={isMutating}
                    maxLength={80}
                    minLength={2}
                    onChange={(event) => setField("name", event.target.value)}
                    required
                    value={teamInput.name}
                  />
                </label>
                <div className="mt-form-pair">
                  <label className="ui-field">
                    <span>Tag</span>
                    <input
                      className="ui-input"
                      disabled={isMutating}
                      maxLength={16}
                      onChange={(event) => setField("tag", event.target.value)}
                      placeholder="Optional"
                      value={teamInput.tag}
                    />
                  </label>
                  <label className="ui-field">
                    <span>Region</span>
                    <input
                      className="ui-input"
                      disabled={isMutating}
                      maxLength={80}
                      onChange={(event) => setField("region", event.target.value)}
                      placeholder="Optional"
                      value={teamInput.region}
                    />
                  </label>
                </div>
                <div className="ui-row">
                  <button className="ui-button ui-button-primary" disabled={isMutating} type="submit">
                    {isMutating ? "Creating…" : "Create team"}
                  </button>
                  <button
                    className="ui-button ui-button-quiet"
                    disabled={isMutating}
                    onClick={() => setIsCreating(false)}
                    type="button"
                  >
                    Cancel
                  </button>
                </div>
              </form>
            ) : (
              <div>
                <button
                  className={pendingInvitations.length > 0 ? "ui-button ui-button-ghost" : "ui-button ui-button-primary"}
                  onClick={() => setIsCreating(true)}
                  type="button"
                >
                  Create a team
                </button>
              </div>
            )}
          </section>
        ) : null}

        {canRequestTeamMembership ? (
          <section className="ui-card">
            <div>
              <h2 className="ui-section-title">Join a team</h2>
              <p className="ui-section-desc">The team owner reviews your request.</p>
            </div>

            {joinableTeams.length > 0 ? (
              <form className="ui-stack" onSubmit={submitJoin}>
                <label className="ui-field">
                  <span>Team</span>
                  <select
                    className="ui-input"
                    disabled={isMutating}
                    onChange={(event) => setJoinTeamId(event.target.value)}
                    required
                    value={joinTeamId}
                  >
                    <option value="">Choose a team</option>
                    {joinableTeams.map((team) => (
                      <option key={team.id} value={team.id}>
                        {team.name}
                        {team.tag ? ` (${team.tag})` : ""}
                      </option>
                    ))}
                  </select>
                </label>
                {joinTeamId ? (
                  <label className="ui-field">
                    <span>Message</span>
                    <textarea
                      className="ui-input mt-short-textarea"
                      disabled={isMutating}
                      maxLength={1000}
                      onChange={(event) => setJoinMessage(event.target.value)}
                      placeholder="Optional: your role, rank, availability"
                      rows={2}
                      value={joinMessage}
                    />
                  </label>
                ) : null}
                <div>
                  <button className="ui-button ui-button-ghost" disabled={isMutating || !joinTeamId} type="submit">
                    {isMutating ? "Sending…" : "Send request"}
                  </button>
                </div>
              </form>
            ) : (
              <p className="ui-muted">No teams are open to requests right now.</p>
            )}

            {pendingRequests.length > 0 ? (
              <ul className="mt-requests">
                {pendingRequests.map((request) => (
                  <li key={request.id}>
                    <span>
                      Requested <strong>{request.teamName}</strong>
                    </span>
                    <button
                      className="ui-button ui-button-quiet ui-button-sm"
                      disabled={isMutating}
                      onClick={() => onCancelJoinRequest(request.id)}
                      type="button"
                    >
                      Withdraw
                    </button>
                  </li>
                ))}
              </ul>
            ) : null}
          </section>
        ) : null}
      </div>
    </div>
  );
}

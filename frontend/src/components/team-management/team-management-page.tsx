"use client";

import { Check, Pencil, UserPlus } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { SubmitEvent, ReactNode } from "react";

import { publicTournamentHref } from "@/lib/organizer-links";
import { rowNavigation } from "@/components/ui/row-navigation";
import { useCurrentUserProfile } from "@/components/current-user-profile-context";
import { TeamLogo } from "@/components/stats/team-logo";
import { TeamManualPlayerRows } from "@/components/team-management/team-manual-players";
import { TeamMemberPanel } from "@/components/team-management/team-member-panel";
import { TeamNoTeam } from "@/components/team-management/team-no-team";
import { TeamSettingsPanel } from "@/components/team-management/team-settings-panel";
import {
  formatJoined,
  formatSent,
  isTeamOwnerMember,
  needsDerivedOwnerRow,
  readableError,
  roleLabel,
  roleOptions
} from "@/components/team-management/team-shared";
import { ConfirmDialog } from "@/components/ui/confirm-dialog";
import { EmptyState, PageHeader, initials } from "@/components/ui/ui";
import { clearCachedMeDashboard } from "@/lib/me-dashboard-data";
import {
  acceptTeamInvitation,
  acceptTeamJoinRequest,
  cancelTeamInvitation,
  cancelTeamJoinRequest,
  createTeam,
  createTeamJoinRequest,
  declineTeamInvitation,
  declineTeamJoinRequest,
  disbandTeam,
  leaveCurrentTeam,
  loadTeamManagementData,
  removeTeamMember,
  sendTeamInvitation,
  transferTeamOwnership,
  updateTeamMemberRole,
  type CreateTeamInput,
  type TeamManagementViewModel,
  type TeamMember,
  type TeamMemberRole
} from "@/lib/team-data";
import { playingPosition, playingPositions, positionWarning } from "@/lib/team-positions";
import { classNames } from "@/lib/utils";

import "./my-team.css";

type LoadState = { status: "loading" } | { message: string; status: "error" } | { status: "ready" };
type TeamDialog = "disband" | "leave" | "transfer";

/** `initialData` is the server-rendered view model; undefined means the server couldn't load it and the client tries. */
function rosterSummary(viewModel: TeamManagementViewModel | null, members: TeamMember[]) {
  const team = viewModel?.team;
  const manualPlayers = viewModel?.manualPlayers ?? [];
  const derivedOwner = team ? needsDerivedOwnerRow(team, members) : false;
  const playerCount = members.length + manualPlayers.length + (derivedOwner ? 1 : 0);

  const pendingOutgoing = (viewModel?.outgoingInvitations ?? []).filter((invitation) => invitation.status === "pending");
  const pendingIncoming = (viewModel?.incomingInvitations ?? []).filter((invitation) => invitation.status === "pending");
  const pendingJoinRequests = viewModel?.canManageTeam
    ? (viewModel?.teamJoinRequests ?? []).filter((request) => request.status === "pending")
    : [];
  const activeEvents = viewModel?.activeEvents ?? [];
  return { activeEvents, derivedOwner, pendingIncoming, pendingJoinRequests, pendingOutgoing, playerCount };
}

export function TeamManagementPage({ initialData }: Readonly<{ initialData?: TeamManagementViewModel | null }>) {
  const shellProfile = useCurrentUserProfile();
  const router = useRouter();
  const [viewModel, setViewModel] = useState<TeamManagementViewModel | null>(initialData ?? null);
  const [loadState, setLoadState] = useState<LoadState>(
    initialData === undefined ? { status: "loading" } : { status: "ready" }
  );
  const [error, setError] = useState<string | null>(initialData?.protectedDataError ?? null);
  const [notice, setNotice] = useState<string | null>(null);
  const [isMutating, setIsMutating] = useState(false);
  const [invitee, setInvitee] = useState("");
  const [inviteRole, setInviteRole] = useState<TeamMemberRole | null>(null);
  const [savedMemberId, setSavedMemberId] = useState<string | null>(null);
  const [confirmRemoveId, setConfirmRemoveId] = useState<string | null>(null);
  const [panelMember, setPanelMember] = useState<TeamMember | null>(null);
  const [settingsOpen, setSettingsOpen] = useState(false);
  const [dialog, setDialog] = useState<TeamDialog | null>(null);
  const [transferTo, setTransferTo] = useState("");
  const [now] = useState(() => Date.now());
  const inviteInputRef = useRef<HTMLInputElement>(null);

  const refresh = useCallback(async () => {
    const data = await loadTeamManagementData(shellProfile);
    setViewModel(data);

    if (data?.protectedDataError) {
      setError(data.protectedDataError);
    }
  }, [shellProfile]);

  const loadPage = useCallback(() => {
    Promise.resolve()
      .then(refresh)
      .then(() => setLoadState({ status: "ready" }))
      .catch((error_: unknown) => setLoadState({ message: readableError(error_, "Your team couldn't be loaded."), status: "error" }));
  }, [refresh]);

  const needsClientLoad = initialData === undefined;

  useEffect(() => {
    if (needsClientLoad) {
      loadPage();
    }
  }, [loadPage, needsClientLoad]);

  /** Runs one mutation, then reloads quietly; returns whether it succeeded. */
  async function run(action: () => Promise<unknown>, success: string, fallback: string) {
    if (isMutating) return false;
    setIsMutating(true);
    setError(null);
    setNotice(null);

    try {
      await action();
      await refresh();
      // Cached server-rendered pages (this one, the dashboard, tournaments) predate the change.
      router.refresh();
      setNotice(success);
      return true;
    } catch (error_) {
      setError(readableError(error_, fallback));
      return false;
    } finally {
      setIsMutating(false);
    }
  }

  /** After a save in the settings panel: reload this page and the cached ones, then say what changed. */
  async function settingsChanged(message: string) {
    setError(null);
    clearCachedMeDashboard();
    await refresh();
    router.refresh();
    setNotice(message);
  }

  const team = viewModel?.team ?? null;
  const members = useMemo(() => (viewModel?.members ?? []).filter((member) => member.active), [viewModel?.members]);
  const manualPlayers = viewModel?.manualPlayers ?? [];
  const positionProblem = positionWarning([...members, ...manualPlayers]);
  const currentProfileId = viewModel?.currentProfile.profileId ?? null;
  const canInvite = Boolean(viewModel?.canInvitePlayers);
  const canManageRoster = Boolean(viewModel?.canManageRoster);
  const canManageTeam = Boolean(viewModel?.canManageTeam);
  const { activeEvents, derivedOwner, pendingIncoming, pendingJoinRequests, pendingOutgoing, playerCount } = rosterSummary(viewModel, members);

  const transferCandidates = useMemo(
    () => (team ? members.filter((member) => !isTeamOwnerMember(team, member) && member.profileId !== currentProfileId) : []),
    [currentProfileId, members, team]
  );

  const suggestedRole = useMemo(() => {
    const taken = new Set<TeamMemberRole | null>([...members, ...(viewModel?.manualPlayers ?? [])].map((member) => playingPosition(member.role)));
    return playingPositions.find((role) => !taken.has(role)) ?? "substitute";
  }, [members, viewModel?.manualPlayers]);
  const effectiveInviteRole = inviteRole ?? suggestedRole;

  function focusInvite() {
    inviteInputRef.current?.scrollIntoView({ behavior: "smooth", block: "center" });
    inviteInputRef.current?.focus({ preventScroll: true });
  }

  async function changeRole(member: TeamMember, role: TeamMemberRole) {
    if (!team || !canManageRoster || isMutating || role === member.role) {
      return;
    }

    setIsMutating(true);
    setError(null);
    setNotice(null);
    setSavedMemberId(null);
    // Show the new role immediately and restore the old one if saving fails.
    setViewModel((current) =>
      current
        ? { ...current, members: current.members.map((item) => (item.id === member.id ? { ...item, role } : item)) }
        : current
    );

    try {
      await updateTeamMemberRole(team.id, member.id, role);
      setSavedMemberId(member.id);
      window.setTimeout(() => setSavedMemberId((id) => (id === member.id ? null : id)), 1800);
    } catch (error_) {
      setError(readableError(error_, "The role couldn't be saved."));
      setViewModel((current) =>
        current
          ? { ...current, members: current.members.map((item) => (item.id === member.id ? { ...item, role: member.role } : item)) }
          : current
      );
    } finally {
      setIsMutating(false);
    }
  }

  async function sendInvite(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();

    if (!team) {
      return;
    }

    const target = invitee.trim();

    if (await run(() => sendTeamInvitation(team.id, { invitee: target, proposedRole: effectiveInviteRole }), `Invitation sent to ${target}.`, "The invitation couldn't be sent.")) {
      setInvitee("");
      setInviteRole(null);
    }
  }

  async function confirmDialog() {
    if (!team || !dialog) {
      return;
    }

    let ok: boolean;
    if (dialog === "transfer") {
      ok = await run(() => transferTeamOwnership(team.id, transferTo), "Ownership transferred.", "Ownership couldn't be transferred.");
    } else if (dialog === "leave") {
      ok = await run(() => leaveCurrentTeam(), `You left ${team.name}.`, "You couldn't leave the team.");
    } else {
      ok = await run(() => disbandTeam(team.id), `${team.name} was disbanded.`, "The team couldn't be disbanded.");
    }

    if (ok) {
      setDialog(null);
    }
  }

  const feedback: ReactNode = (
    <>
      {error && <p className="ui-alert ui-alert-error" role="alert">{error}</p>}
      {notice && <output className="ui-alert ui-alert-success">{notice}</output>}
    </>
  );

  if (loadState.status === "loading") {
    return <MyTeamSkeleton />;
  }

  if (loadState.status === "error") {
    return (
      <div className="ui-page ui-page-full mt">
        <PageHeader title="My team" />
        <div className="ui-alert ui-alert-error mt-alert-row" role="alert">
          <span>{loadState.message}</span>
          <button
            className="ui-button ui-button-ghost ui-button-sm"
            onClick={() => {
              setLoadState({ status: "loading" });
              loadPage();
            }}
            type="button"
          >
            Try again
          </button>
        </div>
      </div>
    );
  }

  if (!viewModel) {
    return (
      <div className="ui-page ui-page-full mt">
        <PageHeader title="My team" />
        <EmptyState
          action={<Link className="ui-button ui-button-primary" href="/login?next=%2Fekipe">Sign in</Link>}
          detail="Sign in to see your team, roster and invitations."
          title="You're signed out."
        />
      </div>
    );
  }

  if (viewModel.currentProfile.role === "organizer" || viewModel.currentProfile.role === "admin") {
    return (
      <div className="ui-page ui-page-full mt">
        <PageHeader title="My team" />
        <EmptyState
          action={<Link className="ui-button ui-button-primary" href="/organizator">Open organizer</Link>}
          detail="Organizer accounts run tournaments. Use a player account to create or join a team."
          title="Teams are for player accounts."
        />
      </div>
    );
  }

  if (!team) {
    return (
      <TeamNoTeam
        availableTeams={viewModel.availableTeams}
        canCreateTeam={viewModel.canCreateTeam}
        canRequestTeamMembership={viewModel.canRequestTeamMembership}
        feedback={feedback}
        incomingInvitations={viewModel.incomingInvitations}
        isMutating={isMutating}
        onCancelJoinRequest={(id) => void run(() => cancelTeamJoinRequest(id), "Request withdrawn.", "The request couldn't be withdrawn.")}
        onCreateTeam={(input: CreateTeamInput) => run(() => createTeam(input), `${input.name.trim()} created.`, "The team couldn't be created.")}
        onInvitationAction={(action, id) =>
          void (action === "accept"
            ? run(() => acceptTeamInvitation(id), "Welcome to the team.", "The invitation couldn't be accepted.")
            : run(() => declineTeamInvitation(id), "Invitation declined.", "The invitation couldn't be declined."))
        }
        onRequestTeamMembership={(teamId, message) => run(() => createTeamJoinRequest(teamId, message), "Request sent. The team owner will review it.", "The request couldn't be sent.")}
        outgoingJoinRequests={viewModel.outgoingJoinRequests}
      />
    );
  }

  const dialogs = {
    transfer: { action: "Transfer", title: "Transfer ownership" },
    leave: { action: "Leave team", title: `Leave ${team.name}?` },
    disband: { action: "Disband team", title: `Disband ${team.name}?` }
  };
  const playerUnit = playerCount === 1 ? "player" : "players";
  const facts = [
    team.region,
    viewModel.capacity
      ? `${playerCount} of ${viewModel.capacity} players`
      : `${playerCount} ${playerUnit}`,
    team.captainNickname ? `Owner ${team.captainNickname}` : null
  ].filter(Boolean);
  const needsAnswer = pendingJoinRequests.length + pendingIncoming.length;
  const teamControls = [
    viewModel.canTransferOwnership && transferCandidates.length > 0,
    viewModel.canLeaveTeam,
    viewModel.canDisbandTeam
  ].some(Boolean);

  return (
    <div className="ui-page ui-page-full mt">
      <header className="ui-page-header">
        <div className="mt-identity">
          <div className="mt-identity-text">
            <div className="ui-row mt-title-row">
              <h1 className="ui-page-title">{team.name}</h1>
              {team.tag && <span className="ui-pill">{team.tag}</span>}
              {(team.logoUrl || canManageTeam) && <TeamLogo logoUrl={team.logoUrl} name={team.name} size={40} />}
            </div>
            <p className="ui-page-subtitle">{facts.join(" · ")}</p>
            {team.description && <p className="mt-description">{team.description}</p>}
          </div>
        </div>
        {(canManageTeam || canInvite) && (
          <div className="ui-row mt-header-actions">
            {canManageTeam && (
              <button className="ui-button ui-button-ghost" onClick={() => setSettingsOpen(true)} type="button">
                <Pencil aria-hidden="true" size={14} />
                Edit team
              </button>
            )}
            {canInvite && (
              <button className="ui-button ui-button-primary" onClick={focusInvite} type="button">
                <UserPlus aria-hidden="true" size={14} />
                Invite player
              </button>
            )}
          </div>
        )}
      </header>

      {feedback}

      {needsAnswer > 0 && (
        <section className="ui-section">
          <h2 className="ui-section-title">Needs your answer</h2>
          <ul className="ui-card ui-card-flush ui-list">
            {pendingJoinRequests.map((request) => (
              <li key={request.id}>
                <div>
                  <strong>{request.requesterDisplayName ?? "A player"}</strong> wants to join
                  {request.message && <p className="ui-muted mt-sub">&ldquo;{request.message}&rdquo;</p>}
                </div>
                <div className="ui-row">
                  <button
                    className="ui-button ui-button-quiet ui-button-sm"
                    disabled={isMutating}
                    onClick={() => void run(() => declineTeamJoinRequest(request.id), "Request declined.", "The request couldn't be declined.")}
                    type="button"
                  >
                    Decline
                  </button>
                  <button
                    className="ui-button ui-button-primary ui-button-sm"
                    disabled={isMutating}
                    onClick={() => void run(() => acceptTeamJoinRequest(request.id), `${request.requesterDisplayName ?? "Player"} joined the roster.`, "The request couldn't be accepted.")}
                    type="button"
                  >
                    Accept
                  </button>
                </div>
              </li>
            ))}
            {pendingIncoming.map((invitation) => (
              <li key={invitation.id}>
                <div>
                  <strong>{invitation.teamName ?? "Another team"}</strong> invited you
                  <p className="ui-muted mt-sub">{roleLabel(invitation.proposedRole)} · you&apos;d leave {team.name}</p>
                </div>
                <div className="ui-row">
                  <button
                    className="ui-button ui-button-quiet ui-button-sm"
                    disabled={isMutating}
                    onClick={() => void run(() => declineTeamInvitation(invitation.id), "Invitation declined.", "The invitation couldn't be declined.")}
                    type="button"
                  >
                    Decline
                  </button>
                  <button
                    className="ui-button ui-button-ghost ui-button-sm"
                    disabled={isMutating}
                    onClick={() => void run(() => acceptTeamInvitation(invitation.id), "Invitation accepted.", "The invitation couldn't be accepted.")}
                    type="button"
                  >
                    Accept
                  </button>
                </div>
              </li>
            ))}
          </ul>
        </section>
      )}

      <section className="ui-section">
        <div className="ui-section-head">
          <h2 className="ui-section-title">Roster</h2>
          {canManageRoster && <span className="ui-muted">Role changes save automatically</span>}
        </div>

        {canManageRoster && positionProblem && (
          <output  className="ui-alert">Before entering a tournament, check the lineup. {positionProblem}</output>
        )}
        <ul className="ui-card ui-card-flush mt-roster">
          {derivedOwner && (
            <li className="mt-row">
              <span aria-hidden="true" className="ui-avatar">{initials(team.captainNickname ?? "Owner")}</span>
              <div className="mt-row-main">
                <span className="mt-name">{team.captainNickname ?? "Team owner"}</span>
                <span className="ui-muted mt-sub">Owner</span>
              </div>
            </li>
          )}

          {members.map((member) => {
            const name = member.displayName || member.nickname;
            const isOwner = isTeamOwnerMember(team, member);
            const isYou = member.profileId === currentProfileId;
            const joined = formatJoined(member.joinedAt);

            if (confirmRemoveId === member.id) {
              return (
                <li className="mt-row mt-row-confirm" key={member.id}>
                  <span>Kick <strong>{name}</strong> from the team?</span>
                  <div className="ui-row">
                    <button className="ui-button ui-button-quiet ui-button-sm" onClick={() => setConfirmRemoveId(null)} type="button">
                      Cancel
                    </button>
                    <button
                      className="ui-button ui-button-danger ui-button-sm"
                      disabled={isMutating}
                      onClick={() =>
                        void run(() => removeTeamMember(team.id, member.id), `${name} was kicked from the team.`, "The player couldn't be kicked.").then(() =>
                          setConfirmRemoveId(null)
                        )
                      }
                      type="button"
                    >
                      Kick
                    </button>
                  </div>
                </li>
              );
            }

            return (
              <li {...rowNavigation} className="mt-row" key={member.id}>
                <span
                  aria-hidden="true"
                  className="ui-avatar"
                  style={member.avatarUrl ? { backgroundImage: `url(${member.avatarUrl})` } : undefined}
                >
                  {member.avatarUrl ? null : initials(name)}
                </span>
                <div className="mt-row-main">
                  <button data-row-link className="mt-name mt-name-button" onClick={() => setPanelMember(member)} type="button">
                    {name}
                    {isYou && <span className="ui-muted"> (you)</span>}
                  </button>
                  <span className="ui-muted mt-sub">
                    {[isOwner ? "Owner" : null, joined ? `Joined ${joined}` : null].filter(Boolean).join(" · ") || "Member"}
                  </span>
                </div>

                <div className="mt-row-role">
                  {savedMemberId === member.id && (
                    <output className="mt-saved">
                      <Check aria-hidden="true" size={14} /> Saved
                    </output>
                  )}
                  {canManageRoster ? (
                    <select
                      aria-label={`Role for ${name}`}
                      className="ui-input mt-role-select"
                      disabled={isMutating}
                      onChange={(event) => void changeRole(member, event.target.value as TeamMemberRole)}
                      value={member.role}
                    >
                      {roleOptions.map((option) => (
                        <option key={option.value} value={option.value}>
                          {option.label}
                        </option>
                      ))}
                    </select>
                  ) : (
                    <span className="mt-role-text">{roleLabel(member.role)}</span>
                  )}
                </div>

                <div className="mt-row-actions">
                  {canManageRoster && !isOwner && (
                    <button
                      aria-label={`Kick ${name} from the team`}
                      className="ui-button ui-button-quiet ui-button-sm mt-kick"
                      disabled={isMutating}
                      onClick={() => setConfirmRemoveId(member.id)}
                      type="button"
                    >
                      Kick
                    </button>
                  )}
                </div>
              </li>
            );
          })}

          <TeamManualPlayerRows
            canManage={canManageRoster}
            isMutating={isMutating}
            players={manualPlayers}
            rosterFull={viewModel.capacity != null && playerCount >= viewModel.capacity}
            run={run}
            teamId={team.id}
          />

          {pendingOutgoing.map((invitation) => {
            const sent = formatSent(invitation.createdAt, now);

            return (
              <li className="mt-row mt-row-pending" key={invitation.id}>
                <span aria-hidden="true" className="ui-avatar mt-avatar-pending">
                  {initials(invitation.inviteeNickname || invitation.inviteeEmail || "?")}
                </span>
                <div className="mt-row-main">
                  <span className="mt-name">{invitation.inviteeNickname || invitation.inviteeEmail || "Invited player"}</span>
                  <span className="ui-muted mt-sub">{["Invited", sent].filter(Boolean).join(" ")}</span>
                </div>
                <div className="mt-row-role">
                  <span className="mt-role-text ui-muted">{roleLabel(invitation.proposedRole)}</span>
                </div>
                <div className="mt-row-actions">
                  {canInvite && (
                    <button
                      className="ui-button ui-button-quiet ui-button-sm"
                      disabled={isMutating}
                      onClick={() => void run(() => cancelTeamInvitation(invitation.id), "Invitation cancelled.", "The invitation couldn't be cancelled.")}
                      type="button"
                    >
                      Cancel
                    </button>
                  )}
                </div>
              </li>
            );
          })}

          {canInvite && (
            <li className="mt-invite">
              <form className="mt-invite-form" onSubmit={sendInvite}>
                <input
                  aria-label="Player email or profile ID"
                  className="ui-input"
                  disabled={isMutating}
                  onChange={(event) => setInvitee(event.target.value)}
                  placeholder="Invite by email or profile ID"
                  ref={inviteInputRef}
                  required
                  value={invitee}
                />
                <select
                  aria-label="Role for the invited player"
                  className="ui-input mt-role-select"
                  disabled={isMutating}
                  onChange={(event) => setInviteRole(event.target.value as TeamMemberRole)}
                  value={effectiveInviteRole}
                >
                  {roleOptions.map((option) => (
                    <option key={option.value} value={option.value}>
                      {option.label}
                    </option>
                  ))}
                </select>
                <button className="ui-button ui-button-ghost" disabled={isMutating || !invitee.trim()} type="submit">
                  {isMutating && invitee ? "Sending…" : "Send invite"}
                </button>
              </form>
            </li>
          )}
        </ul>
      </section>

      {activeEvents.length > 0 && (
        <section className="ui-section">
          <h2 className="ui-section-title">Tournaments</h2>
          <ul className="ui-card ui-card-flush ui-list">
            {activeEvents.map((event) => (
              <li {...rowNavigation} key={event.id}>
                <Link data-row-link className="mt-event-link" href={publicTournamentHref(event.tournamentSlug || event.tournamentId)}>
                  {event.tournamentTitle ?? "Tournament"}
                </Link>
                <span className={classNames("ui-pill", (event.status === "approved" || event.checkedInAt) && "ui-pill-ok", event.status === "pending" && "ui-pill-warn")}>
                  {event.checkedInAt ? "Checked in" : event.status.charAt(0).toUpperCase() + event.status.slice(1).replace(/[-_]/g, " ")}
                </span>
              </li>
            ))}
          </ul>
        </section>
      )}

      {teamControls && (
        <section className="mt-controls">
          {viewModel.canTransferOwnership && transferCandidates.length > 0 && (
            <button
              className="ui-button ui-button-quiet ui-button-sm"
              onClick={() => {
                setTransferTo(transferCandidates[0].profileId);
                setDialog("transfer");
              }}
              type="button"
            >
              Transfer ownership
            </button>
          )}
          {viewModel.canLeaveTeam && (
            <button className="ui-button ui-button-sm mt-leave" onClick={() => setDialog("leave")} type="button">
              Leave team
            </button>
          )}
          {viewModel.canDisbandTeam && (
            <button className="ui-button ui-button-quiet ui-button-sm mt-danger-text" onClick={() => setDialog("disband")} type="button">
              Disband team
            </button>
          )}
        </section>
      )}

      {dialog && (
        <ConfirmDialog
          confirmLabel={dialogs[dialog].action}
          danger={dialog !== "transfer"}
          isWorking={isMutating}
          onCancel={() => setDialog(null)}
          onConfirm={() => void confirmDialog()}
          title={dialogs[dialog].title}
        >
          {dialog === "transfer" && (
            <>
              <label className="ui-field">
                <span>New owner</span>
                <select className="ui-input" onChange={(event) => setTransferTo(event.target.value)} value={transferTo}>
                  {transferCandidates.map((member) => (
                    <option key={member.profileId} value={member.profileId}>
                      {member.displayName || member.nickname}
                    </option>
                  ))}
                </select>
              </label>
              <p className="ui-muted">You&apos;ll lose owner permissions for this team.</p>
            </>
          )}
          {dialog === "leave" && (
            <p className="ui-muted">You&apos;ll lose access to the team&apos;s roster and invitations.</p>
          )}
          {dialog === "disband" && (
            <p className="ui-muted">
              All members are removed, and pending invitations and join requests are cancelled.
            </p>
          )}
          {error && <p className="ui-alert ui-alert-error">{error}</p>}
        </ConfirmDialog>
      )}

      {settingsOpen && canManageTeam && (
        <TeamSettingsPanel onChanged={settingsChanged} onClose={() => setSettingsOpen(false)} team={team} />
      )}

      {panelMember && (
        <TeamMemberPanel
          isOwner={isTeamOwnerMember(team, panelMember)}
          member={panelMember}
          onClose={() => setPanelMember(null)}
          teamId={team.id}
        />
      )}
    </div>
  );
}

function MyTeamSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading your team" className="ui-page ui-page-full mt">
      <div className="ui-stack">
        <span className="ui-bone" style={{ height: 32, width: 220 }} />
        <span className="ui-bone" style={{ height: 16, width: 280 }} />
      </div>
      <div className="ui-card ui-card-flush mt-roster">
        {Array.from({ length: 4 }, (_, index) => (
          <div className="mt-row" key={index}>
            <span className="ui-bone" style={{ borderRadius: "50%", height: 40, width: 40 }} />
            <span className="ui-bone" style={{ height: 14, width: 160 }} />
          </div>
        ))}
      </div>
    </div>
  );
}

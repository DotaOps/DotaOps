import { ArrowRight } from "lucide-react";
import Link from "next/link";

import { DashboardLead, DashboardStat, type DashboardNextStep } from "@/components/dashboard/dashboard-blocks";
import { QuietImage } from "@/components/public/quiet-image";
import type {
  MeDashboardCapabilities,
  MeDashboardCurrentTeam,
  MePlayerDashboard
} from "@/lib/me-dashboard-data";

const MAX_AVATARS = 6;

function plural(count: number, one: string, many: string) {
  return `${count} ${count === 1 ? one : many}`;
}

function initials(value: string) {
  return value
    .split(/\s+/)
    .map((part) => part.charAt(0))
    .join("")
    .slice(0, 2)
    .toUpperCase() || "?";
}

function playerNextStep(
  dashboard: MePlayerDashboard,
  capabilities: MeDashboardCapabilities
): DashboardNextStep {
  const { currentTeam, pendingInvitations, tournamentRegistrations } = dashboard;

  if (pendingInvitations > 0) {
    return {
      action: { href: "/ekipe", label: pendingInvitations === 1 ? "Review invitation" : "Review invitations" },
      detail: "A captain wants you on their roster.",
      title: `You have ${plural(pendingInvitations, "team invitation", "team invitations")}`
    };
  }

  if (!currentTeam.team) {
    return capabilities.canCreateTeam
      ? {
          action: { href: "/ekipe", label: "Create a team" },
          detail: "Start your own roster, or wait for a captain to invite you.",
          title: "You're not on a team yet"
        }
      : {
          action: { href: "/ekipe", label: "Open teams" },
          detail: "Ask a captain to send you an invitation.",
          title: "You're not on a team yet"
        };
  }

  if (capabilities.canInvitePlayers && currentTeam.capacity > 0 && currentTeam.slotsRemaining > 0) {
    return {
      action: { href: "/ekipe", label: "Invite players" },
      detail: `${currentTeam.team.name} has ${currentTeam.slotsFilled} of ${currentTeam.capacity} players.`,
      title: `${plural(currentTeam.slotsRemaining, "roster slot", "roster slots")} still open`
    };
  }

  if (tournamentRegistrations === 0) {
    return {
      action: { href: "/turnirji", label: "Browse tournaments" },
      detail: "Find an open tournament and register your team.",
      title: "Your team isn't in a tournament yet"
    };
  }

  return {
    action: { href: "/turnirji", label: "View tournaments" },
    detail: "Check schedules and brackets for your upcoming matches.",
    title: `Registered for ${plural(tournamentRegistrations, "tournament", "tournaments")}`
  };
}

function teamRoleLabel(capabilities: MeDashboardCapabilities) {
  if (capabilities.isTeamOwner) {
    return "Owner";
  }

  const role = capabilities.currentUserTeamRole;

  return role ? role.charAt(0).toUpperCase() + role.slice(1) : "Member";
}

export function PlayerDashboardView({
  capabilities,
  dashboard
}: Readonly<{
  capabilities: MeDashboardCapabilities;
  dashboard: MePlayerDashboard;
}>) {
  const nextStep = playerNextStep(dashboard, capabilities);

  return (
    <div className="dash">
      <div className="dash-inner">
        <header className="dash-header">
          <h1>Dashboard</h1>
        </header>

        <DashboardLead step={nextStep} />

        {dashboard.currentTeam.team ? (
          <div className="dash-grid">
            <TeamCard capabilities={capabilities} currentTeam={dashboard.currentTeam} />
            <DashboardStat
              href="/turnirji"
              label="Tournament registrations"
              value={dashboard.tournamentRegistrations}
            />
          </div>
        ) : null}
      </div>
    </div>
  );
}

function TeamCard({
  capabilities,
  currentTeam
}: Readonly<{
  capabilities: MeDashboardCapabilities;
  currentTeam: MeDashboardCurrentTeam;
}>) {
  const team = currentTeam.team;

  if (!team) {
    return null;
  }

  const people = [
    ...currentTeam.members
      .filter((member) => member.active)
      .map((member) => ({ id: member.id, name: member.displayName || member.nickname })),
    ...currentTeam.manualPlayers.map((player) => ({ id: player.id, name: player.displayName }))
  ];
  const visible = people.slice(0, MAX_AVATARS);
  const overflow = people.length - visible.length;
  const fill = currentTeam.capacity > 0
    ? Math.min(100, Math.round((currentTeam.slotsFilled / currentTeam.capacity) * 100))
    : null;

  return (
    <Link className="ui-card dash-team" href="/ekipe">
      <QuietImage
        className="dash-team-banner"
        fill
        sizes="(max-width: 860px) 100vw, 67vw"
        src={team.bannerUrl}
      />
      <div className="dash-team-head">
        <div>
          <span className="ui-label">Your team</span>
          <h2 className="dash-team-name">
            {team.name}
            {team.tag ? <span className="dash-team-tag">{team.tag}</span> : null}
          </h2>
        </div>
        <span className="ui-pill">{teamRoleLabel(capabilities)}</span>
      </div>

      <div className="dash-team-roster">
        <QuietImage className="dash-team-logo" height={34} src={team.logoUrl} width={34} />
        <ul aria-label="Roster" className="dash-avatars">
          {visible.map((person) => (
            <li key={person.id} title={person.name}>
              {initials(person.name)}
            </li>
          ))}
          {overflow > 0 ? <li className="dash-avatars-more">+{overflow}</li> : null}
        </ul>
        <span className="ui-muted">
          {currentTeam.capacity > 0
            ? `${currentTeam.slotsFilled} / ${currentTeam.capacity} players`
            : plural(currentTeam.participantsCount, "player", "players")}
        </span>
      </div>

      {fill !== null ? (
        <div aria-hidden="true" className="dash-meter">
          <span style={{ width: `${fill}%` }} />
        </div>
      ) : null}

      <span className="dash-card-link">
        Manage team <ArrowRight aria-hidden="true" size={16} />
      </span>
    </Link>
  );
}

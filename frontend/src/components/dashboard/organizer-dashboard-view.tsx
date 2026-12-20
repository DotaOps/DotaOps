import { NEW_TOURNAMENT_HREF } from "@/lib/organizer-links";
import Link from "next/link";

import { DashboardLead, DashboardStat, type DashboardNextStep } from "@/components/dashboard/dashboard-blocks";
import type { MeOrganizerDashboard } from "@/lib/me-dashboard-data";

function plural(count: number, one: string, many: string) {
  return `${count} ${count === 1 ? one : many}`;
}

function organizerNextStep(dashboard: MeOrganizerDashboard): DashboardNextStep {
  if (dashboard.pendingRegistrations > 0) {
    return {
      action: { href: "/organizator", label: "Review registrations" },
      detail: "Teams are waiting for approval before they can be seeded.",
      title: `${plural(dashboard.pendingRegistrations, "registration", "registrations")} waiting for review`
    };
  }

  if (dashboard.tournaments === 0) {
    return {
      action: { href: NEW_TOURNAMENT_HREF, label: "Create tournament" },
      detail: "Set the format, dates and team limit, then open registration.",
      title: "Create your first tournament"
    };
  }

  if (dashboard.activePublishedTournaments === 0) {
    return {
      action: { href: "/organizator", label: "Manage tournaments" },
      detail: "Publish a draft to open registration for teams.",
      title: "None of your tournaments are live"
    };
  }

  return {
    action: { href: "/organizator", label: "Manage tournaments" },
    detail: "No registrations are waiting. Brackets and results are in the organizer panel.",
    title: "You're all caught up"
  };
}

export function OrganizerDashboardView({ dashboard }: Readonly<{ dashboard: MeOrganizerDashboard }>) {
  return (
    <div className="dash">
      <div className="dash-inner">
        <header className="dash-header">
          <h1>Dashboard</h1>
          <nav aria-label="Organizer shortcuts" className="dash-header-links">
            <Link href="/turnirji">Public tournaments</Link>
            <Link href="/stats">Public stats</Link>
          </nav>
        </header>

        <DashboardLead step={organizerNextStep(dashboard)} />

        <div className="dash-grid dash-grid-even">
          <DashboardStat
            href="/organizator"
            label="Live or open tournaments"
            value={dashboard.activePublishedTournaments}
          />
          <DashboardStat href="/organizator" label="Tournaments you manage" value={dashboard.tournaments} />
        </div>
      </div>
    </div>
  );
}

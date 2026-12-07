import { RoleDashboard, type InitialDashboard } from "@/components/dashboard/role-dashboard";
import { dashboardViewerKey, getMeDashboard, type MeDashboardRole } from "@/lib/me-dashboard-data";
import { getServerProfile, getServerSession } from "@/lib/server-session";

type DashboardRoleHint = MeDashboardRole | "public";

interface DashboardPageProps {
  searchParams?: Promise<{
    role?: string | string[];
  }>;
}

export default async function DashboardPage({ searchParams }: DashboardPageProps) {
  const params = await searchParams;
  const role = params?.role ? normalizeDashboardRoleHint(params.role) : undefined;

  return <RoleDashboard initial={await loadInitialDashboard()} role={role} />;
}

/** Profile and dashboard load in parallel; on any failure the client component fetches and shows the error. */
async function loadInitialDashboard(): Promise<InitialDashboard | null> {
  if (!(await getServerSession())?.access_token) {
    return null;
  }

  const [profile, dashboard] = await Promise.all([getServerProfile(), getMeDashboard().catch(() => null)]);
  const viewerKey = dashboardViewerKey(profile);

  return dashboard && viewerKey ? { dashboard, viewerKey } : null;
}

function normalizeDashboardRoleHint(value: string | string[]): DashboardRoleHint {
  const role = Array.isArray(value) ? value[0] : value;

  if (role === "admin" || role === "organizer" || role === "player" || role === "public") {
    return role;
  }

  return "player";
}

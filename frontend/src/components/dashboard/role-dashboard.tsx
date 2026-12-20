"use client";

import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useState } from "react";

import { useCurrentUserProfile } from "@/components/current-user-profile-context";
import { AdminDashboardView } from "@/components/dashboard/admin-dashboard-view";
import {
  DashboardLoadingSkeleton,
  type DashboardLoadingRole
} from "@/components/dashboard/dashboard-loading-skeleton";
import { OrganizerDashboardView } from "@/components/dashboard/organizer-dashboard-view";
import { PlayerDashboardView } from "@/components/dashboard/player-dashboard-view";
import { PublicDashboardGate } from "@/components/dashboard/public-dashboard-gate";
import { ApiRequestError } from "@/lib/api";
import { getCurrentUserProfile, type CurrentUserProfile } from "@/lib/auth";
import {
  dashboardViewerKey,
  getMeDashboard,
  readCachedMeDashboard,
  writeCachedMeDashboard,
  type MeDashboard,
  type MeDashboardRole
} from "@/lib/me-dashboard-data";

import "./dashboard.css";

type DashboardRoleHint = MeDashboardRole | "public";

interface Viewer {
  key: string | null;
  role: DashboardRoleHint;
}

interface LoadResult {
  dashboard: MeDashboard | null;
  error: string | null;
  viewerKey: string;
}

function roleFromProfile(role?: string | null): DashboardRoleHint {
  if (role === "admin") {
    return "admin";
  }

  if (role === "organizer") {
    return "organizer";
  }

  return role ? "player" : "public";
}

function viewerFromProfile(profile: CurrentUserProfile | null): Viewer {
  return {
    key: dashboardViewerKey(profile),
    role: roleFromProfile(profile?.role)
  };
}

function loadingRole(role?: DashboardRoleHint): DashboardLoadingRole {
  return role === "admin" || role === "organizer" ? "organizer" : "player";
}

export interface InitialDashboard {
  dashboard: MeDashboard;
  viewerKey: string;
}

/** `initial` is the server-rendered payload; the client only fetches again when the viewer changes or on retry. */
export function RoleDashboard({ initial, role }: Readonly<{ initial?: InitialDashboard | null; role?: DashboardRoleHint }>) {
  const shellProfile = useCurrentUserProfile();
  const router = useRouter();
  const [loadedViewer, setLoadedViewer] = useState<Viewer | null>(null);
  const [result, setResult] = useState<LoadResult | null>(null);
  const [reloadToken, setReloadToken] = useState(0);
  const viewer = shellProfile !== undefined ? viewerFromProfile(shellProfile) : loadedViewer;
  const viewerKey = viewer?.key ?? null;

  useEffect(() => {
    if (shellProfile !== undefined) {
      return;
    }

    let isMounted = true;

    getCurrentUserProfile()
      .then((profile) => {
        if (isMounted) {
          setLoadedViewer(viewerFromProfile(profile));
        }
      })
      .catch(() => {
        if (isMounted) {
          setLoadedViewer({ key: null, role: "public" });
        }
      });

    return () => {
      isMounted = false;
    };
  }, [shellProfile]);

  useEffect(() => {
    if (!viewerKey || (reloadToken === 0 && initial?.viewerKey === viewerKey)) {
      return;
    }

    let isCurrent = true;

    getMeDashboard()
      .then((dashboard) => {
        if (!isCurrent) {
          return;
        }

        writeCachedMeDashboard(viewerKey, dashboard);
        setResult({ dashboard, error: null, viewerKey });
      })
      .catch((error_: unknown) => {
        if (!isCurrent) {
          return;
        }

        if (error_ instanceof ApiRequestError && error_.status === 401) {
          router.replace("/login?next=%2Fdashboard");
          return;
        }

        setResult({
          dashboard: null,
          error: error_ instanceof Error ? error_.message : "Dashboard data could not be loaded.",
          viewerKey
        });
      });

    return () => {
      isCurrent = false;
    };
  }, [initial?.viewerKey, reloadToken, router, viewerKey]);

  const serverResult =
    viewerKey && reloadToken === 0 && initial?.viewerKey === viewerKey ? { ...initial, error: null } : null;
  const currentResult = viewerKey && result?.viewerKey === viewerKey ? result : serverResult;
  // Stale-while-revalidate: show the freshest payload we have for this viewer.
  const dashboard = currentResult?.dashboard ?? readCachedMeDashboard(viewerKey);
  const error = currentResult?.error ?? null;

  function retry() {
    setResult(null);
    setReloadToken((token) => token + 1);
  }

  if (viewer?.role === "public") {
    return <PublicDashboardGate />;
  }

  if (dashboard) {
    return <DashboardView dashboard={dashboard} onRetry={retry} />;
  }

  if (error) {
    return <DashboardState detail={error} onRetry={retry} title="Dashboard unavailable" />;
  }

  return <DashboardLoadingSkeleton role={loadingRole(role ?? viewer?.role)} />;
}

function DashboardView({ dashboard, onRetry }: Readonly<{ dashboard: MeDashboard; onRetry: () => void }>) {
  if (dashboard.role === "player" && dashboard.player) {
    return <PlayerDashboardView capabilities={dashboard.capabilities} dashboard={dashboard.player} />;
  }

  if (dashboard.role === "organizer" && dashboard.organizer) {
    return <OrganizerDashboardView dashboard={dashboard.organizer} />;
  }

  if (dashboard.role === "admin" && dashboard.admin) {
    return <AdminDashboardView dashboard={dashboard.admin} />;
  }

  return (
    <DashboardState
      detail="Some dashboard data is missing for this account."
      onRetry={onRetry}
      title="Dashboard incomplete"
    />
  );
}

function DashboardState({
  detail,
  onRetry,
  title
}: Readonly<{
  detail: string;
  onRetry: () => void;
  title: string;
}>) {
  return (
    <div className="dash">
      <div className="dash-inner">
        <section className="dash-lead">
          <h1 className="dash-lead-title">{title}</h1>
          <p className="dash-lead-detail">{detail}</p>
          <div className="dash-lead-actions">
            <button className="ui-button ui-button-primary" onClick={onRetry} type="button">
              Try again
            </button>
            <Link className="ui-button ui-button-ghost" href="/profile">
              Open profile
            </Link>
          </div>
        </section>
      </div>
    </div>
  );
}

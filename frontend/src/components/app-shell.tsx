"use client";

import {
  BarChart3,
  Brackets,
  LayoutDashboard,
  LogIn,
  Menu,
  ScrollText,
  Swords,
  Table2,
  Trophy,
  UserPlus,
  UserRound,
  X,
  UsersRound
} from "lucide-react";
import type { LucideIcon } from "lucide-react";
import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { ReactNode } from "react";

import { CurrentUserProfileProvider } from "@/components/current-user-profile-context";
import { UserAvatar } from "@/components/user-avatar";
import { enforceSessionOnlyPersistence, getCurrentUserProfile, type CurrentUserProfile } from "@/lib/auth";
import { isAdminRole, isOrganizerRole, routeAccessForPath } from "@/lib/route-access";
import { getSupabaseBrowserClient } from "@/lib/supabase";
import { classNames } from "@/lib/utils";
import { WorkspaceLoadingSkeleton } from "@/components/workspace-loading-skeleton";

const navItems: Array<{
  href: string;
  icon: LucideIcon;
  label: string;
  hideForOrganizer?: boolean;
  adminOnly?: boolean;
  organizerOnly?: boolean;
}> = [
  { href: "/dashboard", label: "Dashboard", icon: LayoutDashboard },
  { href: "/turnirji", label: "Tournaments", icon: Trophy },
  { href: "/stats", label: "Stats", icon: Table2 },
  { href: "/organizator", label: "Organizer", icon: Brackets, organizerOnly: true },
  { href: "/ekipe", label: "My Team", icon: UsersRound, hideForOrganizer: true },
  { href: "/analitika", label: "Analytics", icon: BarChart3 },
  { href: "/draft-simulation", label: "Draft Simulation", icon: Swords },
  { href: "/profile", label: "Profile", icon: UserRound },
  { href: "/admin/audit", label: "Audit Log", icon: ScrollText, adminOnly: true }
];

const publicContentNavItems: Array<{
  href: string;
  icon: LucideIcon;
  label: string;
}> = [
  { href: "/turnirji", label: "Tournaments", icon: Trophy },
  { href: "/stats", label: "Stats", icon: Table2 },
  { href: "/draft-simulation", label: "Draft Simulation", icon: Swords },
  { href: "/login", label: "Login", icon: LogIn },
  { href: "/register", label: "Register", icon: UserPlus }
];

function formatRoleLabel(role?: string | null) {
  if (!role) {
    return "Visitor";
  }

  return role.replace(/_/g, " ");
}

const BACKGROUND_CHECK_INTERVAL_MS = 60_000;

/**
 * Layout chrome plus the client side of auth. The root layout passes the profile it read on the
 * server, so pages render signed-in immediately. The profile is then kept in memory across page
 * switches and only re-checked in the background (tab focus, Supabase auth events), instead of
 * blocking every navigation on a Supabase + backend round trip.
 */
export function AppShell({ children, initialProfile }: { children: ReactNode; initialProfile: CurrentUserProfile | null }) {
  const pathname = usePathname();
  const router = useRouter();
  const isRoleDashboard = pathname.startsWith("/dashboard");
  const access = routeAccessForPath(pathname);
  const isOrganizerWorkspace = access === "organizer";
  const isPrivateRoute = access !== "public" && access !== "public-content" && access !== "transition";
  const [profile, setProfile] = useState<CurrentUserProfile | null>(initialProfile);
  // Pathname for which a signed-out client check finished; only used while there is no profile.
  const [checkedAuthPathname, setCheckedAuthPathname] = useState<string | null>(null);
  // Phone/tablet only: the sidebar is an off-canvas drawer opened from the top bar.
  const [isNavOpen, setIsNavOpen] = useState(false);
  // The sidebar link just clicked, so it highlights at once instead of when the next page arrives.
  // Cleared as soon as the URL changes (by that click, Back/Forward, or any other link); then the pathname decides.
  const [pendingHref, setPendingHref] = useState<string | null>(null);
  const [seenPathname, setSeenPathname] = useState(pathname);

  if (seenPathname !== pathname) {
    setSeenPathname(pathname);
    setPendingHref(null);
  }
  const lastCheckRef = useRef(0);
  const canUseOrganizer = isOrganizerRole(profile?.role);
  const canUseAdmin = isAdminRole(profile?.role);
  const isPublicContentGuest = access === "public-content" && !profile;
  const isPrivateAuthCheckPending = isPrivateRoute && !profile && checkedAuthPathname !== pathname;
  const shouldUseOrganizerLoader = isOrganizerWorkspace && isPrivateAuthCheckPending;

  const refreshProfile = useCallback(async () => {
    lastCheckRef.current = Date.now();

    try {
      const loaded = await getCurrentUserProfile();
      setProfile(loaded);
      return loaded;
    } catch {
      return null;
    }
  }, []);

  // "Remember me" off: a new browser session signs the user out. Checked once per page load.
  useEffect(() => {
    let isMounted = true;

    enforceSessionOnlyPersistence()
      .then((wasCleared) => {
        if (isMounted && wasCleared) {
          setProfile(null);
          router.refresh();
        }
      })
      .catch(() => undefined);

    return () => {
      isMounted = false;
    };
  }, [router]);

  // No profile yet on a private page (just signed in, or the server saw no session): ask once per pathname.
  useEffect(() => {
    if (!isPrivateRoute || profile || checkedAuthPathname === pathname) {
      return;
    }

    let isMounted = true;

    Promise.resolve()
      .then(refreshProfile)
      .finally(() => {
        if (isMounted) {
          setCheckedAuthPathname(pathname);
        }
      });

    return () => {
      isMounted = false;
    };
  }, [checkedAuthPathname, isPrivateRoute, pathname, profile, refreshProfile]);

  // Background re-validation: Supabase sign-in/out events, and returning to the tab.
  useEffect(() => {
    const supabase = getSupabaseBrowserClient();
    const subscription = supabase?.auth.onAuthStateChange((event) => {
      if (event === "SIGNED_OUT") {
        setProfile(null);
      } else if (event === "SIGNED_IN" || event === "USER_UPDATED") {
        void refreshProfile();
      }
    }).data.subscription;

    function onVisible() {
      if (document.visibilityState === "visible" && Date.now() - lastCheckRef.current > BACKGROUND_CHECK_INTERVAL_MS) {
        void refreshProfile();
      }
    }

    lastCheckRef.current = Date.now();
    document.addEventListener("visibilitychange", onVisible);

    return () => {
      subscription?.unsubscribe();
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [refreshProfile]);

  useEffect(() => {
    if (!isPrivateRoute || isPrivateAuthCheckPending || profile) {
      return;
    }

    try {
      const ts = localStorage.getItem("dotaops:just_signed_in");

      if (ts) {
        const t = Number(ts);

        if (!Number.isNaN(t) && Date.now() - t < 3000) {
          // Recently signed in; wait a bit for session visibility instead of redirecting.
          return;
        }

        // Remove stale flag
        localStorage.removeItem("dotaops:just_signed_in");
      }
    } catch {
      // localStorage unavailable — fall back to normal redirect
    }

    router.replace(`/login?next=${encodeURIComponent(pathname)}`);
  }, [isPrivateAuthCheckPending, isPrivateRoute, pathname, profile, router]);

  useEffect(() => {
    if (!isNavOpen) {
      return;
    }

    function onKey(event: KeyboardEvent) {
      if (event.key === "Escape") {
        setIsNavOpen(false);
      }
    }

    // Keep the page behind the open drawer from scrolling.
    const previousOverflow = document.body.style.overflow;
    document.body.style.overflow = "hidden";
    window.addEventListener("keydown", onKey);

    return () => {
      document.body.style.overflow = previousOverflow;
      window.removeEventListener("keydown", onKey);
    };
  }, [isNavOpen]);

  const visibleNavItems = useMemo(() => {
    if (isPublicContentGuest) {
      return publicContentNavItems;
    }

    return navItems.filter(
      (item) =>
        (!item.organizerOnly || canUseOrganizer || shouldUseOrganizerLoader) &&
        (!item.hideForOrganizer || profile?.role !== "organizer") &&
        (!item.adminOnly || canUseAdmin)
    );
  }, [canUseAdmin, canUseOrganizer, isPublicContentGuest, profile?.role, shouldUseOrganizerLoader]);
  const hasAuthenticatedProfile = Boolean(profile);
  const profileDisplayName = profile?.displayName || profile?.nickname || "Profile";
  const sidebarProfileHref = hasAuthenticatedProfile ? "/profile" : "/login";
  const sidebarProfileLabel = hasAuthenticatedProfile ? profileDisplayName : "Public visitor";
  const sidebarProfileMeta = hasAuthenticatedProfile
    ? formatRoleLabel(profile?.role)
    : "Browse public tournaments";
  const sidebarProfileSyncState = profile?.steamId
    ? "Steam linked"
    : hasAuthenticatedProfile
      ? "Steam/Dota profile pending"
      : "Login to unlock workspace";

  if (access === "public" || access === "transition") {
    return <>{children}</>;
  }

  if (isPrivateAuthCheckPending && !profile && !shouldUseOrganizerLoader) {
    return <WorkspaceLoadingSkeleton dashboard={isRoleDashboard} />;
  }

  if (!isPrivateAuthCheckPending && !profile && access !== "public-content") {
    return (
      <RouteState
        action={<Link className="button ops-button-primary" href="/login">Login</Link>}
        detail="This page requires an authenticated DotaOps account."
        title="Login required"
      />
    );
  }

  if (!isPrivateAuthCheckPending && isOrganizerWorkspace && !canUseOrganizer) {
    return (
      <RouteState
        action={
          <>
            <Link className="button ops-button-primary" href="/dashboard">Back to Dashboard</Link>
            <Link className="button ops-button-secondary" href="/turnirji">View Tournaments</Link>
          </>
        }
        detail="This section is only available to tournament organizers and admins."
        title="Organizer access required"
      />
    );
  }

  if (access === "admin" && !canUseAdmin) {
    return (
      <RouteState
        action={
          <>
            <Link className="button ops-button-primary" href="/dashboard">Back to Dashboard</Link>
            <Link className="button ops-button-secondary" href="/turnirji">View Tournaments</Link>
          </>
        }
        detail="This section is only available to DotaOps administrators."
        title="Admin access required"
      />
    );
  }

  return (
    <div className={classNames("app-shell", isNavOpen && "is-nav-open")}>
      {/* Phone/tablet top bar: menu, brand, profile. Hidden on desktop, where the sidebar is always shown. */}
      <header className="mobile-bar">
        <button
          aria-controls="app-sidebar"
          aria-expanded={isNavOpen}
          aria-label="Open navigation"
          className="mobile-bar-button"
          onClick={() => setIsNavOpen(true)}
          type="button"
        >
          <Menu aria-hidden="true" size={22} />
        </button>
        <Link aria-label="DotaOps home" className="mobile-bar-brand" href="/">
          <span className="brand-mark" aria-hidden="true">
            <Swords size={18} />
          </span>
          <strong>DotaOps</strong>
        </Link>
        <Link
          aria-label={hasAuthenticatedProfile ? `Profile: ${sidebarProfileLabel}` : "Login"}
          className="mobile-bar-profile"
          href={sidebarProfileHref}
        >
          <UserAvatar avatarUrl={profile?.avatarUrl} className="sidebar-user-avatar" size={16} />
        </Link>
      </header>

      <button
        aria-hidden="true"
        className="sidebar-backdrop"
        onClick={() => setIsNavOpen(false)}
        tabIndex={-1}
        type="button"
      />

      <aside className="sidebar ops-panel ops-scanline" id="app-sidebar">
        <button
          aria-label="Close navigation"
          className="sidebar-close"
          onClick={() => setIsNavOpen(false)}
          type="button"
        >
          <X aria-hidden="true" size={20} />
        </button>
        <Link href="/" className="brand" aria-label="DotaOps home" onClick={() => setIsNavOpen(false)}>
          <span className="brand-mark" aria-hidden="true">
            <Swords size={22} />
          </span>
          <span>
            <strong>DotaOps</strong>
            <small>Dota 2 tournaments and analytics</small>
          </span>
        </Link>

        <nav className="nav-list" aria-label="Main navigation">
          {visibleNavItems.map((item) => {
            const isActive = pendingHref
              ? item.href === pendingHref
              : item.href === "/dashboard"
                ? pathname === "/" || pathname.startsWith(item.href)
                : pathname.startsWith(item.href);
            const Icon = item.icon;

            return (
              <Link
                className={classNames("nav-link", isActive && "is-active")}
                href={item.href}
                key={item.href}
                // Pages read the session cookie, so Next treats them as dynamic and by default prefetches
                // almost nothing. `true` loads each page and its data in the background (production only),
                // cached for the 5-minute staleTimes window, so a click shows it at once.
                prefetch={true}
                onClick={(event) => {
                  setIsNavOpen(false);

                  // A new-tab or new-window click doesn't navigate this page.
                  if (!event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey && event.button === 0) {
                    setPendingHref(item.href);
                  }
                }}
              >
                <Icon size={18} />
                <span>{item.label}</span>
              </Link>
            );
          })}
        </nav>

        <Link className="sidebar-user-card ops-card" href={sidebarProfileHref} onClick={() => setIsNavOpen(false)}>
          <UserAvatar avatarUrl={profile?.avatarUrl} className="sidebar-user-avatar" size={18} />
          <span className="sidebar-user-copy">
            <span className="sidebar-user-kicker">
              {hasAuthenticatedProfile ? "Signed in" : "Public session"}
            </span>
            <strong>{sidebarProfileLabel}</strong>
            <span className="sidebar-user-meta">{sidebarProfileMeta}</span>
          </span>
          <span className="sidebar-user-badge">{sidebarProfileSyncState}</span>
        </Link>
      </aside>

      <div className="main-area">
        <CurrentUserProfileProvider profile={profile} refreshProfile={refreshProfile}>
          <main className={classNames("page", isRoleDashboard && "dashboard-page")}>
            {children}
          </main>
        </CurrentUserProfileProvider>
      </div>
    </div>
  );
}

function RouteState({
  action,
  detail,
  title
}: {
  action?: ReactNode;
  detail: string;
  title: string;
}) {
  return (
    <main className="route-access-state">
      <section className="route-access-panel ops-panel">
        <p className="ops-label">DotaOps access control</p>
        <h1>{title}</h1>
        <p>{detail}</p>
        {action ? <div>{action}</div> : null}
      </section>
    </main>
  );
}

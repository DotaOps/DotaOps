"use client";

import Link from "next/link";
import { usePathname, useRouter } from "next/navigation";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import type { MouseEvent, ReactNode } from "react";

import { CurrentUserProfileProvider } from "@/components/current-user-profile-context";
import { HeaderProfileLink } from "@/components/header-profile-link";
import { HeaderNotificationsLink } from "@/components/notifications/header-notifications-link";
import { PublicFooter } from "@/components/public/public-footer";
import { PUBLIC_LINKS } from "@/components/public/public-header";
import { getCurrentUserProfile, type CurrentUserProfile } from "@/lib/auth";
import { isAdminRole, isOrganizerRole, loginHref, routeAccessForPath } from "@/lib/route-access";
import { getSupabaseBrowserClient } from "@/lib/supabase";
import { classNames } from "@/lib/utils";
import { WorkspaceLoadingSkeleton } from "@/components/workspace-loading-skeleton";

import "@/components/public/public.css";

interface NavItem {
  href: string;
  label: string;
  hideForOrganizer?: boolean;
  adminOnly?: boolean;
  organizerOnly?: boolean;
}

/**
 * The header's links for a signed-in visitor: the public areas first, in the landing page's order, then the ones of
 * the account. The profile and the dashboard are not among them: they sit on the right, as on the landing page.
 */
const navItems: NavItem[] = [
  ...PUBLIC_LINKS,
  { href: "/organizator", label: "Organizer", organizerOnly: true },
  { href: "/ekipe", label: "My Team", hideForOrganizer: true },
  { href: "/analitika", label: "Analytics", hideForOrganizer: true },
  { href: "/admin/audit", label: "Audit Log", adminOnly: true }
];

const DASHBOARD_HREF = "/dashboard";

const BACKGROUND_CHECK_INTERVAL_MS = 60_000;

/** Where a signed-in visitor can go from a page of another role. */
const WORKSPACE_LINKS = (
  <>
    <Link className="button ops-button-primary" href="/dashboard">Back to Dashboard</Link>
    <Link className="button ops-button-secondary" href="/turnirji">View Tournaments</Link>
  </>
);

function routeNotice(
  access: ReturnType<typeof routeAccessForPath>,
  profile: CurrentUserProfile | null,
  isPrivateAuthCheckPending: boolean
): ReactNode {
  if (!isPrivateAuthCheckPending && !profile && access !== "public-content") {
    return (
      <AccessNotice
        action={<Link className="button ops-button-primary" href="/login">Login</Link>}
        detail="This page requires an authenticated DotaOps account."
        title="Login required"
      />
    );
  }
  if (!isPrivateAuthCheckPending && access === "organizer" && !isOrganizerRole(profile?.role)) {
    return (
      <AccessNotice
        action={WORKSPACE_LINKS}
        detail="This section is only available to tournament organizers and admins."
        title="Organizer access required"
      />
    );
  }
  if (access === "admin" && !isAdminRole(profile?.role)) {
    return (
      <AccessNotice
        action={WORKSPACE_LINKS}
        detail="This section is only available to DotaOps administrators."
        title="Admin access required"
      />
    );
  }
  return null;
}

/**
 * Layout chrome (the landing page's header and footer around every workspace page) plus the client side of auth.
 * The root layout passes the profile it read on the server, so pages render signed-in immediately. The profile is
 * then kept in memory across page switches and only re-checked in the background (tab focus, Supabase auth events),
 * instead of blocking every navigation on a Supabase + backend round trip.
 */
export function AppShell({ children, initialProfile }: Readonly<{ children: ReactNode; initialProfile: CurrentUserProfile | null }>) {
  const pathname = usePathname();
  const router = useRouter();
  const isRoleDashboard = pathname.startsWith("/dashboard");
  const access = routeAccessForPath(pathname);
  const isOrganizerWorkspace = access === "organizer";
  const isPrivateRoute = access !== "public" && access !== "public-content" && access !== "transition";
  const [profile, setProfile] = useState<CurrentUserProfile | null>(initialProfile);
  // Pathname for which a signed-out client check finished; only used while there is no profile.
  const [checkedAuthPathname, setCheckedAuthPathname] = useState<string | null>(null);
  // Narrow screens only: a signed-in visitor's links fold into a list under the header, opened with the Menu button.
  const [isNavOpen, setIsNavOpen] = useState(false);
  // The header link just clicked, so it highlights at once instead of when the next page arrives.
  // Cleared as soon as the URL changes (by that click, Back/Forward, or any other link); then the pathname decides.
  const [pendingHref, setPendingHref] = useState<string | null>(null);
  const [seenPathname, setSeenPathname] = useState(pathname);

  if (seenPathname !== pathname) {
    setSeenPathname(pathname);
    setPendingHref(null);
    setIsNavOpen(false);
  }
  const lastCheckRef = useRef(0);
  const profileRequest = useRef(0);
  const canUseOrganizer = isOrganizerRole(profile?.role);
  const canUseAdmin = isAdminRole(profile?.role);
  const isPrivateAuthCheckPending = isPrivateRoute && !profile && checkedAuthPathname !== pathname;
  const shouldUseOrganizerLoader = isOrganizerWorkspace && isPrivateAuthCheckPending;

  const refreshProfile = useCallback(async () => {
    lastCheckRef.current = Date.now();
    const request = ++profileRequest.current;

    try {
      const loaded = await getCurrentUserProfile();
      if (request === profileRequest.current) {
        setProfile(loaded);
      }
      return loaded;
    } catch {
      return null;
    }
  }, []);

  // No profile yet on a private page (just signed in, or the server saw no session): ask once per pathname.
  useEffect(() => {
    if (!isPrivateRoute || profile || checkedAuthPathname === pathname) {
      return;
    }

    let isMounted = true;

    void Promise.resolve()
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
    let refreshTimer: number | undefined;
    const subscription = supabase?.auth.onAuthStateChange((event) => {
      if (event === "SIGNED_OUT") {
        window.clearTimeout(refreshTimer);
        profileRequest.current++;
        setProfile(null);
      } else if (event === "SIGNED_IN" || event === "USER_UPDATED" || event === "TOKEN_REFRESHED") {
        window.clearTimeout(refreshTimer);
        // Supabase auth callbacks run while its session lock is held.
        refreshTimer = window.setTimeout(() => void refreshProfile(), 0);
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
      window.clearTimeout(refreshTimer);
      subscription?.unsubscribe();
      document.removeEventListener("visibilitychange", onVisible);
    };
  }, [refreshProfile]);

  useEffect(() => {
    if (!isPrivateRoute || isPrivateAuthCheckPending || profile) {
      return;
    }

    const destination = pathname + window.location.search + window.location.hash;
    router.replace(loginHref(destination));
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

    window.addEventListener("keydown", onKey);

    return () => {
      window.removeEventListener("keydown", onKey);
    };
  }, [isNavOpen]);

  const visibleNavItems = useMemo<readonly NavItem[]>(() => {
    if (!profile && !shouldUseOrganizerLoader) {
      return [...PUBLIC_LINKS];
    }

    return navItems.filter(
      (item) =>
        (!item.organizerOnly || canUseOrganizer || shouldUseOrganizerLoader) &&
        (!item.hideForOrganizer || profile?.role !== "organizer") &&
        (!item.adminOnly || canUseAdmin)
    );
  }, [canUseAdmin, canUseOrganizer, profile, shouldUseOrganizerLoader]);
  const profileDisplayName = profile?.displayName || profile?.nickname || "Profile";

  function isActiveHref(href: string) {
    return pendingHref ? href === pendingHref : pathname.startsWith(href);
  }

  function onHeaderLinkClick(href: string, event: MouseEvent<HTMLAnchorElement>) {
    setIsNavOpen(false);

    // A new-tab or new-window click doesn't navigate this page.
    if (!event.metaKey && !event.ctrlKey && !event.shiftKey && !event.altKey && event.button === 0) {
      setPendingHref(href);
    }
  }

  function renderNavLink(item: NavItem, className?: string) {
    const isActive = isActiveHref(item.href);

    return (
      <Link
        aria-current={isActive ? "page" : undefined}
        className={classNames(className, isActive && "is-active")}
        href={item.href}
        key={item.href}
        // Private links may otherwise reuse a prefetched tournament list after an edit or role change.
        prefetch={routeAccessForPath(item.href) === "public-content" ? true : null}
        onClick={(event) => onHeaderLinkClick(item.href, event)}
      >
        {item.label}
      </Link>
    );
  }

  if (access === "public" || access === "transition") {
    return <>{children}</>;
  }

  if (isPrivateAuthCheckPending && !profile && !shouldUseOrganizerLoader) {
    return <WorkspaceLoadingSkeleton dashboard={isRoleDashboard} />;
  }

  const accessNotice = routeNotice(access, profile, isPrivateAuthCheckPending);

  return (
    <div className="app-shell">
      <header className={classNames("pb-header app-header", profile && "has-menu", isNavOpen && "is-open")}>
        <Link className="pb-brand" href="/">
          DotaOps
        </Link>
        {profile && (
          <button
            aria-controls="app-nav"
            aria-expanded={isNavOpen}
            className="app-menu-button"
            onClick={() => setIsNavOpen((open) => !open)}
            type="button"
          >
            {isNavOpen ? "Close" : "Menu"}
          </button>
        )}
        <nav aria-label="Main navigation" className="pb-nav" id="app-nav">
          {/* Narrow screens: the dashboard button has no room beside the profile, so it heads the folded list. */}
          {profile ? renderNavLink({ href: DASHBOARD_HREF, label: "Dashboard" }, "app-nav-dashboard") : null}
          {visibleNavItems.map((item) => renderNavLink(item))}
        </nav>
        <div className="pb-account">
          {profile ? (
            <>
              <HeaderNotificationsLink profileId={profile.profileId} />
              <HeaderProfileLink avatarUrl={profile.avatarUrl} displayName={profileDisplayName} />
              {renderNavLink(
                { href: DASHBOARD_HREF, label: "Dashboard" },
                "pb-button pb-button-compact app-dashboard-button"
              )}
            </>
          ) : (
            <>
              <Link className="pb-account-link" href="/login">
                Login
              </Link>
              <Link className="pb-button pb-button-compact" href="/register">
                Create account
              </Link>
            </>
          )}
        </div>
      </header>

      <div className="main-area">
        <CurrentUserProfileProvider profile={profile} refreshProfile={refreshProfile}>
          <main className={classNames("page", isRoleDashboard && "dashboard-page")}>{accessNotice ?? children}</main>
        </CurrentUserProfileProvider>
      </div>

      <PublicFooter isAuthenticated={Boolean(profile)} />
    </div>
  );
}

function AccessNotice({ action, detail, title }: Readonly<{ action: ReactNode; detail: string; title: string }>) {
  return (
    <section className="route-access-panel">
      <h1>{title}</h1>
      <span aria-hidden="true" className="pb-rule" />
      <p>{detail}</p>
      <div>{action}</div>
    </section>
  );
}

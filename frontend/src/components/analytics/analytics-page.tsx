"use client";

import Link from "next/link";
import { useEffect, useState } from "react";

import { PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { PlayerAnalytics, type PlayerAnalyticsInitial } from "@/components/analytics/player/player-analytics";
import { StaffAnalytics } from "@/components/analytics/staff/staff-analytics";
import { EmptyState, PageHeader } from "@/components/ui/ui";
import { getCurrentUserProfile } from "@/lib/auth";
import type { CurrentUserProfile } from "@/lib/profile-mapping";

import "@/components/analytics/analytics.css";

type ProfileState =
  | { profile: CurrentUserProfile | null; status: "ready" }
  | { status: "loading" }
  | { status: "error" };

/**
 * /analitika. `initialProfile` and `initialMe` come from the server; when the server couldn't load the profile
 * (undefined) the browser loads it.
 */
export function AnalyticsPage({
  initialMe,
  initialProfile
}: Readonly<{
  initialMe: PlayerAnalyticsInitial | null;
  initialProfile: CurrentUserProfile | undefined;
}>) {
  const [state, setState] = useState<ProfileState>(
    initialProfile === undefined ? { status: "loading" } : { profile: initialProfile, status: "ready" }
  );

  useEffect(() => {
    if (initialProfile !== undefined) {
      return;
    }

    let cancelled = false;
    getCurrentUserProfile().then(
      (profile) => {
        if (!cancelled) {
          setState({ profile, status: "ready" });
        }
      },
      () => {
        if (!cancelled) {
          setState({ status: "error" });
        }
      }
    );

    return () => {
      cancelled = true;
    };
  }, [initialProfile]);

  if (state.status !== "ready") {
    return (
      <div className="ui-page ui-page-wide an-page">
        <PageHeader title="Analytics" />
        {state.status === "loading" ? (
          <PanelLoading className="an-bone-stats" label="Loading analytics" />
        ) : (
          <p className="ui-alert ui-alert-error" role="alert">
            Your profile couldn&apos;t be loaded. Refresh the page to try again.
          </p>
        )}
      </div>
    );
  }

  const role = state.profile?.role ?? "visitor";

  switch (role) {
    case "player":
      return <PlayerAnalytics initialMe={initialMe} profile={state.profile} />;
    case "admin":
      return <StaffAnalytics />;
    case "organizer":
      return (
        <div className="ui-page ui-page-wide an-page">
          <PageHeader title="Analytics" />
          <EmptyState
            action={
              <Link className="ui-button ui-button-primary ui-button-sm" href="/organizator">
                Open organizer
              </Link>
            }
            detail="Organizer accounts run tournaments, so they don't get player analytics. Hero, player and team stats of public tournaments are on the public stats pages."
            title="Analytics are for player accounts."
          />
        </div>
      );
    case "visitor":
      return (
        <div className="ui-page ui-page-wide an-page">
          <PageHeader title="Analytics" />
          <EmptyState
            action={
              <Link className="ui-button ui-button-ghost ui-button-sm" href="/stats">
                Open public stats
              </Link>
            }
            detail="Analytics are available for player and admin accounts. Hero, player and team stats of public tournaments are open to everyone."
            title="Analytics aren't available for this account."
          />
        </div>
      );
  }
}

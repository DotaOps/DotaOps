"use client";

import { createContext, useContext, useMemo } from "react";
import type { ReactNode } from "react";

import type { CurrentUserProfile } from "@/lib/auth";

interface CurrentUserProfileState {
  profile: CurrentUserProfile | null;
  refreshProfile: () => Promise<CurrentUserProfile | null>;
}

const CurrentUserProfileContext = createContext<CurrentUserProfileState | undefined>(undefined);

export function CurrentUserProfileProvider({
  children,
  profile,
  refreshProfile
}: Readonly<CurrentUserProfileState & { children: ReactNode }>) {
  const value = useMemo(() => ({ profile, refreshProfile }), [profile, refreshProfile]);
  return (
    <CurrentUserProfileContext.Provider value={value}>
      {children}
    </CurrentUserProfileContext.Provider>
  );
}

/** The signed-in profile kept by the app shell; undefined outside the shell, null when signed out. */
export function useCurrentUserProfile() {
  return useContext(CurrentUserProfileContext)?.profile;
}

/** Re-reads the profile (e.g. after editing it) so the sidebar and other readers update. */
export function useRefreshCurrentUserProfile() {
  return useContext(CurrentUserProfileContext)?.refreshProfile;
}

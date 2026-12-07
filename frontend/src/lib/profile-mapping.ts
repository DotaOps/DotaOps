import type { User } from "@supabase/supabase-js";

/** Profile types and backend mapping shared by server components and browser code. */
export type RequestedAuthRole = "player" | "organizer";
export type ProfileRole = RequestedAuthRole | "visitor" | "admin";

export interface CurrentUserProfile {
  avatarUrl: string | null;
  bio: string | null;
  countryCode: string | null;
  createdAt: string | null;
  displayName: string | null;
  email: string | null;
  nickname: string;
  opendotaAccountId: number | null;
  opendotaProfileSyncedAt: string | null;
  profileId: string | null;
  role: ProfileRole;
  steamId: string | null;
  steamProfileSyncedAt: string | null;
  updatedAt: string | null;
}

export interface BackendProfileResponse {
  id?: string | null;
  avatarUrl?: string | null;
  bio?: string | null;
  countryCode?: string | null;
  createdAt?: string | null;
  displayName?: string | null;
  nickname?: string | null;
  opendotaAccountId?: number | null;
  opendotaProfileSyncedAt?: string | null;
  role?: ProfileRole | null;
  steamId?: string | null;
  steamProfileSyncedAt?: string | null;
  updatedAt?: string | null;
}

export function profileFromBackend(
  profile: BackendProfileResponse | null,
  email: string | null
): CurrentUserProfile | null {
  if (!profile?.nickname) {
    return null;
  }

  return {
    avatarUrl: profile.avatarUrl ?? null,
    bio: profile.bio ?? null,
    countryCode: profile.countryCode ?? null,
    createdAt: profile.createdAt ?? null,
    displayName: profile.displayName ?? null,
    email,
    nickname: profile.nickname,
    opendotaAccountId: profile.opendotaAccountId ?? null,
    opendotaProfileSyncedAt: profile.opendotaProfileSyncedAt ?? null,
    profileId: profile.id ?? null,
    role: profile.role ?? "player",
    steamId: profile.steamId ?? null,
    steamProfileSyncedAt: profile.steamProfileSyncedAt ?? null,
    updatedAt: profile.updatedAt ?? null
  };
}

/** Limited profile from Supabase user metadata, used when the backend profile is unavailable. */
export function profileFromUserMetadata(user: Pick<User, "email" | "user_metadata">): CurrentUserProfile {
  const metadata = user.user_metadata ?? {};

  return {
    avatarUrl: null,
    bio: null,
    countryCode: null,
    createdAt: null,
    displayName: typeof metadata.display_name === "string" ? metadata.display_name : null,
    email: user.email ?? null,
    nickname:
      (typeof metadata.nickname === "string" && metadata.nickname) ||
      user.email?.split("@")[0] ||
      "player",
    opendotaAccountId: null,
    opendotaProfileSyncedAt: null,
    profileId: null,
    role: "player",
    steamId: null,
    steamProfileSyncedAt: null,
    updatedAt: null
  };
}

import { cache } from "react";

import { ApiRequestError, getApiAuthenticated, registerServerAccessTokenReader } from "@/lib/api";
import {
  profileFromBackend,
  profileFromUserMetadata,
  type BackendProfileResponse,
  type CurrentUserProfile
} from "@/lib/profile-mapping";
import { getSupabaseServerClient } from "@/lib/supabase/server";

/**
 * The signed-in session for this request, read from the Supabase auth cookies.
 * The proxy has already validated and refreshed it; the token is only forwarded to the
 * backend, which verifies it again, so nothing here trusts the cookie on its own.
 */
export const getServerSession = cache(async () => {
  const supabase = await getSupabaseServerClient();

  if (!supabase) {
    return null;
  }

  const { data } = await supabase.auth.getSession();

  return data.session ?? null;
});

/**
 * Verified identity claims for this request (email, user metadata). getClaims checks the JWT signature
 * against the cached JWKS, so unlike session.user this doesn't trust the cookie on its own.
 */
const getServerClaims = cache(async () => {
  const supabase = await getSupabaseServerClient();

  if (!supabase) {
    return null;
  }

  const { data } = await supabase.auth.getClaims();

  return data?.claims ?? null;
});

export async function getServerAccessToken() {
  return (await getServerSession())?.access_token ?? null;
}

// Lets the shared data helpers in lib/*-data.ts call authenticated endpoints during server rendering.
registerServerAccessTokenReader(getServerAccessToken);

/** Current user's profile for server rendering; null when signed out or the token is rejected. */
export const getServerProfile = cache(async (): Promise<CurrentUserProfile | null> => {
  const session = await getServerSession();

  if (!session?.access_token) {
    return null;
  }

  const [claims, response] = await Promise.all([
    getServerClaims(),
    getApiAuthenticated<BackendProfileResponse>("/me/profile", session.access_token).catch((error: unknown) => error)
  ]);

  if (response instanceof ApiRequestError && response.status === 401) {
    return null;
  }

  const identity = {
    email: typeof claims?.email === "string" ? claims.email : undefined,
    user_metadata: (claims?.user_metadata ?? {}) as Record<string, unknown>
  };

  if (response instanceof Error) {
    return profileFromUserMetadata(identity);
  }

  return profileFromBackend(response as BackendProfileResponse, identity.email ?? null) ?? profileFromUserMetadata(identity);
});

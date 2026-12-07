import { cookies, headers } from "next/headers";
import { unstable_rethrow } from "next/navigation";
import { cache } from "react";

import {
  ApiRequestError,
  getApiAuthenticated,
  registerServerAccessTokenReader,
  registerServerSteamCookieReader,
  registerServerVisitorHeadersReader
} from "@/lib/api";
import {
  profileFromBackend,
  profileFromUserMetadata,
  type BackendProfileResponse,
  type CurrentUserProfile
} from "@/lib/profile-mapping";
import { getSupabaseServerClient } from "@/lib/supabase/server";
import { STEAM_SESSION_COOKIE } from "@/lib/steam-session";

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

const getSteamCookie = cache(async () => {
  const value = (await cookies()).get(STEAM_SESSION_COOKIE)?.value;
  return value ? `${STEAM_SESSION_COOKIE}=${encodeURIComponent(value)}` : null;
});

registerServerSteamCookieReader(getSteamCookie);

/**
 * Names the visitor of this request for the backend's per-address limits (security model §12, rule 9). Only with
 * DOTAOPS_PROXY_KEY set, the same key as the backend's, and only on a host that overwrites X-Forwarded-For with the
 * visitor's real address (Vercel does). A self-hosted Next.js server keeps a header the visitor sent, so leave the key
 * unset there: its requests then count against its own address. The key never leaves the server.
 */
export async function getVisitorHeaders(): Promise<Record<string, string>> {
  const proxyKey = process.env.DOTAOPS_PROXY_KEY;

  if (!proxyKey) {
    return {};
  }

  let forwardedFor: string | null;

  try {
    forwardedFor = (await headers()).get("x-forwarded-for");
  } catch (error) {
    // Let Next.js handle its own control-flow errors; anything else means there is no request (build time).
    unstable_rethrow(error);

    return {};
  }

  // The rightmost entry is the one the nearest proxy wrote.
  const visitor = forwardedFor
    ?.split(",")
    .map((entry) => entry.trim())
    .filter(Boolean)
    .at(-1);

  return visitor ? { "X-DotaOps-Client-IP": visitor, "X-DotaOps-Proxy-Key": proxyKey } : {};
}

registerServerVisitorHeadersReader(getVisitorHeaders);

/** Current user's profile for server rendering; null when signed out or the token is rejected. */
export const getServerProfile = cache(async (): Promise<CurrentUserProfile | null> => {
  const [session, steamCookie] = await Promise.all([getServerSession(), getSteamCookie()]);

  if (!session?.access_token && !steamCookie) {
    return null;
  }

  const [claims, response] = await Promise.all([
    session ? getServerClaims() : null,
    getApiAuthenticated<BackendProfileResponse>("/me/profile", session?.access_token ?? null)
      .catch((error: unknown) => error)
  ]);

  if (
    response instanceof ApiRequestError &&
    (response.status === 401 || response.status === 403 || response.status === 404)
  ) {
    return null;
  }

  const identity = {
    email: typeof claims?.email === "string" ? claims.email : undefined,
    user_metadata: (claims?.user_metadata ?? {}) as Record<string, unknown>
  };

  if (response instanceof Error) {
    return claims ? profileFromUserMetadata(identity) : null;
  }

  return profileFromBackend(response as BackendProfileResponse, identity.email ?? null);
});

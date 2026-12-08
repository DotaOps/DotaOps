"use client";

import { getSupabaseBrowserClient } from "@/lib/supabase";
import {
  ApiRequestError,
  getAccessToken,
  getApiAuthenticated,
  patchApiAuthenticated
} from "@/lib/api";
import { clearCachedMeDashboard } from "@/lib/me-dashboard-data";
import { signedUploadDeps } from "@/lib/signed-upload-client";
import { uploadImageWithSignedUrl } from "@/lib/signed-upload";
import { finishRegistrationProfile } from "@/lib/registration-profile";
import { STEAM_API_PATH, STEAM_LOGOUT_UNCONFIRMED } from "@/lib/steam-session";
import { REMEMBER_COOKIE_NAME } from "@/lib/supabase/persistence";
import {
  profileFromBackend,
  profileFromUserMetadata,
  type BackendProfileResponse,
  type CurrentUserProfile,
  type ProfileRole,
  type RequestedAuthRole
} from "@/lib/profile-mapping";

export type { CurrentUserProfile, ProfileRole, RequestedAuthRole };


export interface LoginInput {
  email: string;
  password: string;
  remember?: boolean;
}

export interface RegisterInput {
  nickname: string;
  displayName: string;
  email: string;
  password: string;
  requestedRole: RequestedAuthRole;
  countryCode?: string;
  steamIdOrProfile?: string;
  bio?: string;
}

export interface AuthResult {
  dashboardPath: string;
  message?: string;
  requiresEmailConfirmation?: boolean;
  role?: ProfileRole | null;
}

export class RegistrationRateLimitError extends Error {
  retryAfterSeconds: number;

  constructor(retryAfterSeconds = 60) {
    super("Too many registration attempts. Please wait a few minutes before trying again.");
    this.name = "RegistrationRateLimitError";
    this.retryAfterSeconds = retryAfterSeconds;
  }
}

export interface ProfileUpdateInput {
  bio?: string;
  countryCode?: string;
  displayName?: string;
  nickname?: string;
}

function setRememberSession(remember: boolean) {
  const maxAge = remember ? 60 * 60 * 24 * 180 : 0;
  const secure = window.location.protocol === "https:" ? "; Secure" : "";
  document.cookie = `${REMEMBER_COOKIE_NAME}=${remember ? "1" : ""}; Path=/; Max-Age=${maxAge}; SameSite=Lax${secure}`;
}

export interface ProfileSaveResult {
  message?: string;
  profile: CurrentUserProfile;
}

function requireSupabaseClient() {
  const supabase = getSupabaseBrowserClient();

  if (!supabase) {
    throw new Error("Supabase frontend environment variables are missing.");
  }

  return supabase;
}

export function dashboardPathForRole(role?: string | null) {
  if (role === "organizer" || role === "player") {
    return `/dashboard?role=${role}`;
  }

  return "/dashboard?role=player";
}

function normalizeCountryCode(value?: string) {
  const trimmed = value?.trim().toUpperCase();

  if (!trimmed) {
    return null;
  }

  return trimmed.slice(0, 2);
}

function normalizeEmail(value: string) {
  return value.trim().toLowerCase();
}

function normalizeOptionalText(value?: string) {
  const trimmed = value?.trim();

  return trimmed ? trimmed : null;
}

function normalizeRequiredText(value: string, fallback: string) {
  const trimmed = value.trim();

  return trimmed || fallback;
}

function profileRoleForRegistration(role: RequestedAuthRole) {
  return role === "organizer" ? "organizer" : "player";
}

function backendProfilePayload(input: ProfileUpdateInput) {
  return {
    bio: input.bio?.trim() || null,
    country_code: normalizeCountryCode(input.countryCode),
    display_name: input.displayName?.trim() || null,
    nickname: input.nickname?.trim() || "player"
  };
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

function isRegistrationRateLimitError(value: unknown) {
  if (!isRecord(value)) {
    return false;
  }

  const code = typeof value.code === "string" ? value.code.toLowerCase() : "";
  const message = typeof value.message === "string" ? value.message.toLowerCase() : "";
  const status = typeof value.status === "number" ? value.status : null;

  return (
    status === 429 ||
    code.includes("rate") ||
    message.includes("rate limit") ||
    message.includes("too many")
  );
}

async function getSteamProfile(): Promise<CurrentUserProfile | null> {
  const response = await fetch(`${STEAM_API_PATH}/session`, { cache: "no-store" });
  if (!response.ok) {
    throw new Error("Steam session could not be checked.");
  }

  const { data } = await response.json() as { data: BackendProfileResponse | null };
  return profileFromBackend(data, null);
}

export async function getCurrentUserProfile(): Promise<CurrentUserProfile | null> {
  const accessToken = await getAccessToken();
  if (!accessToken) {
    return getSteamProfile();
  }

  const supabase = requireSupabaseClient();
  const [{ data: userData, error: userError }, backend] = await Promise.all([
    supabase.auth.getUser(),
    getApiAuthenticated<BackendProfileResponse>("/me/profile", accessToken).catch((error: unknown) => error)
  ]);

  if (userError || !userData.user) {
    return null;
  }

  if (backend instanceof ApiRequestError && [401, 403, 404].includes(backend.status)) {
    return null;
  }

  return backend instanceof Error
    ? profileFromUserMetadata(userData.user)
    : profileFromBackend(backend as BackendProfileResponse, userData.user.email ?? null);
}

export async function updateCurrentUserProfile(input: ProfileUpdateInput): Promise<ProfileSaveResult> {
  const supabase = getSupabaseBrowserClient();
  const session = (await supabase?.auth.getSession())?.data.session;
  const profile = profileFromBackend(
    await patchApiAuthenticated<BackendProfileResponse>(
      "/me/profile",
      backendProfilePayload(input),
      session?.access_token ?? null
    ),
    session?.user.email ?? null
  );

  if (!profile) {
    throw new Error("Backend profile update returned no profile data.");
  }

  return { profile };
}

/** Uploads an avatar through a signed URL; the backend checks the stored file before it saves it. */
export async function uploadCurrentUserAvatar(file: File): Promise<string> {
  const result = await uploadImageWithSignedUrl<{ avatarUrl?: string | null; persisted?: boolean }>(
    "/me/avatar",
    file,
    signedUploadDeps()
  );
  if (!result?.persisted || !result.avatarUrl) {
    throw new Error("The avatar was not saved.");
  }

  return result.avatarUrl;
}

export async function startSteamProfileLink(): Promise<string> {
  const accessToken = await getAccessToken();
  if (!accessToken) {
    throw new Error("Sign in with email before linking a Steam account.");
  }

  const response = await fetch(`${STEAM_API_PATH}/link`, {
    cache: "no-store",
    headers: { Authorization: `Bearer ${accessToken}` },
    method: "POST"
  });
  const result = await response.json();
  if (!response.ok || typeof result.redirectUrl !== "string") {
    throw new Error(result.message ?? result.error?.message ?? "Steam connection could not be started.");
  }

  return result.redirectUrl;
}

export async function signOutCurrentUser() {
  const supabase = getSupabaseBrowserClient();
  const [email, steam] = await Promise.allSettled([
    supabase?.auth.signOut({ scope: "local" }),
    fetch(`${STEAM_API_PATH}/logout`, { method: "POST" })
  ]);
  setRememberSession(false);
  clearCachedMeDashboard();

  if (email.status === "rejected") throw email.reason;
  if (email.value?.error) throw email.value.error;
  if (steam.status === "fulfilled") {
    if (steam.value.ok) return { steamRevocationConfirmed: true };
    if (steam.value.status === 503) {
      const error = await steam.value.json().catch(() => null);
      if (error?.code === STEAM_LOGOUT_UNCONFIRMED) {
        return { steamRevocationConfirmed: false };
      }
    }
  }
  throw new Error("Steam session could not be signed out. Please try again.");
}

export async function hasAuthenticatedSession() {
  return Boolean(await getAccessToken()) || Boolean(await getSteamProfile());
}

export async function loginWithEmailPassword(input: LoginInput): Promise<AuthResult> {
  const supabase = requireSupabaseClient();
  setRememberSession(Boolean(input.remember));
  const { data, error } = await supabase.auth.signInWithPassword({
    email: normalizeEmail(input.email),
    password: input.password
  });

  if (error || !data.session || !data.user) {
    setRememberSession(false);
    throw error ?? new Error("Login session was not established. Please try again.");
  }

  try {
    const profile = await finishRegistrationProfile(data.user, data.session.access_token);
    return { dashboardPath: dashboardPathForRole(profile.role), role: profile.role };
  } catch {
    await supabase.auth.signOut({ scope: "local" });
    setRememberSession(false);
    throw new Error("Your profile could not be loaded. Please try signing in again.");
  }
}

export async function registerWithEmailPassword(input: RegisterInput): Promise<AuthResult> {
  const supabase = requireSupabaseClient();
  const email = normalizeEmail(input.email);
  const { data, error } = await supabase.auth.signUp({
    email,
    password: input.password,
    options: {
      emailRedirectTo: new URL("/auth/confirm", window.location.origin).toString(),
      data: {
        bio: normalizeOptionalText(input.bio),
        country_code: normalizeCountryCode(input.countryCode),
        display_name: normalizeOptionalText(input.displayName),
        desired_role: profileRoleForRegistration(input.requestedRole),
        nickname: normalizeRequiredText(input.nickname, "player"),
        steam_id_or_profile: normalizeOptionalText(input.steamIdOrProfile)
      }
    }
  });

  if (error) {
    if (isRegistrationRateLimitError(error)) {
      throw new RegistrationRateLimitError();
    }
    throw new Error(registrationErrorMessage(error.message, email));
  }

  if (!data.user) {
    throw new Error("Registration could not be confirmed. Please try again.");
  }
  if (!data.session) {
    return {
      dashboardPath: "/login",
      message: "Check your email to confirm your account, then sign in.",
      requiresEmailConfirmation: true
    };
  }

  let message: string;
  try {
    const profile = await finishRegistrationProfile(data.user, data.session.access_token);
    message = profile.role === "organizer"
      ? "Account created. Log in to enter your organizer dashboard."
      : "Account created. Log in to enter your dashboard.";
  } catch {
    message = "Account created. Log in to finish setting up your profile.";
  }

  const { error: signOutError } = await supabase.auth.signOut({ scope: "local" });
  setRememberSession(false);
  if (signOutError) {
    throw new Error("Account created. Open Login to continue with the current session.");
  }

  return { dashboardPath: "/login", message };
}

function registrationErrorMessage(message: string, email: string) {
  const normalized = message.toLowerCase();

  if (normalized.includes("invalid") && normalized.includes("email")) {
    return `Supabase rejected "${email}" as an invalid email address. Check for hidden spaces or use a normal inbox address.`;
  }

  if (normalized.includes("already") || normalized.includes("registered")) {
    return "An account with this email may already exist. Try logging in instead.";
  }

  if (normalized.includes("password")) {
    return `Password was rejected by Supabase: ${message}`;
  }

  if (normalized.includes("rate") || normalized.includes("too many")) {
    return "Too many registration attempts. Wait a moment, then try again.";
  }

  return message || "Supabase signup failed.";
}

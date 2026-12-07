import { STEAM_BACKEND_PATH } from "@/lib/steam-session";
import type { ApiResult } from "@/lib/types";

const PUBLIC_API_URL = process.env.NEXT_PUBLIC_API_URL;
const SERVER_API_URL = process.env.NEXT_SERVER_API_URL ?? process.env.INTERNAL_API_URL;

type ApiRequestInit = RequestInit & {
  next?: {
    revalidate?: number;
  };
};

interface AuthenticatedGetOptions {
  /** Cancels the request (for example when the filters change before it answers). */
  signal?: AbortSignal;
  unwrap?: boolean;
}

export interface ApiFieldError {
  code?: string | null;
  field?: string | null;
  message?: string | null;
}

export class ApiRequestError extends Error {
  errors: ApiFieldError[];
  payload: unknown;
  status: number;

  constructor(message: string, status: number, payload?: unknown) {
    super(message);
    this.name = "ApiRequestError";
    this.errors = apiFieldErrors(payload);
    this.payload = payload;
    this.status = status;
  }
}

/**
 * True when the backend refused a change because the record changed since the page loaded it (409 STALE_STATE,
 * #150 and #151). The page should reload the record and let the user decide again.
 */
export function isStaleState(error: unknown) {
  return (
    error instanceof ApiRequestError &&
    error.status === 409 &&
    isRecord(error.payload) &&
    error.payload.code === "STALE_STATE"
  );
}

function isRecord(value: unknown): value is Record<string, unknown> {
  return Boolean(value) && typeof value === "object" && !Array.isArray(value);
}

export function getBackendApiUrl() {
  return typeof window === "undefined"
    ? SERVER_API_URL ?? PUBLIC_API_URL
    : PUBLIC_API_URL;
}

function unwrapBackendPayload(value: unknown) {
  const data = isRecord(value) && "data" in value ? value.data : value;

  if (isRecord(data) && "items" in data) {
    return data.items;
  }

  return data;
}

async function readJson(response: Response) {
  const text = await response.text();

  if (!text) {
    return null;
  }

  try {
    return JSON.parse(text) as unknown;
  } catch (error) {
    if (!response.ok) {
      return null;
    }

    throw error;
  }
}

function apiErrorMessage(value: unknown) {
  if (isRecord(value) && typeof value.message === "string") {
    return value.message;
  }

  if (isRecord(value) && isRecord(value.error) && typeof value.error.message === "string") {
    return value.error.message;
  }

  return null;
}

function apiFieldErrors(value: unknown): ApiFieldError[] {
  if (!isRecord(value) || !Array.isArray(value.errors)) {
    return [];
  }

  return value.errors
    .filter(isRecord)
    .map((error) => ({
      code: typeof error.code === "string" ? error.code : null,
      field: typeof error.field === "string" ? error.field : null,
      message: typeof error.message === "string" ? error.message : null
    }));
}

type ServerCredentialReader = () => Promise<string | null>;

let serverAccessTokenReader: ServerCredentialReader | null = null;
let serverSteamCookieReader: ServerCredentialReader | null = null;

/** Server credentials are read from this request's cookies and verified again by Spring. */
export function registerServerAccessTokenReader(reader: ServerCredentialReader) {
  serverAccessTokenReader = reader;
}

export function registerServerSteamCookieReader(reader: ServerCredentialReader) {
  serverSteamCookieReader = reader;
}

export async function getAccessToken(): Promise<string | null> {
  if (typeof window === "undefined") {
    return await serverAccessTokenReader?.() ?? null;
  }

  const { getSupabaseBrowserClient } = await import("@/lib/supabase");
  const supabase = getSupabaseBrowserClient();
  if (!supabase) {
    return null;
  }

  const { data, error } = await supabase.auth.getSession();
  if (error) {
    throw error;
  }

  return data.session?.access_token ?? null;
}

type ServerVisitorHeadersReader = () => Promise<Record<string, string>>;

let serverVisitorHeadersReader: ServerVisitorHeadersReader | null = null;

/** Called once by lib/server-session on the server; the reader returns the visitor-address headers for this request. */
export function registerServerVisitorHeadersReader(reader: ServerVisitorHeadersReader) {
  serverVisitorHeadersReader = reader;
}

/**
 * During server rendering, names the visitor for the backend, so its per-address limits on the public API count the
 * visitor and not this server (see lib/server-session). In the browser the backend sees the visitor directly.
 */
async function visitorHeaders(): Promise<Record<string, string>> {
  if (typeof window !== "undefined" || !serverVisitorHeadersReader) {
    return {};
  }

  return serverVisitorHeadersReader();
}

function hasCompatibleShape<T>(value: unknown, fallback: T): value is T {
  if (Array.isArray(fallback)) {
    if (!Array.isArray(value)) {
      return false;
    }

    const fallbackSample = fallback[0];

    if (!isRecord(fallbackSample) || value.length === 0) {
      return true;
    }

    return value.every((item) => {
      if (!isRecord(item)) {
        return false;
      }

      return Object.keys(fallbackSample).every((key) => key in item);
    });
  }

  if (fallback === null) {
    return value === null || isRecord(value);
  }

  if (isRecord(fallback)) {
    if (!isRecord(value)) {
      return false;
    }

    return Object.keys(fallback).every((key) => key in value);
  }

  return typeof value === typeof fallback;
}

async function requestApi(path: string, init?: ApiRequestInit) {
  const apiUrl = getBackendApiUrl();

  if (!apiUrl) {
    throw new Error("Backend API URL is not configured.");
  }

  const response = await fetch(`${apiUrl}${path}`, {
    ...init,
    cache: init?.cache ?? "no-store",
    headers: {
      "Content-Type": "application/json",
      ...(await visitorHeaders()),
      ...init?.headers
    },
    method: "GET"
  });
  const rawPayload = await readJson(response);

  if (!response.ok) {
    throw new ApiRequestError(
      apiErrorMessage(rawPayload) ?? "Backend request failed.",
      response.status,
      rawPayload
    );
  }

  return rawPayload;
}

export async function getApi<T>(path: string, init?: ApiRequestInit): Promise<T> {
  return unwrapBackendPayload(await requestApi(path, init)) as T;
}

export async function getPagedApi<T>(path: string, init?: ApiRequestInit): Promise<T> {
  const payload = await requestApi(path, init);

  return (isRecord(payload) && "data" in payload ? payload.data : payload) as T;
}

export async function postApi<T>(path: string, body: unknown): Promise<T> {
  const apiUrl = getBackendApiUrl();

  if (!apiUrl) {
    throw new Error("Backend API URL is not configured.");
  }

  const response = await fetch(`${apiUrl}${path}`, {
    body: JSON.stringify(body),
    cache: "no-store",
    credentials: "include",
    headers: {
      "Content-Type": "application/json"
    },
    method: "POST"
  });
  const rawPayload = await readJson(response);

  if (!response.ok) {
    throw new Error(apiErrorMessage(rawPayload) ?? "Backend request failed.");
  }

  return unwrapBackendPayload(rawPayload) as T;
}

async function requestAuthenticated<T>(
  path: string,
  init: RequestInit,
  accessToken?: string | null,
  unwrap = true
): Promise<T> {
  const token = accessToken === undefined ? await getAccessToken() : accessToken;
  const server = typeof window === "undefined";
  const cookie = !token && server ? await serverSteamCookieReader?.() : null;
  if (server && !token && !cookie) {
    throw new ApiRequestError("Login session expired. Please log in again.", 401);
  }

  const apiUrl = token || server ? getBackendApiUrl() : STEAM_BACKEND_PATH;
  if (!apiUrl) {
    throw new Error("Backend API URL is not configured.");
  }

  const headers = new Headers(init.headers);
  if (token) {
    headers.set("Authorization", `Bearer ${token}`);
  }
  if (cookie) {
    headers.set("Cookie", cookie);
  }
  const response = await fetch(`${apiUrl}${path}`, {
    ...init,
    cache: "no-store",
    credentials: "include",
    headers
  });
  const rawPayload = await readJson(response);

  if (!response.ok) {
    throw new ApiRequestError(
      apiErrorMessage(rawPayload) ?? "Authenticated backend request failed.",
      response.status,
      rawPayload
    );
  }

  return (unwrap ? unwrapBackendPayload(rawPayload) : rawPayload) as T;
}

function authenticatedJson<T>(
  method: "PATCH" | "POST" | "PUT",
  path: string,
  body: unknown,
  accessToken?: string | null
) {
  return requestAuthenticated<T>(path, {
    body: JSON.stringify(body),
    headers: { "Content-Type": "application/json" },
    method
  }, accessToken);
}

export function patchApiAuthenticated<T>(path: string, body: unknown, accessToken?: string | null) {
  return authenticatedJson<T>("PATCH", path, body, accessToken);
}

export function putApiAuthenticated<T>(path: string, body: unknown, accessToken?: string | null) {
  return authenticatedJson<T>("PUT", path, body, accessToken);
}

export function getApiAuthenticated<T>(
  path: string,
  accessToken?: string | null,
  options?: AuthenticatedGetOptions
) {
  return requestAuthenticated<T>(path, { method: "GET", signal: options?.signal }, accessToken, options?.unwrap);
}

export function postApiAuthenticated<T>(path: string, body: unknown, accessToken?: string | null) {
  return authenticatedJson<T>("POST", path, body, accessToken);
}

export function deleteApiAuthenticated<T>(path: string, accessToken?: string | null) {
  return requestAuthenticated<T>(path, { method: "DELETE" }, accessToken);
}

export function postFormApiAuthenticated<T>(path: string, body: FormData, accessToken?: string | null) {
  return requestAuthenticated<T>(path, { body, method: "POST" }, accessToken);
}

export async function fetchApi<T>(
  path: string,
  fallback: T,
  init?: RequestInit
): Promise<ApiResult<T>> {
  // Legacy helper for development-only fallback callers. Production feature data should use
  // the strict getApi/getPagedApi wrappers so missing backend data surfaces as an error.
  const apiUrl = getBackendApiUrl();

  if (!apiUrl) {
    return { data: fallback, source: "mock" };
  }

  try {
    const response = await fetch(`${apiUrl}${path}`, {
      ...init,
      headers: {
        "Content-Type": "application/json",
        ...init?.headers
      },
      next: { revalidate: 30 }
    });

    if (!response.ok) {
      return { data: fallback, source: "mock" };
    }

    const payload = unwrapBackendPayload(await readJson(response));

    if (!hasCompatibleShape(payload, fallback)) {
      return { data: fallback, source: "mock" };
    }

    return { data: payload, source: "api" };
  } catch {
    return { data: fallback, source: "mock" };
  }
}

import { NextResponse, type NextRequest } from "next/server";

import { getBackendApiUrl } from "@/lib/api";
import { getVisitorHeaders } from "@/lib/server-session";
import { STEAM_API_PATH, STEAM_SESSION_COOKIE } from "@/lib/steam-session";

const FLOW_COOKIE = "dotaops_steam_flow";
const BACKEND_RESOURCES = new Set([
  "admin", "analytics", "lookups", "match-imports", "matches", "me",
  "organizer", "team-invitations", "teams", "tournament-groups", "tournaments"
]);

type RouteContext = { params: Promise<{ parts: string[] }> };
type Flow = "login" | "link";

function failure(message: string, status: number) {
  return NextResponse.json({ message }, { headers: { "Cache-Control": "no-store" }, status });
}

function frontendOrigin(request: NextRequest) {
  const host = request.headers.get("host");
  return host ? `${request.nextUrl.protocol}//${host}` : request.nextUrl.origin;
}

function setFlowCookie(response: NextResponse, request: NextRequest, value: string, maxAge: number) {
  response.cookies.set(FLOW_COOKIE, value, {
    httpOnly: true,
    maxAge,
    path: STEAM_API_PATH,
    sameSite: "lax",
    secure: request.nextUrl.protocol === "https:"
  });
}

function flowRedirect(request: NextRequest, flow: Flow, result: "failed" | "success" | "unavailable") {
  const page = flow === "link" || result === "success" ? "/profile" : "/login";
  const response = new NextResponse(null, {
    headers: {
      "Cache-Control": "no-store",
      "Location": `${page}?steamLogin=${result}`,
      "Referrer-Policy": "no-referrer"
    },
    status: 303
  });
  setFlowCookie(response, request, "", 0);
  return response;
}

function steamFlowState(location: string, request: NextRequest) {
  try {
    const steamUrl = new URL(location);
    if (steamUrl.origin !== "https://steamcommunity.com" || steamUrl.pathname !== "/openid/login") {
      return null;
    }

    const callback = new URL(steamUrl.searchParams.get("openid.return_to") ?? "");
    const state = callback.searchParams.get("state");
    if (
      callback.origin !== frontendOrigin(request) ||
      callback.pathname !== `${STEAM_API_PATH}/callback` ||
      !state || !/^[A-Za-z0-9_-]{43}$/.test(state)
    ) {
      return null;
    }

    return state;
  } catch {
    return null;
  }
}

async function backendRequest(
  request: NextRequest,
  path: string,
  { cookie, bearer }: { cookie?: string; bearer?: string } = {}
) {
  const apiUrl = getBackendApiUrl();
  if (!apiUrl) {
    throw new Error("Backend API URL is not configured.");
  }

  const url = new URL(`${apiUrl.replace(/\/$/, "")}${path}`);
  const headers = new Headers(await getVisitorHeaders());
  if (cookie) {
    headers.set("Cookie", `${STEAM_SESSION_COOKIE}=${encodeURIComponent(cookie)}`);
  }
  if (bearer) {
    headers.set("Authorization", bearer);
  }
  const contentType = request.headers.get("content-type");
  if (contentType) {
    headers.set("Content-Type", contentType);
  }
  for (const name of ["origin", "user-agent"]) {
    const value = request.headers.get(name);
    if (value) headers.set(name, value);
  }

  const init: RequestInit & { duplex?: "half" } = {
    cache: "no-store",
    headers,
    method: request.method,
    redirect: "manual"
  };
  if (request.body) {
    init.body = request.body;
    init.duplex = "half";
  }

  return fetch(url, init);
}

function copySessionCookies(source: Response, target: NextResponse, request: NextRequest) {
  for (const cookie of source.headers.getSetCookie()) {
    if (cookie.startsWith(`${STEAM_SESSION_COOKIE}=`)) {
      const [pair, ...attributes] = cookie.split(";");
      const lifetime = attributes.filter((value) => /^\s*(max-age|expires)=/i.test(value));
      const fields = [pair, ...lifetime.map((value) => value.trim()), "Path=/", "HttpOnly", "SameSite=Lax"];
      if (request.nextUrl.protocol === "https:") fields.push("Secure");
      target.headers.append("Set-Cookie", fields.join("; "));
    }
  }
}

function backendResponse(upstream: Response, request: NextRequest) {
  const headers = new Headers({ "Cache-Control": "no-store" });
  const contentType = upstream.headers.get("content-type");
  if (contentType) {
    headers.set("Content-Type", contentType);
  }
  const response = new NextResponse(upstream.body, { headers, status: upstream.status });
  copySessionCookies(upstream, response, request);
  return response;
}

async function startSteam(request: NextRequest, flow: Flow) {
  const bearer = flow === "link" ? request.headers.get("authorization") : null;
  if (flow === "link" && !bearer?.startsWith("Bearer ")) {
    return failure("Sign in with email before linking a Steam account.", 401);
  }
  const upstream = await backendRequest(request, `/auth/steam/${flow}`, { bearer: bearer ?? undefined });
  if (flow === "link" && !upstream.ok) {
    return backendResponse(upstream, request);
  }

  const location = flow === "login"
    ? upstream.headers.get("location")
    : (await upstream.json()).data?.redirectUrl;
  const state = typeof location === "string" ? steamFlowState(location, request) : null;

  if (!state) {
    return flow === "login"
      ? flowRedirect(request, flow, "unavailable")
      : failure("Steam callback is not configured for this application.", 503);
  }

  const response = flow === "login"
    ? NextResponse.redirect(location)
    : NextResponse.json({ redirectUrl: location });
  response.headers.set("Cache-Control", "no-store");
  setFlowCookie(response, request, `${flow}:${state}`, 600);
  return response;
}

async function completeSteam(request: NextRequest) {
  const [kind, expected] = request.cookies.get(FLOW_COOKIE)?.value.split(":") ?? [];
  const flow = kind === "link" ? "link" : "login";
  const state = request.nextUrl.searchParams.get("state");
  if (!state || !expected || state !== expected || request.nextUrl.searchParams.get("openid.mode") === "cancel") {
    return flowRedirect(request, flow, "failed");
  }

  const upstream = await backendRequest(request, `/auth/steam/callback${request.nextUrl.search}`);
  const hasSession = upstream.headers.getSetCookie().some((cookie) =>
    cookie.startsWith(`${STEAM_SESSION_COOKIE}=`)
  );
  if ((!upstream.ok && upstream.status !== 302) || !hasSession) {
    return flowRedirect(request, flow, "failed");
  }

  const response = flowRedirect(request, flow, "success");
  if (flow === "login") {
    copySessionCookies(upstream, response, request);
  }
  return response;
}

async function steamRequest(request: NextRequest, { params }: RouteContext) {
  const { parts } = await params;
  const [action, ...path] = parts;
  const cookie = request.cookies.get(STEAM_SESSION_COOKIE)?.value;
  if (request.method !== "GET" && request.headers.get("origin") !== frontendOrigin(request)) {
    return failure("Request origin is not allowed.", 403);
  }

  try {
    if (path.length === 0) {
      if (action === "login" && request.method === "GET") return await startSteam(request, "login");
      if (action === "link" && request.method === "POST") return await startSteam(request, "link");
      if (action === "callback" && request.method === "GET") return await completeSteam(request);
      if (action === "session" && request.method === "GET") {
        const upstream = cookie ? await backendRequest(request, "/me/profile", { cookie }) : null;
        if (!upstream || upstream.status === 401) {
          const response = NextResponse.json({ data: null }, { headers: { "Cache-Control": "no-store" } });
          if (upstream) copySessionCookies(upstream, response, request);
          return response;
        }
        return backendResponse(upstream, request);
      }
      if (action === "logout" && request.method === "POST") {
        if (cookie) {
          // The backend revokes the session (#147), so a copied cookie stops working too. Sign-out in this
          // browser goes ahead even when the backend can't be reached.
          await backendRequest(request, "/auth/steam/logout", { cookie }).catch(() => null);
        }
        const response = new NextResponse(null, { headers: { "Cache-Control": "no-store" }, status: 204 });
        response.cookies.set(STEAM_SESSION_COOKIE, "", {
          httpOnly: true,
          maxAge: 0,
          path: "/",
          sameSite: "lax",
          secure: request.nextUrl.protocol === "https:"
        });
        setFlowCookie(response, request, "", 0);
        return response;
      }
    }

    if (
      action !== "backend" || !BACKEND_RESOURCES.has(path[0]) ||
      path.some((part) => part === "." || part === ".." || /[/\\]/.test(part))
    ) {
      return failure("Not found.", 404);
    }
    if (!cookie) {
      return failure("Login required.", 401);
    }

    const backendPath = "/" + path.map(encodeURIComponent).join("/") + request.nextUrl.search;
    return backendResponse(await backendRequest(request, backendPath, { cookie }), request);
  } catch {
    if (action === "login" || action === "callback") {
      const flow = request.cookies.get(FLOW_COOKIE)?.value.startsWith("link:") ? "link" : "login";
      return flowRedirect(request, flow, action === "login" ? "unavailable" : "failed");
    }
    return failure("The Steam session service is unavailable.", 502);
  }
}

export { steamRequest as GET, steamRequest as POST, steamRequest as PATCH, steamRequest as PUT, steamRequest as DELETE };

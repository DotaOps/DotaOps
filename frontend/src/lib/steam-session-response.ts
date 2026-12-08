import { NextResponse, type NextRequest } from "next/server.js";

import { STEAM_API_PATH, STEAM_FLOW_COOKIE, STEAM_LOGOUT_UNCONFIRMED, STEAM_SESSION_COOKIE } from "./steam-session.ts";

export function setSteamFlowCookie(response: NextResponse, request: NextRequest, value: string, maxAge: number) {
  response.cookies.set(STEAM_FLOW_COOKIE, value, {
    httpOnly: true,
    maxAge,
    path: STEAM_API_PATH,
    sameSite: "lax",
    secure: request.nextUrl.protocol === "https:"
  });
}

export async function signOutSteam(
  request: NextRequest,
  revoke: (cookie: string, signal: AbortSignal) => Promise<Response>
) {
  const cookie = request.cookies.get(STEAM_SESSION_COOKIE)?.value;
  let confirmed = true;
  if (cookie) {
    try {
      confirmed = (await revoke(cookie, AbortSignal.timeout(8_000))).ok;
    } catch {
      confirmed = false;
    }
  }

  const response = confirmed
    ? new NextResponse(null, { status: 204 })
    : NextResponse.json({ code: STEAM_LOGOUT_UNCONFIRMED }, { status: 503 });
  response.headers.set("Cache-Control", "no-store");
  response.cookies.set(STEAM_SESSION_COOKIE, "", {
    httpOnly: true,
    maxAge: 0,
    path: "/",
    sameSite: "lax",
    secure: request.nextUrl.protocol === "https:"
  });
  setSteamFlowCookie(response, request, "", 0);
  return response;
}

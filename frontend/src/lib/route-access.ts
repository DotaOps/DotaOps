export type RouteAccess = "admin" | "auth" | "organizer" | "public" | "public-content" | "transition";

const REDIRECT_ORIGIN = "https://dotaops.invalid";

export function routeAccessForPath(pathname: string): RouteAccess {
  if (pathname === "/" || pathname === "/login" || pathname === "/register") {
    return "public";
  }

  if (pathname === "/portal-entry") {
    return "transition";
  }

  if (pathname === "/turnirji" || pathname.startsWith("/turnirji/")) {
    return "public-content";
  }

  if (pathname === "/draft-simulation") {
    return "public-content";
  }

  if (pathname === "/stats" || pathname.startsWith("/stats/")) {
    return "public-content";
  }

  if (pathname === "/organizator" || pathname.startsWith("/organizator/")) {
    return "organizer";
  }

  if (pathname === "/admin" || pathname.startsWith("/admin/")) {
    return "admin";
  }

  return "auth";
}

export function isAdminRole(role?: string | null) {
  return role === "admin";
}

export function isOrganizerRole(role?: string | null) {
  return role === "organizer" || role === "admin";
}

export function isPublicShellRoute(pathname: string) {
  return routeAccessForPath(pathname) === "public";
}

export function safeLocalRedirectPath(value: string | null | undefined, fallback = "/dashboard") {
  const trimmed = value?.trim();

  if (!trimmed || trimmed.startsWith("//")) {
    return fallback;
  }

  try {
    const url = new URL(trimmed, REDIRECT_ORIGIN);

    if (url.origin !== REDIRECT_ORIGIN) {
      return fallback;
    }

    const path = url.pathname;
    if (path.startsWith("//") || /^\/(login|register|portal-entry)(?:\/|$)/.test(path)) {
      return fallback;
    }

    return path + url.search + url.hash;
  } catch {
    return fallback;
  }
}

export function loginHref(next: string) {
  return authFormHref("login", next);
}

/** Keep section anchors and ignore a delayed filter update after the user has left the page. */
export function replacePageQuery(pathname: string, query: string) {
  if (window.location.pathname !== pathname) return;
  const search = query ? "?" + query : "";
  window.history.replaceState(null, "", pathname + search + window.location.hash);
}

export function authFormHref(form: "login" | "register", next?: string | null) {
  const target = safeLocalRedirectPath(next, "");
  const path = "/" + form;
  return target ? path + "?next=" + encodeURIComponent(target) : path;
}

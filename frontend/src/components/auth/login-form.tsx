"use client";

import dynamic from "next/dynamic";
import Link from "next/link";
import { useCallback, useEffect, useState } from "react";
import type { FormEvent } from "react";

import { dashboardPathForRole, getCurrentUserProfile, loginWithEmailPassword } from "@/lib/auth";
import { safeLocalRedirectPath } from "@/lib/route-access";
import { STEAM_API_PATH } from "@/lib/steam-session";

// The sign-in animation (and GSAP with it) only loads once someone submits the form.
const loadPortalOverlay = () => import("@/components/auth/login-portal-overlay");
const LoginPortalOverlay = dynamic(() => loadPortalOverlay().then((module) => module.LoginPortalOverlay), {
  ssr: false
});

const steamLoginErrors = new Map([
  ["failed", "Steam sign-in was not completed. Please try again."],
  ["unavailable", "Steam sign-in is currently unavailable. You can still sign in with email."]
]);

const emailConfirmationErrors = new Map([
  ["failed", "The confirmation link could not be completed. If you already confirmed your email, sign in."],
  ["profile", "Email confirmed. Sign in to finish setting up your profile."]
]);

export function LoginForm({
  emailConfirmation,
  steamLogin,
  steamLogout
}: {
  emailConfirmation?: string;
  steamLogin?: string;
  steamLogout?: string;
}) {
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [remember, setRemember] = useState(false);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [portalDestination, setPortalDestination] = useState<string | null>(null);
  const [portalRole, setPortalRole] = useState<string | null>(null);

  const enterWorkspace = useCallback((destination: string) => {
    window.location.replace(destination);
  }, []);

  const callbackError = steamLoginErrors.get(steamLogin ?? "") ?? emailConfirmationErrors.get(emailConfirmation ?? "");

  useEffect(() => {
    let isMounted = true;

    getCurrentUserProfile()
      .then((profile) => {
        if (!isMounted || !profile) {
          return;
        }

        const target = getRedirectTarget(dashboardPathForRole(profile.role));
        window.location.replace(target);
      })
      .catch(() => {
        // Staying on the login form is correct when no valid session exists.
      });

    return () => {
      isMounted = false;
    };
  }, []);

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setNotice(null);
    setIsLoading(true);

    try {
      void loadPortalOverlay();
      const result = await loginWithEmailPassword({ email, password, remember });
      setNotice(result.message ?? "Logged in.");
      const destination = getRedirectTarget(result.dashboardPath);
      setPortalRole(result.role ?? null);
      setPortalDestination(destination);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Login failed.");
      setPortalDestination(null);
      setPortalRole(null);
      setIsLoading(false);
    }
  }

  return (
    <main className="au-main">
      {/* auth-login-card: the sign-in animation finds the form by this class to pull it into the portal. */}
      <section className="au-panel auth-login-card">
        <h1 className="au-title">Login to DotaOps</h1>
        <span aria-hidden="true" className="pb-rule" />

        <form className="au-form" onSubmit={onSubmit}>
          <label className="au-field">
            <span>Email</span>
            <input
              autoComplete="email"
              onChange={(event) => setEmail(event.target.value)}
              required
              type="email"
              value={email}
            />
          </label>

          <label className="au-field">
            <span>Password</span>
            <input
              autoComplete="current-password"
              onChange={(event) => setPassword(event.target.value)}
              required
              type="password"
              value={password}
            />
          </label>

          <label className="au-check">
            <input
              checked={remember}
              onChange={(event) => setRemember(event.target.checked)}
              type="checkbox"
            />
            <span>Keep me signed in</span>
          </label>

          {error || (!isLoading && callbackError) ? (
            <p className="au-message au-message-error" role="alert">{error ?? callbackError}</p>
          ) : null}
          {steamLogout === "unconfirmed" && !isLoading ? (
            <output className="au-message au-message-error">
              Signed out in this browser. The server could not confirm that your Steam session was revoked.
            </output>
          ) : null}
          {notice ? <p className="au-message au-message-ok">{notice}</p> : null}

          <button className="pb-button pb-button-solid au-submit" disabled={isLoading} type="submit">
            {isLoading ? "Logging in..." : "Login"}
          </button>
        </form>

        <div className="au-or">
          <a className="pb-button" href={`${STEAM_API_PATH}/login`}>
            Sign in with Steam
          </a>
          <p className="au-aside">
            No account yet? <Link href="/register">Create account</Link>
          </p>
          <p className="au-aside">
            Tournaments and stats are open without an account: <Link href="/turnirji">view tournaments</Link>.
          </p>
        </div>
      </section>

      {portalDestination ? (
        <LoginPortalOverlay
          destination={portalDestination}
          onComplete={enterWorkspace}
          onSkip={enterWorkspace}
          role={portalRole}
        />
      ) : null}
    </main>
  );
}
function getRedirectTarget(defaultPath: string): string {
  try {
    if (typeof window === "undefined") {
      return defaultPath;
    }

    const params = new URLSearchParams(window.location.search);
    return safeLocalRedirectPath(params.get("next"), defaultPath);
  } catch {
    // Ignore and fall back to default
  }

  return defaultPath;
}


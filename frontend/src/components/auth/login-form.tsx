"use client";

import Link from "next/link";
import { useEffect, useState } from "react";
import type { FormEvent } from "react";

import { dashboardPathForRole, getCurrentUserProfile, loginWithEmailPassword } from "@/lib/auth";
import { safeLocalRedirectPath } from "@/lib/route-access";
import { STEAM_API_PATH } from "@/lib/steam-session";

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
  const [isEntering, setIsEntering] = useState(false);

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
      const result = await loginWithEmailPassword({ email, password, remember });
      setNotice(result.message ?? "Logged in.");
      // Leave straight away; the short handoff below only covers the page load and never delays it (issue #209).
      setIsEntering(true);
      window.location.replace(getRedirectTarget(result.dashboardPath));
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Login failed.");
      setIsEntering(false);
      setIsLoading(false);
    }
  }

  return (
    <main className="au-main">
      <section className="au-panel">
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

      {isEntering ? (
        <div aria-live="polite" className="au-handoff" data-testid="login-handoff" role="status">
          <div className="au-handoff-card">
            <span aria-hidden="true" className="pb-rule" />
            <p className="au-handoff-label">Signed in</p>
            <p className="au-handoff-title">Opening your workspace</p>
          </div>
        </div>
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


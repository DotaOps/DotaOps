"use client";

import { Info, KeyRound, LogIn, Mail, RadioTower } from "lucide-react";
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

export function LoginForm({
  emailConfirmation,
  steamLogin
}: {
  emailConfirmation?: string;
  steamLogin?: string;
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

  const callbackError =
    steamLogin === "failed" ? "Steam sign-in was not completed. Please try again."
      : steamLogin === "unavailable" ? "Steam sign-in is currently unavailable. You can still sign in with email."
        : emailConfirmation === "failed" ? "The confirmation link could not be completed. If you already confirmed your email, sign in."
          : emailConfirmation === "profile" ? "Email confirmed. Sign in to finish setting up your profile." : null;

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
      setNotice(result.message ?? "Dashboard uplink prepared.");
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
    <main className="auth-login-main">
      <section className="auth-card auth-login-card">
        <div className="auth-card-line" />
        <div className="auth-card-heading">
          <h1>Login to DotaOps</h1>
          <p>Enter the operations hub and continue your tournament workflow.</p>
        </div>

        <form className="auth-form" onSubmit={onSubmit}>
          <label>
            <span>Operator Email</span>
            <div className="auth-input-wrap">
              <Mail size={20} />
              <input
                autoComplete="email"
                onChange={(event) => setEmail(event.target.value)}
                placeholder="operator@dotaops.com"
                required
                type="email"
                value={email}
              />
            </div>
          </label>

          <label>
            <span className="auth-label-row">
              Access Key
              <small>Forgot password?</small>
            </span>
            <div className="auth-input-wrap">
              <KeyRound size={20} />
              <input
                autoComplete="current-password"
                onChange={(event) => setPassword(event.target.value)}
                placeholder="............"
                required
                type="password"
                value={password}
              />
            </div>
          </label>

          <label className="auth-checkbox">
            <input
              checked={remember}
              onChange={(event) => setRemember(event.target.checked)}
              type="checkbox"
            />
            <span>Remember this terminal session</span>
          </label>

          {error || (!isLoading && callbackError) ? (
            <p className="auth-message auth-error" role="alert">{error ?? callbackError}</p>
          ) : null}
          {notice ? <p className="auth-message auth-success">{notice}</p> : null}

          <button className="auth-submit" disabled={isLoading} type="submit">
            <LogIn size={20} />
            {isLoading ? "Connecting..." : "Login"}
          </button>
        </form>

        <div className="auth-card-secondary">
          <p>
            New operator? <Link href="/register">Create account</Link>
          </p>
          <p>
            <a href={`${STEAM_API_PATH}/login`}>Sign in with Steam</a>
          </p>
          <div>
            <Info size={18} />
            <span>
              Public visitors can still <Link href="/turnirji">view tournaments</Link> without
              logging in.
            </span>
          </div>
        </div>
      </section>

      <div className="auth-uplink-row">
        <span>
          <i />
          <i />
          <i />
          Dashboard uplink prepared
        </span>
        <span>
          Latency: 24ms <RadioTower size={14} />
        </span>
      </div>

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


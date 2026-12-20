"use client";

import Link from "next/link";
import { authFormHref, safeLocalRedirectPath } from "@/lib/route-access";
import { useEffect, useState } from "react";
import type { SubmitEvent } from "react";

import {
  registerWithEmailPassword,
  RegistrationRateLimitError,
  type RequestedAuthRole
} from "@/lib/auth";
import { classNames } from "@/lib/utils";

const roleOptions: Array<{
  role: RequestedAuthRole;
  label: string;
  detail: string;
}> = [
  {
    detail: "Join a team or create your own. Creating a team makes you its captain.",
    label: "Player",
    role: "player"
  },
  {
    detail: "Create and manage tournaments.",
    label: "Organizer",
    role: "organizer"
  }
];

type RegisterField =
  | "nickname"
  | "displayName"
  | "email"
  | "password"
  | "confirmPassword"
  | "countryCode"
  | "bio";

type RegisterErrors = Partial<Record<RegisterField, string>>;

function hasEmailDomain(email: string) {
  const parts = email.split("@");
  const [name, domain] = parts;
  if (parts.length !== 2 || !name || !domain || /\s/.test(email)) return false;
  const dot = domain.lastIndexOf(".");
  return dot > 0 && dot < domain.length - 1;
}

function normalizedEmail(value: string) {
  return value.trim().toLowerCase();
}

function validateRegisterForm(input: {
  bio: string;
  confirmPassword: string;
  countryCode: string;
  displayName: string;
  email: string;
  nickname: string;
  password: string;
}) {
  const errors: RegisterErrors = {};
  const email = normalizedEmail(input.email);
  const nickname = input.nickname.trim();
  const displayName = input.displayName.trim();
  const countryCode = input.countryCode.trim();

  if (!nickname) {
    errors.nickname = "Nickname is required.";
  } else if (nickname.length < 2 || nickname.length > 40) {
    errors.nickname = "Nickname must be 2-40 characters.";
  }

  if (!displayName) {
    errors.displayName = "Display name is required.";
  } else if (displayName.length > 80) {
    errors.displayName = "Display name must be 80 characters or fewer.";
  }

  if (!email) {
    errors.email = "Email is required.";
  } else if (!hasEmailDomain(email)) {
    errors.email = "Enter a valid email address.";
  }

  if (!input.password) {
    errors.password = "Password is required.";
  } else if (input.password.length < 6) {
    errors.password = "Password must be at least 6 characters.";
  }

  if (input.confirmPassword !== input.password) {
    errors.confirmPassword = "Passwords do not match.";
  }

  if (countryCode && !/^[A-Za-z]{2}$/.test(countryCode)) {
    errors.countryCode = "Use a 2-letter country or region code.";
  }

  if (input.bio.trim().length > 500) {
    errors.bio = "Short bio must be 500 characters or fewer.";
  }

  return errors;
}

export function RegisterForm({ nextPath }: Readonly<{ nextPath?: string }>) {
  const [nickname, setNickname] = useState("");
  const [displayName, setDisplayName] = useState("");
  const [email, setEmail] = useState("");
  const [password, setPassword] = useState("");
  const [confirmPassword, setConfirmPassword] = useState("");
  const [countryCode, setCountryCode] = useState("");
  const [steamIdOrProfile, setSteamIdOrProfile] = useState("");
  const [bio, setBio] = useState("");
  const [requestedRole, setRequestedRole] = useState<RequestedAuthRole>("player");
  const [error, setError] = useState<string | null>(null);
  const [fieldErrors, setFieldErrors] = useState<RegisterErrors>({});
  const [notice, setNotice] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(false);
  const [submitted, setSubmitted] = useState(false);
  const [cooldownSeconds, setCooldownSeconds] = useState(0);
  const submitLabel = cooldownSeconds > 0 ? `Retry in ${cooldownSeconds}s` : "Create account";

  useEffect(() => {
    if (cooldownSeconds <= 0) {
      return;
    }

    const timer = window.setInterval(() => {
      setCooldownSeconds((current) => Math.max(0, current - 1));
    }, 1000);

    return () => window.clearInterval(timer);
  }, [cooldownSeconds]);

  async function onSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    if (submitted || isLoading) return;
    setError(null);
    setFieldErrors({});
    setNotice(null);

    const validationErrors = validateRegisterForm({
      bio,
      confirmPassword,
      countryCode,
      displayName,
      email,
      nickname,
      password
    });

    if (Object.keys(validationErrors).length > 0) {
      setFieldErrors(validationErrors);
      setError("Check the highlighted fields before registering.");
      return;
    }

    if (cooldownSeconds > 0) {
      setError("Too many registration attempts. Please wait a few minutes before trying again.");
      return;
    }

    setIsLoading(true);

    try {
      const result = await registerWithEmailPassword({
        bio: bio.trim(),
        countryCode: countryCode.trim(),
        displayName: displayName.trim(),
        email: normalizedEmail(email),
        nickname: nickname.trim(),
        password,
        requestedRole,
        steamIdOrProfile: steamIdOrProfile.trim()
      });
      setNotice(result.message ?? "Account created.");
      setSubmitted(true);
      setIsLoading(false);

      if (!result.requiresEmailConfirmation) {
        window.setTimeout(() => {
          window.location.replace(safeLocalRedirectPath(nextPath, result.dashboardPath));
        }, 900);
      }
    } catch (error_) {
      if (error_ instanceof RegistrationRateLimitError) {
        setCooldownSeconds(error_.retryAfterSeconds);
      }

      setError(error_ instanceof Error ? error_.message : "Registration failed.");
      setIsLoading(false);
    }
  }

  return (
    <main className="au-main">
      <section className="au-panel au-panel-wide">
        <h1 className="au-title">Create your account</h1>
        <span aria-hidden="true" className="pb-rule" />
        <p className="au-intro">
          Players join or create teams and register them for tournaments. Organizers create and run tournaments.
        </p>

        <form className="au-form" onSubmit={onSubmit}>
          <div className="au-grid">
            <label className="au-field">
              <span>Nickname</span>
              <input
                aria-invalid={Boolean(fieldErrors.nickname)}
                onChange={(event) => setNickname(event.target.value)}
                required
                value={nickname}
              />
              {fieldErrors.nickname ? (
                <small className="au-field-error">{fieldErrors.nickname}</small>
              ) : null}
            </label>
            <label className="au-field">
              <span>Display name</span>
              <input
                aria-invalid={Boolean(fieldErrors.displayName)}
                onChange={(event) => setDisplayName(event.target.value)}
                required
                value={displayName}
              />
              {fieldErrors.displayName ? (
                <small className="au-field-error">{fieldErrors.displayName}</small>
              ) : null}
            </label>
            <label className="au-field au-wide">
              <span>Email</span>
              <input
                aria-invalid={Boolean(fieldErrors.email)}
                autoComplete="email"
                onChange={(event) => setEmail(event.target.value)}
                required
                type="email"
                value={email}
              />
              {fieldErrors.email ? (
                <small className="au-field-error">{fieldErrors.email}</small>
              ) : null}
            </label>
            <label className="au-field">
              <span>Password</span>
              <input
                aria-invalid={Boolean(fieldErrors.password)}
                autoComplete="new-password"
                onChange={(event) => setPassword(event.target.value)}
                required
                type="password"
                value={password}
              />
              {fieldErrors.password ? (
                <small className="au-field-error">{fieldErrors.password}</small>
              ) : null}
            </label>
            <label className="au-field">
              <span>Confirm password</span>
              <input
                aria-invalid={Boolean(fieldErrors.confirmPassword)}
                autoComplete="new-password"
                onChange={(event) => setConfirmPassword(event.target.value)}
                required
                type="password"
                value={confirmPassword}
              />
              {fieldErrors.confirmPassword ? (
                <small className="au-field-error">{fieldErrors.confirmPassword}</small>
              ) : null}
            </label>
          </div>

          <fieldset className="au-group">
            <legend>Optional</legend>
            <div className="au-grid">
              <label className="au-field">
                <span>Country or region code</span>
                <input
                  aria-invalid={Boolean(fieldErrors.countryCode)}
                  maxLength={2}
                  onChange={(event) => setCountryCode(event.target.value)}
                  placeholder="SI"
                  value={countryCode}
                />
                {fieldErrors.countryCode ? (
                  <small className="au-field-error">{fieldErrors.countryCode}</small>
                ) : null}
              </label>
              <label className="au-field">
                <span>Steam ID or profile link</span>
                <input
                  onChange={(event) => setSteamIdOrProfile(event.target.value)}
                  placeholder="steamcommunity.com/id/..."
                  value={steamIdOrProfile}
                />
              </label>
              <label className="au-field au-wide">
                <span>Short bio</span>
                <textarea
                  aria-invalid={Boolean(fieldErrors.bio)}
                  onChange={(event) => setBio(event.target.value)}
                  rows={4}
                  value={bio}
                />
                {fieldErrors.bio ? (
                  <small className="au-field-error">{fieldErrors.bio}</small>
                ) : null}
              </label>
            </div>
          </fieldset>

          <fieldset className="au-group">
            <legend>Account type</legend>
            <div className="au-roles">
              {roleOptions.map((option) => (
                <button
                  aria-pressed={requestedRole === option.role}
                  className={classNames("au-role", requestedRole === option.role && "is-selected")}
                  key={option.role}
                  onClick={() => setRequestedRole(option.role)}
                  type="button"
                >
                  <strong>{option.label}</strong>
                  <small>{option.detail}</small>
                </button>
              ))}
            </div>
            <p className="au-note">
              If you are asked to confirm your email, open the link we send you before logging in.
            </p>
          </fieldset>

          {error ? <p className="au-message au-message-error" role="alert">{error}</p> : null}
          {cooldownSeconds > 0 ? (
            <p className="au-message" aria-live="polite">
              Registration is temporarily locked. Try again in {cooldownSeconds}s.
            </p>
          ) : null}
          {notice ? <output className="au-message au-message-ok">{notice}</output> : null}

          <button
            className="pb-button pb-button-solid au-submit"
            disabled={submitted || isLoading || cooldownSeconds > 0}
            type="submit"
          >
            {isLoading ? "Creating account..." : submitLabel}
          </button>

          <p className="au-aside">
            Already have an account? <Link href={authFormHref("login", nextPath)}>Login</Link>
          </p>
        </form>
      </section>
    </main>
  );
}

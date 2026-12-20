"use client";

import { Camera, ExternalLink, UserRound } from "lucide-react";
import Link from "next/link";
import { useEffect, useRef, useState } from "react";
import type { SubmitEvent } from "react";

import { useCurrentUserProfile, useRefreshCurrentUserProfile } from "@/components/current-user-profile-context";
import { DiscordConnection } from "@/components/profile/discord-connection";
import { TestNotification } from "@/components/profile/test-notification";
import { PageHeader, Section } from "@/components/ui/ui";
import {
  signOutCurrentUser,
  startSteamProfileLink,
  updateCurrentUserProfile,
  uploadCurrentUserAvatar,
  type CurrentUserProfile,
  type ProfileRole
} from "@/lib/auth";
import { IMAGE_ACCEPT, imageFileProblem } from "@/lib/signed-upload";

import "./profile.css";

interface ProfileFormState {
  bio: string;
  countryCode: string;
  displayName: string;
  nickname: string;
}

const MAX_AVATAR_BYTES = 2 * 1024 * 1024;

function roleLabel(role: ProfileRole) {
  switch (role) {
    case "admin":
      return "Admin";
    case "organizer":
      return "Organizer";
    case "player":
      return "Player";
    case "visitor":
      return "Visitor";
  }
}

function formStateFromProfile(profile: CurrentUserProfile): ProfileFormState {
  return {
    bio: profile.bio ?? "",
    countryCode: profile.countryCode ?? "",
    displayName: profile.displayName ?? "",
    nickname: profile.nickname
  };
}

function isSameForm(a: ProfileFormState, b: ProfileFormState | null) {
  return Boolean(b)
    && a.bio === b?.bio
    && a.countryCode === b.countryCode
    && a.displayName === b.displayName
    && a.nickname === b.nickname;
}

function formatDate(value: string) {
  return new Intl.DateTimeFormat("en", { day: "numeric", month: "short", year: "numeric" }).format(new Date(value));
}

/** The app shell already has the profile (server-rendered), so the page renders without a fetch of its own. */
export function ProfilePage() {
  const shellProfile = useCurrentUserProfile();

  if (!shellProfile) {
    return (
      <div className="ui-page">
        <PageHeader subtitle="Sign in to view and edit your profile." title="Profile" />
        <div>
          <Link className="ui-button ui-button-primary" href="/login?next=%2Fprofile">
            Sign in
          </Link>
        </div>
      </div>
    );
  }

  return <ProfileEditor initialProfile={shellProfile} key={shellProfile.profileId ?? shellProfile.nickname} />;
}

function ProfileEditor({ initialProfile }: Readonly<{ initialProfile: CurrentUserProfile }>) {
  const refreshShellProfile = useRefreshCurrentUserProfile();
  const [profile, setProfile] = useState<CurrentUserProfile>(initialProfile);
  const [form, setForm] = useState<ProfileFormState>(() => formStateFromProfile(initialProfile));
  const [initialForm, setInitialForm] = useState<ProfileFormState | null>(() => formStateFromProfile(initialProfile));
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [isSaving, setIsSaving] = useState(false);
  const [isSigningOut, setIsSigningOut] = useState(false);
  const [isLinkingSteam, setIsLinkingSteam] = useState(false);
  const [isUploadingAvatar, setIsUploadingAvatar] = useState(false);
  const [avatarPreviewUrl, setAvatarPreviewUrl] = useState<string | null>(null);
  const avatarInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    const status = new URLSearchParams(window.location.search).get("steamLogin");
    if (status === "success" && initialProfile.steamId) {
      void Promise.resolve().then(() => setNotice("Steam account connected."));
    } else if (status === "failed") {
      void Promise.resolve().then(() => setError("Steam connection was not completed. Please try again."));
    }
  }, [initialProfile.steamId]);

  useEffect(() => {
    return () => {
      if (avatarPreviewUrl?.startsWith("blob:")) {
        URL.revokeObjectURL(avatarPreviewUrl);
      }
    };
  }, [avatarPreviewUrl]);

  const isDirty = !isSameForm(form, initialForm);

  function updateField(field: keyof ProfileFormState, value: string) {
    setNotice(null);
    setForm((current) => ({ ...current, [field]: value }));
  }

  async function onSubmit(event: SubmitEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    setNotice(null);
    setIsSaving(true);

    try {
      const result = await updateCurrentUserProfile(form);

      if (result.profile) {
        setProfile(result.profile);
        const nextForm = formStateFromProfile(result.profile);
        setForm(nextForm);
        setInitialForm(nextForm);
        void refreshShellProfile?.();
      }

      setNotice(result.message ?? "Profile saved.");
    } catch (error_) {
      setError(error_ instanceof Error ? error_.message : "Profile update failed.");
    } finally {
      setIsSaving(false);
    }
  }

  function discardChanges() {
    if (initialForm) {
      setForm(initialForm);
      setError(null);
      setNotice(null);
    }
  }

  async function signOut() {
    setError(null);
    setIsSigningOut(true);

    try {
      const { steamRevocationConfirmed } = await signOutCurrentUser();
      window.location.replace(steamRevocationConfirmed ? "/login" : "/login?steamLogout=unconfirmed");
    } catch (error_) {
      setError(error_ instanceof Error ? error_.message : "Sign out failed.");
      setIsSigningOut(false);
    }
  }

  async function connectSteam() {
    setError(null);
    setNotice(null);
    setIsLinkingSteam(true);

    try {
      window.location.assign(await startSteamProfileLink());
    } catch (error_) {
      setError(error_ instanceof Error ? error_.message : "Steam connection could not be started.");
      setIsLinkingSteam(false);
    }
  }

  async function handleAvatarFile(file: File | undefined) {
    if (!file) {
      return;
    }

    setError(null);
    setNotice(null);

    const fileProblem = imageFileProblem(file, MAX_AVATAR_BYTES);
    if (fileProblem) {
      setError(fileProblem);
      return;
    }

    setAvatarPreviewUrl(URL.createObjectURL(file));
    setIsUploadingAvatar(true);

    try {
      const avatarUrl = await uploadCurrentUserAvatar(file);
      setProfile((current) => ({ ...current, avatarUrl }));
      void refreshShellProfile?.();
      setNotice("Avatar updated.");
    } catch (error_) {
      setError(error_ instanceof Error ? error_.message : "Avatar upload failed.");
    } finally {
      setAvatarPreviewUrl(null);
      setIsUploadingAvatar(false);
    }
  }


  const avatarUrl = avatarPreviewUrl ?? profile.avatarUrl;
  const steamConnected = Boolean(profile.steamId);
  const connectLabel = steamConnected ? "Reconnect" : "Connect Steam";
  let syncLabel = "Links automatically once Steam is connected.";
  if (profile.opendotaProfileSyncedAt) {
    syncLabel = `Account ${profile.opendotaAccountId ?? ""} · synced ${formatDate(profile.opendotaProfileSyncedAt)}`;
  } else if (profile.opendotaAccountId) {
    syncLabel = `Account ${profile.opendotaAccountId} · waiting for first sync`;
  }

  return (
    <div className="ui-page profile">
      <header className="profile-identity">
        <div className="profile-avatar">
          {avatarUrl ? (
            <div
              aria-label={`${profile.nickname} avatar`}
              className="ui-avatar profile-avatar-image"
              role="img"
              style={{ backgroundImage: `url(${avatarUrl})` }}
            />
          ) : (
            <div className="ui-avatar profile-avatar-image" aria-hidden="true">
              <UserRound size={32} />
            </div>
          )}
          <button
            aria-label="Change avatar"
            className="profile-avatar-button"
            disabled={isUploadingAvatar}
            onClick={() => avatarInputRef.current?.click()}
            title="Change avatar"
            type="button"
          >
            <Camera size={14} />
          </button>
          <input
            accept={IMAGE_ACCEPT}
            hidden
            onChange={(event) => {
              const file = event.target.files?.[0];
              event.target.value = "";
              void handleAvatarFile(file);
            }}
            ref={avatarInputRef}
            type="file"
          />
        </div>
        <div>
          <h1 className="ui-page-title">{profile.displayName || profile.nickname}</h1>
          <div className="profile-identity-meta">
            {profile.displayName && profile.displayName !== profile.nickname && (
              <span className="ui-muted">@{profile.nickname}</span>
            )}
            <span className="ui-pill">{roleLabel(profile.role)}</span>
            {profile.role === "player" && (
              <Link className="ui-link" href="/analitika?tab=insights">My Insights</Link>
            )}
            {isUploadingAvatar && <span className="ui-muted">Uploading avatar…</span>}
          </div>
        </div>
      </header>

      {error && <p className="ui-alert ui-alert-error" role="alert">{error}</p>}
      {notice && !isDirty && <output className="ui-alert ui-alert-success">{notice}</output>}

      <form className="ui-section" onSubmit={onSubmit}>
        <div className="ui-section-head">
          <h2 className="ui-section-title">Details</h2>
        </div>
        <div className="ui-card">
          <div className="ui-form-grid">
            <label className="ui-field">
              <span>Nickname</span>
              <input
                className="ui-input"
                maxLength={40}
                minLength={2}
                onChange={(event) => updateField("nickname", event.target.value)}
                required
                value={form.nickname}
              />
            </label>
            <label className="ui-field">
              <span>Display name</span>
              <input
                className="ui-input"
                onChange={(event) => updateField("displayName", event.target.value)}
                placeholder={form.nickname}
                value={form.displayName}
              />
            </label>
            <label className="ui-field">
              <span>Country or region</span>
              <input
                className="ui-input"
                maxLength={24}
                onChange={(event) => updateField("countryCode", event.target.value)}
                placeholder="e.g. SI"
                value={form.countryCode}
              />
            </label>
            <label className="ui-field">
              <span>Email</span>
              <input className="ui-input" readOnly value={profile.email ?? "—"} />
            </label>
            <label className="ui-field ui-field-wide">
              <span>Bio</span>
              <textarea
                className="ui-input"
                onChange={(event) => updateField("bio", event.target.value)}
                placeholder="A line or two about you and your role in the team."
                rows={4}
                value={form.bio}
              />
            </label>
          </div>
          <p className="ui-field-hint">
            Your role ({roleLabel(profile.role)}) can only be changed by an admin.
          </p>
        </div>

        {(isDirty || isSaving) && (
          <div className="ui-savebar">
            <span className="ui-muted">Unsaved changes</span>
            <div className="ui-row">
              <button className="ui-button ui-button-quiet" disabled={isSaving} onClick={discardChanges} type="button">
                Discard
              </button>
              <button className="ui-button ui-button-primary" disabled={isSaving} type="submit">
                {isSaving ? "Saving…" : "Save changes"}
              </button>
            </div>
          </div>
        )}
      </form>

      <Section title="Connections">
        <ul className="ui-card ui-card-flush ui-list">
          <li>
            <div className="profile-connection">
              <strong>Steam</strong>
              {steamConnected ? (
                <a
                  className="ui-link ui-mono"
                  href={`https://steamcommunity.com/profiles/${profile.steamId}`}
                  rel="noreferrer"
                  target="_blank"
                >
                  {profile.steamId} <ExternalLink aria-hidden="true" size={12} />
                </a>
              ) : (
                <span className="ui-muted">Connect Steam to import your matches.</span>
              )}
            </div>
            <div className="ui-row">
              <span className={steamConnected ? "ui-pill ui-pill-ok" : "ui-pill"}>
                {steamConnected ? "Connected" : "Not connected"}
              </span>
              {((!steamConnected || profile.email)) && (
                <button
                  className={steamConnected ? "ui-button ui-button-ghost ui-button-sm" : "ui-button ui-button-primary ui-button-sm"}
                  disabled={isLinkingSteam}
                  onClick={connectSteam}
                  type="button"
                >
                  {isLinkingSteam ? "Redirecting…" : connectLabel}
                </button>
              )}
            </div>
          </li>
          <li>
            <div className="profile-connection">
              <strong>OpenDota</strong>
              <span className="ui-muted">
                {syncLabel}
              </span>
            </div>
            <span className={profile.opendotaProfileSyncedAt ? "ui-pill ui-pill-ok" : "ui-pill"}>
              {profile.opendotaProfileSyncedAt ? "Synced" : "Pending"}
            </span>
          </li>
          <DiscordConnection onError={setError} onNotice={setNotice} />
          {profile.role === "admin" && <TestNotification onError={setError} onNotice={setNotice} />}
        </ul>
      </Section>

      <div className="profile-signout">
        <button className="ui-button ui-button-danger" disabled={isSigningOut} onClick={signOut} type="button">
          {isSigningOut ? "Signing out…" : "Sign out"}
        </button>
      </div>
    </div>
  );
}

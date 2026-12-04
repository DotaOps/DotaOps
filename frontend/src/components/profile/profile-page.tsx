"use client";

import { Camera, ExternalLink, UserRound } from "lucide-react";
import Link from "next/link";
import { useRouter } from "next/navigation";
import { useEffect, useRef, useState } from "react";
import type { FormEvent } from "react";

import { PageHeader, Section } from "@/components/ui/ui";
import {
  getCurrentUserProfile,
  signOutCurrentUser,
  startSteamProfileLink,
  updateCurrentUserProfile,
  uploadCurrentUserAvatar,
  type CurrentUserProfile,
  type ProfileRole
} from "@/lib/auth";

import "./profile.css";

interface ProfileFormState {
  bio: string;
  countryCode: string;
  displayName: string;
  nickname: string;
}

const MAX_AVATAR_BYTES = 5 * 1024 * 1024;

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

export function ProfilePage() {
  const router = useRouter();
  const [profile, setProfile] = useState<CurrentUserProfile | null>(null);
  const [form, setForm] = useState<ProfileFormState>({ bio: "", countryCode: "", displayName: "", nickname: "" });
  const [initialForm, setInitialForm] = useState<ProfileFormState | null>(null);
  const [error, setError] = useState<string | null>(null);
  const [notice, setNotice] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [isSaving, setIsSaving] = useState(false);
  const [isSigningOut, setIsSigningOut] = useState(false);
  const [isLinkingSteam, setIsLinkingSteam] = useState(false);
  const [isUploadingAvatar, setIsUploadingAvatar] = useState(false);
  const [avatarPreviewUrl, setAvatarPreviewUrl] = useState<string | null>(null);
  const avatarInputRef = useRef<HTMLInputElement | null>(null);

  useEffect(() => {
    let isMounted = true;

    getCurrentUserProfile()
      .then((loadedProfile) => {
        if (!isMounted) {
          return;
        }

        setProfile(loadedProfile);

        if (loadedProfile) {
          const nextForm = formStateFromProfile(loadedProfile);
          setForm(nextForm);
          setInitialForm(nextForm);

          if (new URLSearchParams(window.location.search).get("steamLogin") === "success") {
            setNotice("Steam account connected.");
          }
        }
      })
      .catch((caught) => {
        if (isMounted) {
          setError(caught instanceof Error ? caught.message : "Profile could not be loaded.");
        }
      })
      .finally(() => {
        if (isMounted) {
          setIsLoading(false);
        }
      });

    return () => {
      isMounted = false;
    };
  }, []);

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

  async function onSubmit(event: FormEvent<HTMLFormElement>) {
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
      }

      setNotice(result.message ?? "Profile saved.");
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Profile update failed.");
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
      await signOutCurrentUser();
      router.push("/login");
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Sign out failed.");
      setIsSigningOut(false);
    }
  }

  async function connectSteam() {
    setError(null);
    setNotice(null);
    setIsLinkingSteam(true);

    try {
      window.location.assign(await startSteamProfileLink());
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Steam connection could not be started.");
      setIsLinkingSteam(false);
    }
  }

  async function handleAvatarFile(file: File | undefined) {
    if (!file) {
      return;
    }

    setError(null);
    setNotice(null);

    if (!file.type.startsWith("image/")) {
      setError("Avatar must be an image.");
      return;
    }

    if (file.size > MAX_AVATAR_BYTES) {
      setError("Avatar must be 5 MB or smaller.");
      return;
    }

    const localPreviewUrl = URL.createObjectURL(file);
    setAvatarPreviewUrl((current) => {
      if (current?.startsWith("blob:")) {
        URL.revokeObjectURL(current);
      }

      return localPreviewUrl;
    });
    setIsUploadingAvatar(true);

    try {
      const result = await uploadCurrentUserAvatar(file);

      if (result.avatarUrl) {
        setProfile((current) => (current ? { ...current, avatarUrl: result.avatarUrl } : current));
        setAvatarPreviewUrl((current) => {
          if (current?.startsWith("blob:")) {
            URL.revokeObjectURL(current);
          }

          return result.avatarUrl;
        });
      }

      setNotice(result.persisted ? "Avatar updated." : result.message);
    } catch (caught) {
      setError(caught instanceof Error ? caught.message : "Avatar upload failed.");
    } finally {
      setIsUploadingAvatar(false);

      if (avatarInputRef.current) {
        avatarInputRef.current.value = "";
      }
    }
  }

  if (isLoading) {
    return <ProfileSkeleton />;
  }

  if (!profile) {
    return (
      <div className="ui-page">
        <PageHeader subtitle={error ?? "Sign in to view and edit your profile."} title="Profile" />
        <div>
          <Link className="ui-button ui-button-primary" href="/login?next=%2Fprofile">
            Sign in
          </Link>
        </div>
      </div>
    );
  }

  const avatarUrl = avatarPreviewUrl ?? profile.avatarUrl;
  const steamConnected = Boolean(profile.steamId);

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
            accept="image/*"
            hidden
            onChange={(event) => handleAvatarFile(event.target.files?.[0])}
            ref={avatarInputRef}
            type="file"
          />
        </div>
        <div>
          <h1 className="ui-page-title">{profile.displayName || profile.nickname}</h1>
          <div className="profile-identity-meta">
            {profile.displayName && profile.displayName !== profile.nickname ? (
              <span className="ui-muted">@{profile.nickname}</span>
            ) : null}
            <span className="ui-pill">{roleLabel(profile.role)}</span>
            {isUploadingAvatar ? <span className="ui-muted">Uploading avatar…</span> : null}
          </div>
        </div>
      </header>

      {error ? <p className="ui-alert ui-alert-error" role="alert">{error}</p> : null}
      {notice && !isDirty ? <p className="ui-alert ui-alert-success" role="status">{notice}</p> : null}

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

        {isDirty || isSaving ? (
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
        ) : null}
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
              <button
                className={steamConnected ? "ui-button ui-button-ghost ui-button-sm" : "ui-button ui-button-primary ui-button-sm"}
                disabled={isLinkingSteam}
                onClick={connectSteam}
                type="button"
              >
                {isLinkingSteam ? "Redirecting…" : steamConnected ? "Reconnect" : "Connect Steam"}
              </button>
            </div>
          </li>
          <li>
            <div className="profile-connection">
              <strong>OpenDota</strong>
              <span className="ui-muted">
                {profile.opendotaProfileSyncedAt
                  ? `Account ${profile.opendotaAccountId ?? ""} · synced ${formatDate(profile.opendotaProfileSyncedAt)}`
                  : profile.opendotaAccountId
                    ? `Account ${profile.opendotaAccountId} · waiting for first sync`
                    : "Links automatically once Steam is connected."}
              </span>
            </div>
            <span className={profile.opendotaProfileSyncedAt ? "ui-pill ui-pill-ok" : "ui-pill"}>
              {profile.opendotaProfileSyncedAt ? "Synced" : "Pending"}
            </span>
          </li>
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

function ProfileSkeleton() {
  return (
    <div aria-busy="true" aria-label="Loading profile" className="ui-page profile" role="status">
      <div aria-hidden="true" className="profile-identity">
        <span className="ui-bone profile-bone-avatar" />
        <div className="ui-stack">
          <span className="ui-bone profile-bone-title" />
          <span className="ui-bone profile-bone-pill" />
        </div>
      </div>
      <div aria-hidden="true" className="ui-card">
        <div className="ui-form-grid">
          {["a", "b", "c", "d"].map((key) => (
            <span className="ui-bone profile-bone-field" key={key} />
          ))}
        </div>
      </div>
    </div>
  );
}

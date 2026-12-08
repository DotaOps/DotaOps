"use client";

import { ImageUp, Trash2, X } from "lucide-react";
import { useEffect, useMemo, useRef, useState } from "react";
import type { FormEvent } from "react";

import { TeamLogo } from "@/components/stats/team-logo";
import { readableError } from "@/components/team-management/team-shared";
import {
  deleteTeamBanner,
  deleteTeamLogo,
  updateTeamSettings,
  uploadTeamBanner,
  uploadTeamLogo,
  type TeamSummary
} from "@/lib/team-data";
import {
  TEAM_DESCRIPTION_MAX,
  TEAM_LOGO_TYPES,
  TEAM_NAME_MAX,
  TEAM_SLUG_MAX,
  TEAM_TAG_MAX,
  changedTeamSettings,
  slugify,
  teamBannerFileError,
  teamLogoFileError,
  teamSettingsFrom,
  validateTeamSettings,
  type TeamSettingsErrors,
  type TeamSettingsInput
} from "@/lib/team-settings";

type ImageSlot = "logo" | "banner";
type Busy = ImageSlot | "remove-logo" | "remove-banner" | "save" | null;

/** What differs between the logo and the banner; both use the same signed upload (41). */
const IMAGE_SLOTS = {
  banner: {
    fileError: teamBannerFileError,
    label: "Banner",
    remove: deleteTeamBanner,
    upload: uploadTeamBanner
  },
  logo: {
    fileError: teamLogoFileError,
    label: "Logo",
    remove: deleteTeamLogo,
    upload: uploadTeamLogo
  }
} as const;

/**
 * The owner's side panel for the team's logo, banner, name, tag, slug and description. An image saves as soon as it is
 * picked; the text fields save together. `onChanged` reloads the page's data and says what changed.
 */
export function TeamSettingsPanel({
  onChanged,
  onClose,
  team
}: {
  onChanged: (message: string) => Promise<void>;
  onClose: () => void;
  team: TeamSummary;
}) {
  const [input, setInput] = useState<TeamSettingsInput>(() => teamSettingsFrom(team));
  const [errors, setErrors] = useState<TeamSettingsErrors>({});
  const [error, setError] = useState<string | null>(null);
  const [imageNotice, setImageNotice] = useState<{ slot: ImageSlot; text: string } | null>(null);
  const [busy, setBusy] = useState<Busy>(null);
  const [preview, setPreview] = useState<{ slot: ImageSlot; url: string } | null>(null);
  const fileRef = useRef<HTMLInputElement>(null);
  const bannerFileRef = useRef<HTMLInputElement>(null);
  const patch = useMemo(() => changedTeamSettings(team, input), [input, team]);
  const hasChanges = Object.keys(patch).length > 0;

  useEffect(() => {
    function onKey(event: KeyboardEvent) {
      if (event.key === "Escape" && !busy) onClose();
    }

    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [busy, onClose]);

  useEffect(() => () => {
    if (preview) URL.revokeObjectURL(preview.url);
  }, [preview]);

  function setField(field: keyof TeamSettingsInput, value: string) {
    setInput((current) => ({ ...current, [field]: field === "slug" ? value.toLowerCase().replace(/\s+/g, "-") : value }));
    setErrors((current) => ({ ...current, [field]: undefined }));
  }

  async function pickImage(slot: ImageSlot, file: File | undefined) {
    const input = slot === "logo" ? fileRef.current : bannerFileRef.current;
    if (input) input.value = "";
    if (!file) return;

    const { fileError, label, upload } = IMAGE_SLOTS[slot];
    setError(null);
    setImageNotice(null);
    const problem = fileError(file);

    if (problem) {
      setError(problem);
      return;
    }

    setPreview({ slot, url: URL.createObjectURL(file) });
    setBusy(slot);

    try {
      await upload(team.id, file);
      await onChanged(`Team ${label.toLowerCase()} updated.`);
      setImageNotice({ slot, text: `${label} saved.` });
    } catch (caught) {
      setError(readableError(caught, `The ${label.toLowerCase()} couldn't be uploaded.`));
    } finally {
      setPreview(null);
      setBusy(null);
    }
  }

  async function removeImage(slot: ImageSlot) {
    const { label, remove } = IMAGE_SLOTS[slot];
    setError(null);
    setImageNotice(null);
    setBusy(slot === "logo" ? "remove-logo" : "remove-banner");

    try {
      await remove(team.id);
      await onChanged(`Team ${label.toLowerCase()} removed.`);
      setImageNotice({ slot, text: `${label} removed.` });
    } catch (caught) {
      setError(readableError(caught, `The ${label.toLowerCase()} couldn't be removed.`));
    } finally {
      setBusy(null);
    }
  }

  async function save(event: FormEvent<HTMLFormElement>) {
    event.preventDefault();
    setError(null);
    const found = validateTeamSettings(input);
    setErrors(found);

    if (Object.keys(found).length > 0 || !hasChanges) {
      return;
    }

    setBusy("save");

    try {
      await updateTeamSettings(team.id, patch);
      await onChanged("Team details saved.");
      onClose();
    } catch (caught) {
      setError(readableError(caught, "The team details couldn't be saved."));
    } finally {
      setBusy(null);
    }
  }

  const logoUrl = preview?.slot === "logo" ? preview.url : team.logoUrl;
  const bannerUrl = preview?.slot === "banner" ? preview.url : team.bannerUrl;
  const noticeFor = (slot: ImageSlot) => (imageNotice?.slot === slot ? imageNotice.text : null);
  const slugChanged = input.slug.trim() !== team.slug;

  return (
    <div
      className="mt-backdrop"
      onClick={(event) => event.target === event.currentTarget && !busy && onClose()}
      role="presentation"
    >
      <aside aria-labelledby="mt-settings-title" aria-modal="true" className="mt-panel" role="dialog">
        <header className="mt-panel-head">
          <div>
            <h2 className="ui-section-title" id="mt-settings-title">Team settings</h2>
            <p className="ui-muted">Only you, the owner, can change these.</p>
          </div>
          <button
            aria-label="Close"
            className="ui-button ui-button-quiet mt-panel-close"
            disabled={Boolean(busy)}
            onClick={onClose}
            type="button"
          >
            <X aria-hidden="true" size={18} />
          </button>
        </header>

        {error ? <p className="ui-alert ui-alert-error" role="alert">{error}</p> : null}

        <section aria-labelledby="mt-settings-logo" className="ui-stack">
          <h3 className="ui-label" id="mt-settings-logo">Logo</h3>
          <div className="mt-logo-edit">
            <TeamLogo logoUrl={logoUrl} name={input.name || team.name} size={72} />
            <div className="ui-stack mt-logo-actions">
              <div className="ui-row">
                <button
                  className="ui-button ui-button-ghost ui-button-sm"
                  disabled={Boolean(busy)}
                  onClick={() => fileRef.current?.click()}
                  type="button"
                >
                  <ImageUp aria-hidden="true" size={14} />
                  {busy === "logo" ? "Uploading…" : team.logoUrl ? "Change logo" : "Upload logo"}
                </button>
                {team.logoUrl ? (
                  <button
                    className="ui-button ui-button-quiet ui-button-sm"
                    disabled={Boolean(busy)}
                    onClick={() => void removeImage("logo")}
                    type="button"
                  >
                    <Trash2 aria-hidden="true" size={14} />
                    {busy === "remove-logo" ? "Removing…" : "Remove"}
                  </button>
                ) : null}
              </div>
              <span className="ui-muted mt-sub" role="status">{noticeFor("logo") ?? "PNG, JPEG or WebP, up to 2 MB. Square works best."}</span>
              <input
                accept={TEAM_LOGO_TYPES.join(",")}
                aria-label="Team logo file"
                hidden
                onChange={(event) => void pickImage("logo", event.target.files?.[0])}
                ref={fileRef}
                type="file"
              />
            </div>
          </div>
        </section>

        <section aria-labelledby="mt-settings-banner" className="ui-stack">
          <h3 className="ui-label" id="mt-settings-banner">Banner</h3>
          <div className="ui-stack">
            {bannerUrl ? (
              <div
                aria-label={`${team.name} banner`}
                className="mt-banner-preview"
                role="img"
                style={{ backgroundImage: `url(${bannerUrl})` }}
              />
            ) : null}
            <div className="ui-row">
              <button
                className="ui-button ui-button-ghost ui-button-sm"
                disabled={Boolean(busy)}
                onClick={() => bannerFileRef.current?.click()}
                type="button"
              >
                <ImageUp aria-hidden="true" size={14} />
                {busy === "banner" ? "Uploading…" : team.bannerUrl ? "Change banner" : "Upload banner"}
              </button>
              {team.bannerUrl ? (
                <button
                  className="ui-button ui-button-quiet ui-button-sm"
                  disabled={Boolean(busy)}
                  onClick={() => void removeImage("banner")}
                  type="button"
                >
                  <Trash2 aria-hidden="true" size={14} />
                  {busy === "remove-banner" ? "Removing…" : "Remove"}
                </button>
              ) : null}
            </div>
            <span className="ui-muted mt-sub" role="status">
              {noticeFor("banner") ?? "PNG, JPEG or WebP, up to 5 MB. Wide images work best."}
            </span>
            <input
              accept={TEAM_LOGO_TYPES.join(",")}
              aria-label="Team banner file"
              hidden
              onChange={(event) => void pickImage("banner", event.target.files?.[0])}
              ref={bannerFileRef}
              type="file"
            />
          </div>
        </section>

        <form className="ui-stack" noValidate onSubmit={save}>
          <label className="ui-field">
            <span>Team name</span>
            <input
              aria-invalid={Boolean(errors.name)}
              className="ui-input"
              disabled={Boolean(busy)}
              maxLength={TEAM_NAME_MAX}
              onChange={(event) => setField("name", event.target.value)}
              value={input.name}
            />
            {errors.name ? <span className="mt-field-error">{errors.name}</span> : null}
          </label>

          <div className="mt-form-pair">
            <label className="ui-field">
              <span>Tag</span>
              <input
                aria-invalid={Boolean(errors.tag)}
                className="ui-input"
                disabled={Boolean(busy)}
                maxLength={TEAM_TAG_MAX}
                onChange={(event) => setField("tag", event.target.value)}
                placeholder="Optional"
                value={input.tag}
              />
              {errors.tag ? <span className="mt-field-error">{errors.tag}</span> : null}
            </label>
            <label className="ui-field">
              <span>Slug</span>
              <input
                aria-describedby="mt-settings-slug-help"
                aria-invalid={Boolean(errors.slug)}
                className="ui-input"
                disabled={Boolean(busy)}
                maxLength={TEAM_SLUG_MAX}
                onChange={(event) => setField("slug", event.target.value)}
                spellCheck={false}
                value={input.slug}
              />
              {errors.slug ? <span className="mt-field-error">{errors.slug}</span> : null}
            </label>
          </div>
          <p className="ui-muted mt-sub" id="mt-settings-slug-help">
            The slug is the team&apos;s name in links, in lowercase with hyphens.
            {slugChanged ? " Links with the old slug stop working." : null}
            {input.name.trim() && slugify(input.name) && slugify(input.name) !== input.slug.trim() ? (
              <>
                {" "}
                <button className="mt-inline-button" onClick={() => setField("slug", slugify(input.name))} type="button">
                  Use {slugify(input.name)}
                </button>
              </>
            ) : null}
          </p>

          <label className="ui-field">
            <span>Description</span>
            <textarea
              aria-invalid={Boolean(errors.description)}
              className="ui-input mt-settings-textarea"
              disabled={Boolean(busy)}
              maxLength={TEAM_DESCRIPTION_MAX}
              onChange={(event) => setField("description", event.target.value)}
              placeholder="Optional: who you are, where you play, what you're looking for."
              value={input.description}
            />
            <span className="ui-muted mt-sub mt-counter">
              {input.description.trim().length} / {TEAM_DESCRIPTION_MAX}
            </span>
            {errors.description ? <span className="mt-field-error">{errors.description}</span> : null}
          </label>

          <div className="ui-row">
            <button className="ui-button ui-button-primary" disabled={Boolean(busy) || !hasChanges} type="submit">
              {busy === "save" ? "Saving…" : "Save changes"}
            </button>
            <button className="ui-button ui-button-quiet" disabled={Boolean(busy)} onClick={onClose} type="button">
              Cancel
            </button>
          </div>
        </form>
      </aside>
    </div>
  );
}

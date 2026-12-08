/** The fields a team owner edits on My team, as typed in the form. */
export interface TeamSettingsInput {
  description: string;
  name: string;
  slug: string;
  tag: string;
}

/** The team as it is now; the form starts from these values. */
export interface TeamSettingsSource {
  description: string | null;
  name: string;
  slug: string;
  tag: string | null;
}

export type TeamSettingsErrors = Partial<Record<keyof TeamSettingsInput, string>>;

/** Only the changed fields, ready for `PATCH /teams/{id}`; a blank tag or description is `null`, which clears it. */
export type TeamSettingsPatch = Partial<{ description: string | null; name: string; slug: string; tag: string | null }>;

export const TEAM_NAME_MIN = 2;
export const TEAM_NAME_MAX = 80;
export const TEAM_TAG_MAX = 16;
export const TEAM_SLUG_MAX = 80;
export const TEAM_DESCRIPTION_MAX = 500;
export const TEAM_LOGO_MAX_BYTES = 2 * 1024 * 1024;
export const TEAM_BANNER_MAX_BYTES = 5 * 1024 * 1024;
export const TEAM_LOGO_TYPES = ["image/png", "image/jpeg", "image/webp"] as const;

const SLUG_PATTERN = /^[a-z0-9]+(?:-[a-z0-9]+)*$/;

export function teamSettingsFrom(team: TeamSettingsSource): TeamSettingsInput {
  return {
    description: team.description ?? "",
    name: team.name,
    slug: team.slug,
    tag: team.tag ?? ""
  };
}

/** A slug from free text: lowercase letters and digits joined by single hyphens. */
export function slugify(value: string) {
  return value
    .normalize("NFKD")
    .replace(/[̀-ͯ]/g, "")
    .toLowerCase()
    .replace(/[^a-z0-9]+/g, "-")
    .replace(/^-+|-+$/g, "")
    .slice(0, TEAM_SLUG_MAX)
    .replace(/-+$/g, "");
}

export function validateTeamSettings(input: TeamSettingsInput): TeamSettingsErrors {
  const errors: TeamSettingsErrors = {};
  const name = input.name.trim();
  const slug = input.slug.trim();

  if (name.length < TEAM_NAME_MIN || name.length > TEAM_NAME_MAX) {
    errors.name = `The team name needs ${TEAM_NAME_MIN} to ${TEAM_NAME_MAX} characters.`;
  }

  if (input.tag.trim().length > TEAM_TAG_MAX) {
    errors.tag = `The tag can have at most ${TEAM_TAG_MAX} characters.`;
  }

  if (!slug) {
    errors.slug = "The team needs a slug.";
  } else if (slug.length > TEAM_SLUG_MAX) {
    errors.slug = `The slug can have at most ${TEAM_SLUG_MAX} characters.`;
  } else if (!SLUG_PATTERN.test(slug)) {
    errors.slug = "Use lowercase letters and digits, with single hyphens between words (like team-spirit).";
  }

  if (input.description.trim().length > TEAM_DESCRIPTION_MAX) {
    errors.description = `The description can have at most ${TEAM_DESCRIPTION_MAX} characters.`;
  }

  return errors;
}

export function changedTeamSettings(team: TeamSettingsSource, input: TeamSettingsInput): TeamSettingsPatch {
  const patch: TeamSettingsPatch = {};
  const name = input.name.trim();
  const slug = input.slug.trim();
  const tag = input.tag.trim() || null;
  const description = input.description.trim() || null;

  if (name !== team.name) patch.name = name;
  if (slug !== team.slug) patch.slug = slug;
  if (tag !== (team.tag?.trim() || null)) patch.tag = tag;
  if (description !== (team.description?.trim() || null)) patch.description = description;

  return patch;
}

/** Why a picked logo file can't be uploaded, or `null` when it can. */
export function teamLogoFileError(file: { size: number; type: string }) {
  if (!(TEAM_LOGO_TYPES as readonly string[]).includes(file.type)) {
    return "The logo must be a PNG, JPEG or WebP image.";
  }

  if (file.size > TEAM_LOGO_MAX_BYTES) {
    return "The logo must be 2 MB or smaller.";
  }

  return null;
}

export function teamBannerFileError(file: { size: number; type: string }) {
  if (!(TEAM_LOGO_TYPES as readonly string[]).includes(file.type)) {
    return "The banner must be a PNG, JPEG or WebP image.";
  }

  if (file.size > TEAM_BANNER_MAX_BYTES) {
    return "The banner must be 5 MB or smaller.";
  }

  return null;
}

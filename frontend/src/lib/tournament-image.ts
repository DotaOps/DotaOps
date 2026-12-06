/** Tournament photo limits; the backend checks them again. */
export const TOURNAMENT_IMAGE_TYPES = ["image/png", "image/jpeg", "image/webp"] as const;
export const TOURNAMENT_IMAGE_MAX_BYTES = 5 * 1024 * 1024;

/** Why a file can't be the tournament photo, or null when it can. */
export function tournamentImageProblem(file: Pick<File, "size" | "type">): string | null {
  if (!(TOURNAMENT_IMAGE_TYPES as readonly string[]).includes(file.type)) {
    return "Use a PNG, JPEG or WebP image.";
  }

  if (file.size > TOURNAMENT_IMAGE_MAX_BYTES) {
    return "The image must be 5 MB or smaller.";
  }

  return null;
}

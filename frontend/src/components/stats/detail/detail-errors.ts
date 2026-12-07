import { ApiRequestError } from "@/lib/api";
import type { DetailKind } from "@/lib/public-detail-scope";

/**
 * Whether a failed request means the hero, player or team has no public page: the API answers 404 for anything not
 * public or unknown (it does not tell them apart), and 400 for a key that cannot be one.
 */
export function isDetailNotFound(error: unknown) {
  return error instanceof ApiRequestError && (error.status === 404 || error.status === 400);
}

const SUBJECTS: Record<DetailKind, string> = {
  hero: "The hero's stats",
  player: "The player's stats",
  team: "The team's stats"
};

function failureMessage(subject: string, error: unknown) {
  if (!(error instanceof ApiRequestError)) {
    return `${subject} couldn't be loaded. Check your connection and try again.`;
  }

  if (error.status === 429) {
    return "Too many requests from your address right now. Wait a minute, then try again.";
  }

  if (error.status >= 500) {
    return `${subject} are unavailable right now. Try again in a moment.`;
  }

  return `${subject} couldn't be loaded. Try again in a moment.`;
}

/** The sentence a detail page shows for a failed request. Never a stack trace or a raw payload. */
export function detailErrorMessage(kind: DetailKind) {
  return (error: unknown) => failureMessage(SUBJECTS[kind], error);
}

export function detailGamesErrorMessage(error: unknown) {
  // "are unavailable" reads right for the plural subject.
  return failureMessage("The games", error);
}

export function detailFiltersErrorMessage(error: unknown) {
  return failureMessage("The tournament and patch lists", error);
}

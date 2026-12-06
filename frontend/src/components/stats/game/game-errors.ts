import { ApiRequestError } from "@/lib/api";

/** Whether a failed request means the game is missing or not public (the API does not tell them apart). */
export function isGameNotFound(error: unknown) {
  // 400 is an id that is not a Dota match id: no such game either.
  return error instanceof ApiRequestError && (error.status === 404 || error.status === 400);
}

/** The sentence the game page shows for a failed request. Never a stack trace or a raw payload. */
export function gameErrorMessage(error: unknown) {
  if (!(error instanceof ApiRequestError)) {
    return "The game couldn't be loaded. Check your connection and try again.";
  }

  if (error.status === 429) {
    return "Too many requests from your address right now. Wait a minute, then try again.";
  }

  if (error.status >= 500) {
    return "The game is unavailable right now. Try again in a moment.";
  }

  return "The game couldn't be loaded. Try again in a moment.";
}

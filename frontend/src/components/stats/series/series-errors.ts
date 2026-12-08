import { ApiRequestError } from "@/lib/api";

/** Whether a failed request means the series is missing or not public (the API does not tell them apart). */
export function isSeriesNotFound(error: unknown) {
  // 400 is an id that is not a UUID: no such series either.
  return error instanceof ApiRequestError && (error.status === 404 || error.status === 400);
}

/** The sentence the series page shows for a failed request. Never a stack trace or a raw payload. */
export function seriesErrorMessage(error: unknown) {
  if (error instanceof ApiRequestError && error.status === 429) {
    return "Too many requests from your address right now. Wait a minute, then try again.";
  }

  if (error instanceof ApiRequestError && error.status >= 500) {
    return "The series is unavailable right now. Try again in a moment.";
  }

  return "The series couldn't be loaded. Check your connection and try again.";
}

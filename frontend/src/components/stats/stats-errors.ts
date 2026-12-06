import { ApiRequestError } from "@/lib/api";

const GENERIC_BACKEND_MESSAGE = "Backend request failed.";

/** The sentence /stats shows for a failed request. Never a stack trace or a raw payload. */
export function statsErrorMessage(error: unknown) {
  if (!(error instanceof ApiRequestError)) {
    return "The stats couldn't be loaded. Check your connection and try again.";
  }

  if (error.status === 429) {
    return "Too many requests from your address right now. Wait a minute, then try again.";
  }

  if (error.status === 400) {
    const detail =
      error.errors.find((fieldError) => fieldError.message)?.message ??
      (error.message && error.message !== GENERIC_BACKEND_MESSAGE ? error.message : null);

    return detail
      ? `These filters can't be used: ${detail}`
      : "These filters can't be used. Reset the filters and try again.";
  }

  if (error.status >= 500) {
    return "The stats are unavailable right now. Try again in a moment.";
  }

  return "The stats couldn't be loaded. Try again in a moment.";
}

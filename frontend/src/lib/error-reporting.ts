/**
 * Frontend error reporting (46. Uvedi observability, health, metrics in SLO): uncaught errors and unhandled promise
 * rejections go to the backend's POST /api/client-errors, which logs them without secrets and counts them for the
 * frontend error alert. Only the page path is sent, never its query string, and every text is cleaned here before it
 * leaves the browser; the backend cleans it again. At most ten distinct errors are sent per page load.
 */

export type ClientErrorKind = "error" | "unhandledrejection";

export interface ClientErrorReport {
  kind: ClientErrorKind;
  message: string;
  path: string | null;
  release: string | null;
  stack: string | null;
}

export const MAX_REPORTS_PER_PAGE = 10;
const MAX_MESSAGE = 2000;
const MAX_STACK = 16000;
const MAX_PATH = 1000;
const RELEASE = /^[A-Za-z0-9._-]{1,64}$/;

const SECRETS: Array<[RegExp, string]> = [
  [/\b(Bearer)\s+[\w.~+/=-]{8,}/gi, "$1 [REDACTED]"],
  [/\beyJ[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]{5,}\.[A-Za-z0-9_-]{5,}/g, "[REDACTED]"],
  [/((?:access_|refresh_)?token|password|secret|code|key)=[^&\s"',;)]+/gi, "$1=[REDACTED]"],
  // Bounded parts keep the search linear on long texts without an address.
  [/[\w.%+-]{1,64}@[\w-]{1,63}(?:\.[\w-]{1,63}){1,8}/g, "[REDACTED_EMAIL]"]
];
const WHITESPACE = /\s/;

/** Errors the page cannot do anything about: other origins' scripts without details, and browser extensions. */
const IGNORED_MESSAGES = new Set(["Script error.", "Script error", "ResizeObserver loop limit exceeded"]);
const EXTENSION_FRAME = /(?:chrome|moz|safari(?:-web)?)-extension:\/\//;

/**
 * Cuts the query string and fragment from every URL and path: a "?" or "#" after a "/" in the same word goes, with
 * the rest of the word. A word ends at white space, ")" or a quote, so a stack frame keeps its closing parenthesis. A
 * "?" or "#" with no "/" before it in its word, as in an ordinary question, stays. One pass, so long texts stay cheap.
 */
function stripUrlQueries(text: string): string {
  let result = "";
  let pathInWord = false;
  let skipping = false;
  for (const char of text) {
    const endsWord = WHITESPACE.test(char) || char === ")" || char === "'" || char === '"';
    if (skipping && !endsWord) {
      continue;
    }
    skipping = false;
    if (endsWord) {
      pathInWord = false;
    } else if (char === "?" || char === "#") {
      if (pathInWord) {
        skipping = true;
        continue;
      }
    } else if (char === "/") {
      pathInWord = true;
    }
    result += char;
  }
  return result;
}

export function cleanText(text: string, maxLength: number): string {
  let cleaned = stripUrlQueries(text.trim());
  for (const [pattern, replacement] of SECRETS) {
    cleaned = cleaned.replace(pattern, replacement);
  }
  return cleaned.length > maxLength ? `${cleaned.slice(0, maxLength - 1)}…` : cleaned;
}

/** The message and stack of whatever was thrown or rejected. */
export function describeThrown(value: unknown): { message: string; stack: string | null } {
  if (value instanceof Error) {
    const name = value.name && value.name !== "Error" ? `${value.name}: ` : "";
    return { message: `${name}${value.message || "Error without a message"}`, stack: value.stack ?? null };
  }
  if (typeof value === "string") {
    return { message: value, stack: null };
  }
  if (value && typeof value === "object" && "message" in value && typeof value.message === "string") {
    return { message: value.message, stack: null };
  }
  return { message: value === undefined ? "Rejected without a reason" : `Non-error value: ${typeof value}`, stack: null };
}

export function buildReport(
  kind: ClientErrorKind,
  thrown: unknown,
  pathname: string | null,
  release: string | null | undefined
): ClientErrorReport | null {
  const { message, stack } = describeThrown(thrown);
  if (!message.trim() || IGNORED_MESSAGES.has(message.trim())) {
    return null;
  }
  if (stack && EXTENSION_FRAME.test(stack.split("\n").slice(0, 3).join("\n"))) {
    return null;
  }
  return {
    kind,
    message: cleanText(message, MAX_MESSAGE),
    path: pathname ? cleanText(pathname, MAX_PATH) : null,
    release: release && RELEASE.test(release) ? release : null,
    stack: stack ? cleanText(stack, MAX_STACK) : null
  };
}

/**
 * Wraps {@code send} so the same error is sent once and a page sends at most {@code max} reports, whatever loops or
 * retries throw.
 */
export function createErrorReporter(send: (report: ClientErrorReport) => void, max = MAX_REPORTS_PER_PAGE) {
  const seen = new Set<string>();
  return (report: ClientErrorReport | null): boolean => {
    if (!report || seen.size >= max) {
      return false;
    }
    const firstFrame = report.stack?.split("\n").find((line) => line.trim().startsWith("at ")) ?? "";
    const key = `${report.kind}|${report.message}|${firstFrame.trim()}`;
    if (seen.has(key)) {
      return false;
    }
    seen.add(key);
    send(report);
    return true;
  };
}

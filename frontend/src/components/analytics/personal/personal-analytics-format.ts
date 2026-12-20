import { ApiRequestError } from "@/lib/api";
import type { PersonalAnalyticsState, PersonalGameContext, PersonalGameSide } from "@/lib/personal-analytics-data";

/** Shown wherever a value is missing. A missing value is never printed as 0. */
export const NO_VALUE = "—";

export function formatCount(value: number | null) {
  return value === null ? NO_VALUE : value.toLocaleString("en-US");
}

export function formatDecimal(value: number | null, digits = 2) {
  return value === null ? NO_VALUE : value.toFixed(digits);
}

export function formatWhole(value: number | null) {
  return value === null ? NO_VALUE : Math.round(value).toLocaleString("en-US");
}

/** Rates arrive as percentages (59.52). */
export function formatRate(value: number | null) {
  return value === null ? NO_VALUE : `${value.toFixed(1)}%`;
}

export function formatRecord(wins: number | null, losses: number | null) {
  return wins === null || losses === null ? NO_VALUE : `${wins}–${losses}`;
}

export function formatPlayedAt(value: string | null, includeYear = false) {
  if (!value) {
    return "Played time unknown";
  }

  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime())
    ? "Played time unknown"
    : new Intl.DateTimeFormat("en", {
        day: "numeric", hour: "2-digit", minute: "2-digit", month: "short", year: includeYear ? "numeric" : undefined
      }).format(parsed);
}

export function formatDuration(seconds: number | null) {
  if (seconds === null || seconds <= 0) {
    return NO_VALUE;
  }

  return `${Math.floor(seconds / 60)}:${String(Math.round(seconds % 60)).padStart(2, "0")}`;
}

/** Signed change; `null` when either side is missing. */
export function formatChange(current: number | null, previous: number | null, digits: number, unit = "") {
  if (current === null || previous === null) {
    return NO_VALUE;
  }

  const change = current - previous;
  const rounded = Number(change.toFixed(digits));
  let sign = "±";
  if (rounded > 0) sign = "+";
  if (rounded < 0) sign = "−";

  return `${sign}${Math.abs(rounded).toFixed(digits)}${unit}`;
}

export const contextLabel: Record<PersonalGameContext, string> = {
  application: "Tournament",
  standalone: "Own import"
};

export const sideLabel: Record<PersonalGameSide, string> = {
  DIRE: "Dire",
  RADIANT: "Radiant"
};

export const stateLabel: Record<PersonalAnalyticsState, string> = {
  EMPTY: "No data",
  INSUFFICIENT_DATA: "Small sample",
  OK: "Complete",
  PARTIAL: "Partial"
};

export const statePill: Record<PersonalAnalyticsState, string> = {
  EMPTY: "ui-pill",
  INSUFFICIENT_DATA: "ui-pill ui-pill-warn",
  OK: "ui-pill ui-pill-ok",
  PARTIAL: "ui-pill ui-pill-warn"
};

/** A plain sentence for a failed personal analytics request; backend and provider text is not shown. */
export function personalAnalyticsErrorMessage(error: unknown) {
  if (error instanceof ApiRequestError) {
    switch (error.status) {
      case 400:
        return "These filters can't be used. Check that the start date is before the end date.";
      case 401:
        return "Your session expired. Sign in again.";
      case 403:
        return "Personal analytics are only available to player accounts.";
      default:
        return "This couldn't be loaded. Try again in a moment.";
    }
  }

  return "This couldn't be loaded. Try again in a moment.";
}

import { useSyncExternalStore } from "react";

import { ApiRequestError, type ApiFieldError } from "@/lib/api";
import type {
  OrganizerTournament,
  OrganizerTournamentFormat,
  OrganizerTournamentPayload,
  OrganizerTournamentStatus
} from "@/lib/organizer-tournament-data";
import { acceptsRegistrationChanges, formatTournamentFormat, isTournamentFull } from "@/lib/tournament-phase";

/** Keep the native keyboard editor when the browser cannot open the date picker programmatically. */
export function openDateTimePicker(event: { currentTarget: HTMLInputElement }) {
  const input = event.currentTarget;
  try {
    input.showPicker?.();
  } catch {
    input.focus();
  }
}

export type DetailTab = "registrations" | "bracket" | "matches" | "analytics" | "settings";

export interface TournamentFormState {
  allowSubstitutes: boolean;
  bestOf: string;
  checkInClosesAt: string;
  checkInEnabled: boolean;
  checkInOpensAt: string;
  description: string;
  endsAt: string;
  format: OrganizerTournamentFormat;
  maxTeams: string;
  minTeams: string;
  prizePool: string;
  registrationClosesAt: string;
  registrationOpensAt: string;
  rules: string;
  slug: string;
  startsAt: string;
  teamSize: string;
  timezone: string;
  title: string;
}

export const formatOptions: Array<{ label: string; value: OrganizerTournamentFormat }> = [
  { label: "Single elimination", value: "single_elimination" },
  { label: formatTournamentFormat("best_of_three_playoff"), value: "best_of_three_playoff" },
  { label: "Round robin", value: "round_robin" },
  { label: "Groups + playoff", value: "groups_playoff" }
];

export function formatLabel(format: string) {
  return formatOptions.find((option) => option.value === format)?.label ?? statusLabel(format);
}

export function statusLabel(status: string) {
  const text = status.replace(/[-_]/g, " ");
  return text.charAt(0).toUpperCase() + text.slice(1);
}

const statusPillClass: Record<OrganizerTournamentStatus, string> = {
  archived: "ui-pill",
  draft: "ui-pill",
  finished: "ui-pill",
  live: "ui-pill ui-pill-accent",
  published: "ui-pill ui-pill-ok",
  registration: "ui-pill ui-pill-ok"
};

export function tournamentStatusPill(tournament: OrganizerTournament) {
  if (acceptsRegistrationChanges(tournament.status) && isTournamentFull(tournament)) return "ui-pill";
  return statusPillClass[tournament.status] ?? "ui-pill";
}

export function tournamentStatusText(tournament: OrganizerTournament) {
  if (!acceptsRegistrationChanges(tournament.status)) return statusLabel(tournament.status);
  return isTournamentFull(tournament) ? "Full" : "Open";
}

/** Drafts, and open tournaments that aren't public yet, can be published. */
export function canPublish(tournament: Pick<OrganizerTournament, "publicVisible" | "status">) {
  return (
    tournament.status === "draft" ||
    ((tournament.status === "registration" || tournament.status === "published") && !tournament.publicVisible)
  );
}

export function canArchive(status: OrganizerTournamentStatus) {
  return status !== "archived";
}

export function isActiveStatus(status: OrganizerTournamentStatus) {
  return status !== "finished" && status !== "archived";
}

/** Detail tab from the URL; old values from bookmarks and dashboard links map onto the new tabs. */
export function tabFromParam(value?: string | null): DetailTab | null {
  switch (value) {
    case "registrations":
    case "overview":
    case "match-controls":
      return "registrations";
    case "bracket":
    case "groups":
      return "bracket";
    case "matches":
    case "import":
      return "matches";
    case "settings":
    case "staff":
      return "settings";
    case "analytics":
      return "analytics";
    default:
      return null;
  }
}

export function organizerHref(tournament: Pick<OrganizerTournament, "id" | "slug">, tab: DetailTab) {
  return `/organizator?tournamentId=${encodeURIComponent(tournament.id)}&slug=${encodeURIComponent(tournament.slug)}&view=${tab}`;
}

const subscribeToTimeZone = () => () => undefined;
const getBrowserTimeZone = () => Intl.DateTimeFormat().resolvedOptions().timeZone;
const getServerTimeZone = () => "UTC";

export function useOrganizerTimeZone() {
  return useSyncExternalStore(subscribeToTimeZone, getBrowserTimeZone, getServerTimeZone);
}

export function formatWhen(value: string | null, timeZone?: string) {
  if (!value) {
    return null;
  }

  return new Intl.DateTimeFormat("en", {
    day: "numeric",
    hour: "2-digit",
    minute: "2-digit",
    month: "short",
    timeZone
  }).format(new Date(value));
}

export function toLocalInput(value: string | null) {
  if (!value) {
    return "";
  }

  const date = new Date(value);

  if (Number.isNaN(date.getTime())) {
    return "";
  }

  return new Date(date.getTime() - date.getTimezoneOffset() * 60_000).toISOString().slice(0, 16);
}

export function fromLocalInput(value: string) {
  return value ? new Date(value).toISOString() : null;
}

function addDays(value: Date, days: number) {
  const result = new Date(value);
  result.setDate(result.getDate() + days);
  return result;
}

export function emptyForm(now = new Date()): TournamentFormState {
  const startsAt = addDays(now, 7);
  startsAt.setHours(18, 0, 0, 0);

  return {
    allowSubstitutes: true,
    bestOf: "3",
    checkInClosesAt: "",
    checkInEnabled: false,
    checkInOpensAt: "",
    description: "",
    endsAt: "",
    format: "single_elimination",
    maxTeams: "8",
    minTeams: "2",
    prizePool: "",
    registrationClosesAt: toLocalInput(addDays(startsAt, -1).toISOString()),
    registrationOpensAt: toLocalInput(now.toISOString()),
    rules: "",
    slug: "",
    startsAt: toLocalInput(startsAt.toISOString()),
    teamSize: "5",
    timezone: "UTC",
    title: ""
  };
}

export function formFromTournament(tournament: OrganizerTournament): TournamentFormState {
  return {
    allowSubstitutes: tournament.settings.allowSubstitutes,
    bestOf: String(tournament.settings.bestOf),
    checkInClosesAt: toLocalInput(tournament.checkInClosesAt),
    checkInEnabled: tournament.settings.checkInEnabled,
    checkInOpensAt: toLocalInput(tournament.checkInOpensAt),
    description: tournament.description ?? "",
    endsAt: toLocalInput(tournament.endsAt),
    format: tournament.format,
    maxTeams: String(tournament.maxTeams),
    minTeams: String(Math.max(tournament.format === "groups_playoff" ? 4 : 2, tournament.settings.minTeams)),
    prizePool: tournament.prizePool ?? "",
    registrationClosesAt: toLocalInput(tournament.registrationClosesAt),
    registrationOpensAt: toLocalInput(tournament.registrationOpensAt),
    rules: tournament.rules ?? "",
    slug: tournament.slug,
    startsAt: toLocalInput(tournament.startsAt),
    teamSize: String(tournament.settings.teamSize),
    timezone: tournament.timezone,
    title: tournament.title
  };
}

function nullableText(value: string) {
  const trimmed = value.trim();
  return trimmed ? trimmed : null;
}

function optionalNumber(value: string) {
  if (!value.trim()) {
    return undefined;
  }

  const parsed = Number(value);
  return Number.isFinite(parsed) ? parsed : undefined;
}

export function payloadFromForm(form: TournamentFormState): OrganizerTournamentPayload {
  const maxTeams = optionalNumber(form.maxTeams) ?? 8;

  return {
    checkInClosesAt: form.checkInEnabled ? fromLocalInput(form.checkInClosesAt) : null,
    checkInOpensAt: form.checkInEnabled ? fromLocalInput(form.checkInOpensAt) : null,
    description: nullableText(form.description),
    endsAt: fromLocalInput(form.endsAt),
    format: form.format,
    maxTeams,
    prizePool: nullableText(form.prizePool),
    registrationClosesAt: fromLocalInput(form.registrationClosesAt),
    registrationOpensAt: fromLocalInput(form.registrationOpensAt),
    rules: nullableText(form.rules),
    settings: {
      allowSubstitutes: form.allowSubstitutes,
      bestOf: optionalNumber(form.bestOf) ?? 3,
      checkInEnabled: form.checkInEnabled,
      format: form.format,
      maxTeams,
      minTeams: optionalNumber(form.minTeams) ?? 2,
      teamSize: optionalNumber(form.teamSize) ?? 5
    },
    slug: nullableText(form.slug),
    startsAt: fromLocalInput(form.startsAt),
    timezone: nullableText(form.timezone),
    title: form.title.trim()
  };
}

export interface ApiProblem {
  fieldErrors: ApiFieldError[];
  message: string;
}

export function apiProblem(error: unknown, fallback: string): ApiProblem {
  if (error instanceof ApiRequestError) {
    const message =
      error.status === 401
        ? "Your session expired. Sign in again."
        : error.status === 403
          ? "You don't have permission to do that for this tournament."
          : error.status === 404
            ? "That record no longer exists."
            : error.message || fallback;

    return { fieldErrors: error.errors, message };
  }

  return { fieldErrors: [], message: error instanceof Error && error.message ? error.message : fallback };
}

export function fieldError(errors: ApiFieldError[], field: string) {
  return errors.find((error) => error.field === field || error.field?.endsWith(`.${field}`))?.message ?? null;
}

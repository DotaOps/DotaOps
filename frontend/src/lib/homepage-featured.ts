import type { Tournament } from "@/lib/types";

import {
  formatTournamentFormat,
  hasAnnouncedPrize,
  tournamentPhase,
  tournamentPhaseLabel,
  type TournamentPhase
} from "./tournament-phase.ts";

/**
 * The home page's featured tournament cards: the words and numbers each card shows. Pure, so it is unit-tested
 * directly; the page only lays the cards out.
 */

export interface FeaturedTournamentStat {
  label: string;
  value: string;
}

export interface FeaturedTournamentCard {
  description: string | null;
  formatLabel: string;
  href: string;
  id: string;
  imageUrl: string | null;
  phase: TournamentPhase;
  stats: FeaturedTournamentStat[];
  statusLabel: string;
  title: string;
}

const MONTHS = ["Jan", "Feb", "Mar", "Apr", "May", "Jun", "Jul", "Aug", "Sep", "Oct", "Nov", "Dec"];

function parseDate(value: string | null | undefined) {
  if (!value) {
    return null;
  }

  const date = new Date(value);

  return Number.isNaN(date.getTime()) ? null : date;
}

/**
 * The days a tournament runs, in UTC and the app's "Aug 13, 2026" style: "Aug 13–23, 2026" in one month,
 * "Aug 28 – Sep 2, 2026" across months and "Dec 28, 2026 – Jan 3, 2027" across years.
 */
export function featuredDateRange(startsAt: string | null | undefined, endsAt: string | null | undefined) {
  const start = parseDate(startsAt);

  if (!start) {
    return "Dates TBD";
  }

  const startMonth = MONTHS[start.getUTCMonth()];
  const startDay = start.getUTCDate();
  const startYear = start.getUTCFullYear();
  const end = parseDate(endsAt);

  if (!end || end.getTime() <= start.getTime()) {
    return `${startMonth} ${startDay}, ${startYear}`;
  }

  const endMonth = MONTHS[end.getUTCMonth()];
  const endDay = end.getUTCDate();
  const endYear = end.getUTCFullYear();

  if (startYear !== endYear) {
    return `${startMonth} ${startDay}, ${startYear} – ${endMonth} ${endDay}, ${endYear}`;
  }

  if (start.getUTCMonth() !== end.getUTCMonth()) {
    return `${startMonth} ${startDay} – ${endMonth} ${endDay}, ${endYear}`;
  }

  return startDay === endDay
    ? `${startMonth} ${startDay}, ${startYear}`
    : `${startMonth} ${startDay}–${endDay}, ${startYear}`;
}

function teams(count: number) {
  return count === 1 ? "1 team" : `${count} teams`;
}

/**
 * Teams in the tournament: the count that played once it is live or finished ("16 teams"), the filled places while it
 * is still open or upcoming ("10/16 teams").
 */
export function featuredTeamsLabel(tournament: Pick<Tournament, "registrationsCount" | "status" | "teamsCount">) {
  const registered = Math.max(0, tournament.registrationsCount);
  const places = Math.max(0, tournament.teamsCount);
  const phase = tournamentPhase(tournament as Tournament);

  if (places === 0) {
    return registered > 0 ? `${registered} registered` : "No teams yet";
  }

  if (phase === "live" || phase === "finished") {
    return teams(registered > 0 ? registered : places);
  }

  return registered >= places ? teams(places) : `${registered}/${places} teams`;
}

/** The status chip: the tournament list's label, with "Registration open" spelled out for visitors. */
export function featuredStatusLabel(tournament: Tournament, now: number) {
  return tournamentPhase(tournament) === "registration" ? "Registration open" : tournamentPhaseLabel(tournament, now);
}

function statusPriority(status: Tournament["status"]) {
  switch (status) {
    case "live":
      return 0;
    case "registration":
      return 1;
    case "published":
      return 2;
    case "finished":
      return 3;
    default:
      return 4;
  }
}

function startTime(value: string | null | undefined) {
  const parsed = value ? Date.parse(value) : Number.NaN;

  return Number.isFinite(parsed) ? parsed : null;
}

/**
 * The home page's order: live, open, upcoming, then finished tournaments. Within a status the soonest start comes
 * first, except for finished ones, where the latest comes first; tournaments without a start date come last.
 */
export function sortTournamentsForLanding(tournaments: Tournament[]) {
  return [...tournaments].sort((left, right) => {
    const priorityDiff = statusPriority(left.status) - statusPriority(right.status);

    if (priorityDiff !== 0) {
      return priorityDiff;
    }

    const leftStart = startTime(left.startsAt);
    const rightStart = startTime(right.startsAt);

    if (leftStart !== rightStart) {
      if (leftStart === null) {
        return 1;
      }

      if (rightStart === null) {
        return -1;
      }

      return left.status === "finished" ? rightStart - leftStart : leftStart - rightStart;
    }

    return `${left.title}-${left.id}`.localeCompare(`${right.title}-${right.id}`);
  });
}

export function featuredTournamentCard(tournament: Tournament, now: number): FeaturedTournamentCard {
  const description = tournament.description?.trim() ?? "";
  const stats: FeaturedTournamentStat[] = [
    { label: "Dates", value: featuredDateRange(tournament.startsAt, tournament.endsAt) },
    { label: "Teams", value: featuredTeamsLabel(tournament) }
  ];

  if (hasAnnouncedPrize(tournament.prizePool ?? "")) {
    stats.push({ label: "Prize pool", value: tournament.prizePool.trim() });
  }

  return {
    description: description || null,
    formatLabel: formatTournamentFormat(tournament.format),
    href: `/turnirji/${encodeURIComponent(tournament.slug)}`,
    id: tournament.id,
    imageUrl: tournament.imageUrl?.trim() || null,
    phase: tournamentPhase(tournament),
    stats,
    statusLabel: featuredStatusLabel(tournament, now),
    title: tournament.title
  };
}

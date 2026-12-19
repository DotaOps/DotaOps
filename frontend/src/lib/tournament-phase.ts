import type { Tournament } from "@/lib/types";

export type TournamentFilter = "all" | "registration" | "upcoming" | "live" | "finished";
export type TournamentPhase = Exclude<TournamentFilter, "all">;

export function tournamentReferenceTime() {
  return Date.now();
}

export function acceptsRegistrationChanges(status: string) {
  return status === "registration" || status === "published";
}

type TournamentCapacity = { registrationsCount: number } & ({ maxTeams: number } | { teamsCount: number });

export function isTournamentFull(tournament: TournamentCapacity) {
  const capacity = "maxTeams" in tournament ? tournament.maxTeams : tournament.teamsCount;
  return capacity > 0 && tournament.registrationsCount >= capacity;
}

export function isTournamentWindowOpen(
  now: number,
  opensAt?: string | null,
  closesAt?: string | null
) {
  return (!opensAt || Date.parse(opensAt) <= now) && (!closesAt || Date.parse(closesAt) >= now);
}

export function organizerCheckInPhase(
  now: number,
  tournament: {
    status: string;
    settings: { checkInEnabled: boolean };
    checkInOpensAt: string | null;
    checkInClosesAt: string | null;
  }
) {
  const { status, settings, checkInOpensAt, checkInClosesAt } = tournament;
  if (!settings.checkInEnabled || !acceptsRegistrationChanges(status)) return "inactive";
  if (isTournamentWindowOpen(now, checkInOpensAt, checkInClosesAt)) return "open";
  return checkInClosesAt && Date.parse(checkInClosesAt) < now ? "closed" : "upcoming";
}

/**
 * A full tournament leaves the Open filter until an approved slot is released.
 * Only the backend can advance a tournament to live or finished.
 */
export function tournamentPhase(tournament: Pick<Tournament, "status" | "teamsCount" | "registrationsCount">): TournamentPhase {
  switch (tournament.status) {
    case "live":
      return "live";
    case "finished":
    case "archived":
      return "finished";
    case "registration":
      return isTournamentFull(tournament) ? "upcoming" : "registration";
    case "draft":
    case "published":
      return "upcoming";
  }
}

export function isPastStart(tournament: Tournament, now: number) {
  const startsAt = tournament.startsAt ? new Date(tournament.startsAt).getTime() : null;

  return tournamentPhase(tournament) === "upcoming" && startsAt !== null && startsAt <= now;
}

export function tournamentPhaseLabel(tournament: Tournament, now: number) {
  if (acceptsRegistrationChanges(tournament.status) && isTournamentFull(tournament)) return "Full";

  switch (tournamentPhase(tournament)) {
    case "registration":
      return "Open";
    case "live":
      return "Live";
    case "finished":
      return "Finished";
    case "upcoming":
      return isPastStart(tournament, now) ? "Not started" : "Upcoming";
  }
}

const phaseRank: Record<TournamentPhase, number> = {
  finished: 3,
  live: 2,
  registration: 0,
  upcoming: 1
};

function startTime(tournament: Tournament) {
  return tournament.startsAt ? new Date(tournament.startsAt).getTime() : Number.MAX_SAFE_INTEGER;
}

/** Open for registration first, then upcoming (soonest first, overdue last), live, finished (newest first). */
export function compareTournaments(now: number) {
  return (left: Tournament, right: Tournament) => {
    const phaseDiff = phaseRank[tournamentPhase(left)] - phaseRank[tournamentPhase(right)];

    if (phaseDiff !== 0) {
      return phaseDiff;
    }

    const overdueDiff = Number(isPastStart(left, now)) - Number(isPastStart(right, now));

    if (overdueDiff !== 0) {
      return overdueDiff;
    }

    return tournamentPhase(left) === "finished"
      ? startTime(right) - startTime(left)
      : startTime(left) - startTime(right);
  };
}

/** "single_elimination" -> "Single elimination", "groups_playoff" -> "Groups + playoff". */
export function formatTournamentFormat(format: string) {
  if (format === "groups_playoff") {
    return "Groups + playoff";
  }
  if (format === "best_of_three_playoff") {
    return "Playoff (single elimination)";
  }

  const text = format.replace(/[_-]+/g, " ").trim();

  return text ? text.charAt(0).toUpperCase() + text.slice(1) : "Format TBD";
}

const shortDate = new Intl.DateTimeFormat("en", { day: "numeric", month: "short", timeZone: "UTC", year: "numeric" });

export function formatShortDate(value: string | null | undefined) {
  if (!value) {
    return "TBD";
  }

  const date = new Date(value);

  return Number.isNaN(date.getTime()) ? "TBD" : shortDate.format(date);
}

export function hasAnnouncedPrize(prizePool: string) {
  const value = prizePool.trim().toLowerCase();

  return Boolean(value) && value !== "tbd" && value !== "not announced";
}

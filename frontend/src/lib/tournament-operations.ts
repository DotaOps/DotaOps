interface Schedule {
  startsAt: string;
  endsAt: string;
  registrationOpensAt: string;
  registrationClosesAt: string;
  checkInEnabled: boolean;
  checkInOpensAt: string;
  checkInClosesAt: string;
}

/** All fields are minute-precision local date/time inputs in the same time zone. */
export function scheduleIssue(form: Schedule) {
  const { startsAt, endsAt, registrationOpensAt, registrationClosesAt, checkInOpensAt, checkInClosesAt } = form;
  if (startsAt && endsAt && endsAt < startsAt) return "The tournament ends before it starts.";
  if (registrationOpensAt && registrationClosesAt && registrationClosesAt < registrationOpensAt) {
    return "Registration closes before it opens.";
  }
  if (startsAt && registrationClosesAt && registrationClosesAt > startsAt) {
    return "Close registration by the tournament start time.";
  }
  if (!form.checkInEnabled) return null;
  if (checkInOpensAt && registrationClosesAt && checkInOpensAt < registrationClosesAt) {
    return "Open check-in after registration closes or at the same time.";
  }
  if (checkInOpensAt && checkInClosesAt && checkInClosesAt < checkInOpensAt) {
    return "Check-in closes before it opens.";
  }
  if (startsAt && checkInClosesAt && checkInClosesAt > startsAt) {
    return "Close check-in by the tournament start time.";
  }
  return null;
}

/** Number of automatic advances when rounding the first round up to a full bracket. */
export function bracketByes(teams: number) {
  if (teams < 2) return 0;
  return 2 ** Math.ceil(Math.log2(teams)) - teams;
}

export function finalScores(bestOf: number): [number, number][] {
  const wins = Math.floor(bestOf / 2) + 1;
  const left: [number, number][] = Array.from({ length: wins }, (_, losses) => [wins, losses]);
  return [...left, ...left.toReversed().map(([a, b]): [number, number] => [b, a])];
}

export function seriesWinner(bestOf: number, left: string, right: string) {
  if (left.trim() === "" || right.trim() === "") return null;
  const a = Number(left);
  const b = Number(right);
  if (!finalScores(bestOf).some(([x, y]) => a === x && b === y)) return null;
  return a > b ? "A" : "B";
}

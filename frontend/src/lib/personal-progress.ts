import type { ProgressPeriod, ProgressSample } from "./insight-data";

export const metrics = {
  winRate: { label: "Win rate", digits: 1, help: "Share of games won" },
  deathsPerTen: { label: "Deaths / 10 min", digits: 2, help: "Deaths per ten minutes of play" },
  lastHitsPerMinute: { label: "Last hits / min", digits: 2, help: "Last hits per minute of play" },
  takedownsPerTen: { label: "K+A / 10 min", digits: 2, help: "Kills and assists per ten minutes of play" },
  gpm: { label: "GPM", digits: 0, help: "Average gold per minute" },
  xpm: { label: "XPM", digits: 0, help: "Average experience per minute" },
  kda: { label: "KDA", digits: 2, help: "Average of individual game KDA ratios" }
};

export type ProgressMetric = keyof typeof metrics;
export const metricKeys = Object.keys(metrics) as ProgressMetric[];

export function reading(period: ProgressPeriod, metric: ProgressMetric): ProgressSample {
  return metric === "winRate" ? { games: period.games, value: 100 * period.wins / period.games } : period[metric];
}

export function metricText(metric: ProgressMetric, value: number | null) {
  if (value === null) {
    return "—";
  }
  return value.toFixed(metrics[metric].digits) + (metric === "winRate" ? "%" : "");
}

export function changeDirection(delta: number, lowerIsBetter = false) {
  if (delta === 0) {
    return "steady";
  }
  const improvement = lowerIsBetter ? delta < 0 : delta > 0;
  return improvement ? "improved" : "declined";
}

function difference(metric: ProgressMetric, current: number | null, previous: number | null | undefined) {
  if (current === null || previous == null) {
    return null;
  }
  return Number((current - previous).toFixed(metrics[metric].digits));
}

export function segmentDirection(metric: ProgressMetric, current: number | null, previous: number | null | undefined) {
  const delta = difference(metric, current, previous);
  return delta === null ? undefined : changeDirection(delta, metric === "deathsPerTen");
}

/** Win rates are already percentages. Report the absolute difference in percentage points. */
export function changeText(metric: ProgressMetric, current: number | null, previous: number | null | undefined) {
  const delta = difference(metric, current, previous);
  if (delta === null) {
    return null;
  }
  if (delta === 0) {
    return "No change";
  }
  const value = delta.toFixed(metrics[metric].digits);
  return `${delta > 0 ? "+" : ""}${value}${metric === "winRate" ? " percentage points" : ""}`;
}

/** Give each measured game equal weight, even across months of very different activity. */
export function seriesMean(samples: ProgressSample[]) {
  let total = 0;
  let games = 0;
  for (const sample of samples) {
    if (sample.value !== null) {
      total += sample.value * sample.games;
      games += sample.games;
    }
  }
  return games ? total / games : null;
}

const practice = {
  deathsPerTen: {
    keep: "Before entering fog, check which enemies are missing and where you can retreat.",
    review: "Review your first death in each game. Check vision, nearby allies and your escape route before committing."
  },
  lastHitsPerMinute: {
    keep: "Repeat your first two waves and track how many uncontested last hits you secure.",
    review: "If you have farm priority, practise last hits under your tower. On support, review which safe waves went unclaimed."
  },
  takedownsPerTen: {
    keep: "Look at the fights you reached in time. Note where you positioned before the first spell.",
    review: "Check two fights you missed. Look at your TP cooldown and whether you could have arrived safely."
  },
  gpm: {
    keep: "Review your route after each objective and repeat the safe farm you collected on the way.",
    review: "Check the minute after each fight for idle time. Plan a safe wave, camp or objective that fits your role."
  },
  xpm: {
    keep: "Identify the safe waves you reached between objectives and repeat those rotations.",
    review: "Check which waves died outside experience range while you rotated. Time your next move around the wave."
  }
};

type PracticeMetric = keyof typeof practice;
export interface PracticeNote {
  metric: PracticeMetric;
  before: number;
  now: number;
  previousGames: number;
  currentGames: number;
  direction: "keep" | "review" | "steady";
  drill: string;
  size: number;
}

/** Practice prompts describe two consecutive samples. Confirmed trends still come only from the server. */
function practiceNote(previous: ProgressPeriod, latest: ProgressPeriod, metric: PracticeMetric): PracticeNote | null {
  const { value: before, games: previousGames } = previous[metric];
  const { value: now, games: currentGames } = latest[metric];
  if (before === null || now === null || Math.min(previousGames, currentGames) < 5
    || previousGames < previous.games * 0.6 || currentGames < latest.games * 0.6) {
    return null;
  }
  const size = Math.abs(now - before) / (Math.max(before, now) || 1);
  // Use 5% only to avoid spotlighting tiny changes. This is not a significance test.
  const trend = segmentDirection(metric, now, before);
  const change = trend === "improved" ? "keep" : "review";
  const direction = size < 0.05 || trend === "steady" ? "steady" : change;
  const drill = direction === "review" ? practice[metric].review : practice[metric].keep;
  return { metric, before, now, previousGames, currentGames, direction, drill, size };
}

export function practiceNotes(groups: ProgressPeriod[]): PracticeNote[] {
  const latest = groups.at(-1);
  const previous = groups.at(-2);
  if (!previous || !latest) {
    return [];
  }
  const notes = (Object.keys(practice) as PracticeMetric[])
    .map((metric) => practiceNote(previous, latest, metric))
    .filter((note): note is PracticeNote => note !== null)
    .sort((a, b) => b.size - a.size);
  const keep = notes.find((note) => note.direction === "keep");
  const review = notes.find((note) => note.direction === "review");
  const selected = [keep, review].filter((note): note is PracticeNote => note !== undefined);
  return selected.length ? selected : notes.slice(0, 1);
}

/** Null values split a line into independent segments instead of drawing across missing stats. */
export function lineSegments(values: (number | null)[]) {
  const result: number[][] = [];
  values.forEach((value, i) => {
    if (value !== null) {
      if (i === 0 || values[i - 1] === null) {
        result.push([]);
      }
      result.at(-1)?.push(i);
    }
  });
  return result;
}

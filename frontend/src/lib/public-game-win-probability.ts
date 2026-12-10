import type { GameWinProbability } from "./public-game-data";
import { EM_DASH, formatGameClock } from "./public-game-format.ts";
import {
  minuteX,
  TIMELINE_COMPACT_PLOT_HEIGHT,
  TIMELINE_PLOT_HEIGHT,
  type TimelineChart,
  type TimelineTick
} from "./public-game-timeline.ts";

/**
 * The win probability strip under the game's lead chart (docs/reference/public-analytics-api.md section 20): Radiant's estimated
 * chance to win at each minute on a 0–100 % scale, above the 50 % line when Radiant is favored and below it when Dire
 * is. It takes the lead chart's width, minute axis and plot height, so a minute has the same x in both charts and the
 * two plots are the same size. A DotaOps model, not a Valve or OpenDota value; the label's info tip says so. Pure, so it is
 * unit-tested directly.
 */

export interface WinProbabilityPoint {
  minute: number;
  /** Radiant's chance, 0–100; `null` where the line has a gap. */
  value: number | null;
  x: number;
  y: number | null;
}

export interface WinProbabilityChart {
  /** The area between the line and the 50 % line, one closed shape per unbroken run. */
  areaPath: string;
  height: number;
  linePath: string;
  /** The lead chart's minute range. */
  maxMinute: number;
  /** y of the 50 % line. */
  midY: number;
  plot: { bottom: number; left: number; right: number; top: number };
  /** One per minute of the line. */
  points: WinProbabilityPoint[];
  width: number;
  xTicks: TimelineTick[];
  yTicks: TimelineTick[];
}

/** What the strip takes from the lead chart. */
export type WinProbabilityAxis = Pick<TimelineChart, "maxMinute" | "plot" | "width" | "xTicks">;

const TOP_PADDING = 8;
const AXIS_HEIGHT = 24;
/** Grid lines; only the ends and the middle are labeled. */
const Y_VALUES = [100, 75, 50, 25, 0];

function round1(value: number) {
  return Math.round(value * 10) / 10;
}

/** The line and its area, broken where a minute has no value. A run of one minute is drawn as a dot. */
export function winProbabilityPaths(points: readonly WinProbabilityPoint[], midY: number) {
  const runs: Array<Array<{ x: number; y: number }>> = [];
  let run: Array<{ x: number; y: number }> = [];

  for (const point of points) {
    if (point.y === null) {
      if (run.length > 0) {
        runs.push(run);
        run = [];
      }
      continue;
    }

    run.push({ x: point.x, y: point.y });
  }

  if (run.length > 0) {
    runs.push(run);
  }

  const linePath = runs
    .map((entries) => {
      const line = entries.map((point, index) => `${index === 0 ? "M" : "L"}${point.x} ${point.y}`).join(" ");
      // A zero-length segment with round caps shows a lone minute as a dot.
      return entries.length === 1 ? `${line} L${entries[0].x} ${entries[0].y}` : line;
    })
    .join(" ");
  const areaPath = runs
    .map(
      (entries) =>
        `M${entries[0].x} ${midY} ${entries.map((point) => `L${point.x} ${point.y}`).join(" ")} L${entries[entries.length - 1].x} ${midY} Z`
    )
    .join(" ");

  return { areaPath, linePath };
}

/** Builds the strip on the lead chart's axis. */
export function buildWinProbabilityChart(
  line: GameWinProbability,
  axis: WinProbabilityAxis,
  options: { compact?: boolean } = {}
): WinProbabilityChart {
  const top = TOP_PADDING;
  const bottom = top + (options.compact ? TIMELINE_COMPACT_PLOT_HEIGHT : TIMELINE_PLOT_HEIGHT);
  const plot = { bottom, left: axis.plot.left, right: axis.plot.right, top };
  const yOf = (value: number) => round1(bottom - (value / 100) * (bottom - top));
  const midY = yOf(50);

  const points: WinProbabilityPoint[] = line.radiant.map((value, minute) => ({
    minute,
    value,
    x: minuteX(minute, plot, axis.maxMinute),
    y: value === null ? null : yOf(value)
  }));
  const { areaPath, linePath } = winProbabilityPaths(points, midY);

  return {
    areaPath,
    height: bottom + AXIS_HEIGHT,
    linePath,
    maxMinute: axis.maxMinute,
    midY,
    plot,
    points,
    width: axis.width,
    xTicks: axis.xTicks,
    yTicks: Y_VALUES.map((value) => ({ label: value % 50 === 0 ? `${value}%` : "", position: yOf(value), value }))
  };
}

/**
 * A chance as the page shows it, without the percent sign: one decimal, `>99.9` and `<0.1` at the ends (the model is
 * never certain), a dash when missing.
 */
export function formatWinChance(value: number | null) {
  if (value === null || !Number.isFinite(value)) {
    return EM_DASH;
  }

  const rounded = round1(value);

  if (rounded >= 100) {
    return ">99.9";
  }

  if (rounded <= 0) {
    return "<0.1";
  }

  return rounded.toFixed(1);
}

/**
 * The favored side's chance at a minute, from Radiant's value: "Radiant win chance 63.4%", "Dire win chance 58.0%",
 * or "Win chance 50.0% each". The side is decided on the shown value, so the two sides always add up to 100.
 */
export function winChanceText(value: number | null) {
  if (value === null || !Number.isFinite(value)) {
    return `Win chance ${EM_DASH}`;
  }

  const radiant = round1(value);

  if (radiant > 50) {
    return `Radiant win chance ${formatWinChance(radiant)}%`;
  }

  if (radiant < 50) {
    return `Dire win chance ${formatWinChance(100 - radiant)}%`;
  }

  return "Win chance 50.0% each";
}

/** The strip's visible label. The model version stays in the data, not in the interface. */
export function winProbabilityLabel() {
  return "Win chance";
}

/** The short explanation behind the label's info button. */
export const WIN_PROBABILITY_HINT = "A DotaOps estimate based on the gold and XP lead, towers, barracks and Aegis.";

/** The strip's text alternative: what it is, each side's best minute and the last minute. */
export function winProbabilitySummary(line: GameWinProbability) {
  const parts = [
    `Radiant's win chance per minute, estimated by DotaOps from the gold and XP lead and objectives; above the middle line when Radiant is favored, below it when Dire is.`
  ];
  const entries = line.radiant.flatMap((value, minute) => (value === null ? [] : [{ minute, value }]));

  if (entries.length === 0) {
    parts.push("No values.");
    return parts.join(" ");
  }

  let high = entries[0];
  let low = entries[0];

  for (const entry of entries) {
    if (entry.value > high.value) {
      high = entry;
    }

    if (entry.value < low.value) {
      low = entry;
    }
  }

  parts.push(
    high.value > 50
      ? `Radiant's highest: ${formatWinChance(high.value)}% at ${formatGameClock(high.minute * 60)}.`
      : "Radiant was never favored."
  );
  parts.push(
    low.value < 50
      ? `Dire's highest: ${formatWinChance(100 - round1(low.value))}% at ${formatGameClock(low.minute * 60)}.`
      : "Dire was never favored."
  );
  const last = entries[entries.length - 1];
  parts.push(`At ${formatGameClock(last.minute * 60)}: ${winChanceText(last.value)}.`);

  return parts.join(" ");
}

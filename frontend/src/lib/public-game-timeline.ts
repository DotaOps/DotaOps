import type { GameKill, GameObjective, GamePlayer, GameSide, GameTeamfight, GameTimeline } from "./public-game-data";
import {
  buildingLabel,
  formatCompactSigned,
  formatCount,
  formatGameClock,
  formatSigned,
  heroLabel,
  objectiveLabel,
  playerLabel,
  sideLabel,
  sideOfSlot
} from "./public-game-format.ts";

/**
 * Geometry of the game timeline chart (an SVG without a chart library). One unit of the view box is one CSS pixel of
 * the chart's measured width, so text and markers keep their size at every width. Radiant is above the zero line:
 * the lead, Radiant's kills and Radiant's objectives; Dire is below. Pure, so it is unit-tested directly.
 */

export type TimelineSeries = "gold" | "xp";

export interface TimelineChartOptions {
  /** A shorter plot for narrow charts. */
  compact?: boolean;
  series: TimelineSeries;
  width: number;
}

export interface TimelineTick {
  label: string;
  position: number;
  value: number;
}

export interface TimelineBand {
  fight: GameTeamfight;
  key: string;
  title: string;
  width: number;
  x: number;
}

export interface TimelineKillMarker {
  key: string;
  side: GameSide;
  title: string;
  x: number;
  y: number;
}

export interface TimelineObjectiveMarker {
  glyph: string;
  key: string;
  side: GameSide;
  title: string;
  x: number;
  y: number;
}

export interface TimelinePoint {
  minute: number;
  value: number;
  x: number;
  y: number;
}

export interface TimelineLanes {
  direKills: { bottom: number; top: number } | null;
  direObjectives: { bottom: number; top: number } | null;
  radiantKills: { bottom: number; top: number } | null;
  radiantObjectives: { bottom: number; top: number } | null;
}

export interface TimelineChart {
  areaPath: string;
  bands: TimelineBand[];
  height: number;
  kills: TimelineKillMarker[];
  lanes: TimelineLanes;
  linePath: string;
  /** Minutes on the x axis. */
  maxMinute: number;
  objectives: TimelineObjectiveMarker[];
  plot: { bottom: number; left: number; right: number; top: number };
  points: TimelinePoint[];
  /** Objectives that have no side and are not drawn. */
  unplacedObjectives: number;
  width: number;
  xTicks: TimelineTick[];
  /** The y axis runs from -yMax to +yMax. */
  yMax: number;
  yTicks: TimelineTick[];
  zeroY: number;
}

export const TIMELINE_MARGIN_LEFT = 58;
const MARGIN_RIGHT = 14;
const TOP_PADDING = 6;
const AXIS_HEIGHT = 24;
/** The plot's height in chart units; the win probability chart uses the same, so the two charts match. */
export const TIMELINE_PLOT_HEIGHT = 210;
export const TIMELINE_COMPACT_PLOT_HEIGHT = 150;
const LANE_GAP = 4;
const KILL_PITCH = 9;
export const KILL_RADIUS = 4;
const KILL_LEVELS = 4;
const OBJECTIVE_PITCH = 17;
export const OBJECTIVE_SIZE = 15;
const OBJECTIVE_LEVELS = 3;
const MIN_TICK_SPACING = 56;
const Y_STEPS = [250, 500, 1000, 2000, 2500, 5000, 10000, 20000, 25000, 50000, 100000];
const MINUTE_STEPS = [1, 2, 5, 10, 15, 20, 30, 60];

const OBJECTIVE_GLYPHS: Record<string, string> = {
  aegis: "Ag",
  ancient: "A",
  barracks: "B",
  first_blood: "FB",
  roshan: "R",
  tormentor: "Tm",
  tower: "T"
};

function round1(value: number) {
  return Math.round(value * 10) / 10;
}

/**
 * Levels for markers on one lane, so markers closer than `spacing` stack instead of overlapping. Each marker takes the
 * lowest level that is free at its x; when every level is taken it goes on the level that freed up first (and
 * overlaps there). `xs` must be sorted ascending.
 */
export function stackLevels(xs: readonly number[], spacing: number, maxLevels: number) {
  const lastX: number[] = [];

  return xs.map((x) => {
    for (let level = 0; level < maxLevels; level += 1) {
      if (lastX[level] === undefined || x - lastX[level] >= spacing) {
        lastX[level] = x;
        return level;
      }
    }

    let oldest = 0;

    for (let level = 1; level < maxLevels; level += 1) {
      if (lastX[level] < lastX[oldest]) {
        oldest = level;
      }
    }

    lastX[oldest] = x;
    return oldest;
  });
}

/** The y range (symmetric around zero) and its tick step: at most three ticks above zero. */
export function niceYScale(maxAbs: number) {
  const target = Math.max(0, maxAbs);
  const step = Y_STEPS.find((candidate) => target <= candidate * 3) ?? Y_STEPS[Y_STEPS.length - 1];
  const yMax = Math.max(step, Math.ceil(target / step) * step);
  return { step, yMax };
}

/**
 * The x of a minute on the chart's minute axis (minutes after `maxMinute` sit on the right edge). The lead chart and
 * the win probability strip both place minutes with it, so a minute has the same x in both.
 */
export function minuteX(minute: number, plot: { left: number; right: number }, maxMinute: number) {
  return round1(plot.left + (Math.min(minute, maxMinute) / maxMinute) * (plot.right - plot.left));
}

/** The minute tick step so that labels are at least `MIN_TICK_SPACING` apart. */
export function minuteTickStep(pxPerMinute: number) {
  return MINUTE_STEPS.find((step) => step * pxPerMinute >= MIN_TICK_SPACING) ?? 60;
}

function heroAndPlayer(player: GamePlayer | null) {
  if (!player) {
    return "an unknown hero";
  }

  return player.player ? `${heroLabel(player.hero)} (${playerLabel(player.player)})` : heroLabel(player.hero);
}

function playerAt(players: readonly GamePlayer[], slot: number | null) {
  return slot === null ? null : (players.find((player) => player.slot === slot) ?? null);
}

/** The side that got a kill: the killer's, else the side opposite the victim; `null` when neither is known. */
export function killSide(kill: GameKill): GameSide | null {
  if (kill.killerSlot !== null) {
    return sideOfSlot(kill.killerSlot);
  }

  if (kill.victimSlot !== null) {
    return sideOfSlot(kill.victimSlot) === "RADIANT" ? "DIRE" : "RADIANT";
  }

  return null;
}

export function killTitle(kill: GameKill, players: readonly GamePlayer[]) {
  const side = killSide(kill);
  const killer = heroAndPlayer(playerAt(players, kill.killerSlot));
  const victim = heroAndPlayer(playerAt(players, kill.victimSlot));
  return `${formatGameClock(kill.timeSeconds)} · ${side ? `${sideLabel(side)} kill: ` : ""}${killer} killed ${victim}`;
}

export function objectiveTitle(objective: GameObjective, players: readonly GamePlayer[]) {
  const clock = formatGameClock(objective.timeSeconds);
  const gainer = objective.side ? sideLabel(objective.side) : "Unknown side";
  const hero = objective.playerSlot !== null ? playerAt(players, objective.playerSlot) : null;
  const by = hero ? `: ${heroAndPlayer(hero)}` : "";

  switch (objective.objective) {
    case "tower":
    case "barracks":
    case "ancient":
      return `${clock} · ${gainer} destroyed ${buildingLabel(objective.building) ?? `a ${objectiveLabel(objective.objective).toLowerCase()}`}`;
    case "roshan":
      return `${clock} · ${gainer} killed Roshan${by}`;
    case "tormentor":
      return `${clock} · ${gainer} killed a Tormentor${by}`;
    case "aegis":
      return `${clock} · ${gainer} took the Aegis${by}`;
    case "first_blood":
      return `${clock} · First blood for ${gainer}${by}`;
    default:
      return `${clock} · ${gainer}: ${objectiveLabel(objective.objective)}${by}`;
  }
}

export function teamfightTitle(fight: GameTeamfight) {
  const deaths = fight.deaths !== null ? `, ${fight.deaths} ${fight.deaths === 1 ? "death" : "deaths"}` : "";
  const gold =
    fight.radiantGoldDelta !== null && fight.direGoldDelta !== null
      ? `. Gold swing: Radiant ${formatSigned(fight.radiantGoldDelta)}, Dire ${formatSigned(fight.direGoldDelta)}`
      : "";
  return `Teamfight ${formatGameClock(fight.startSeconds)}–${formatGameClock(fight.endSeconds)}${deaths}${gold}`;
}

export function objectiveGlyph(objective: string) {
  return OBJECTIVE_GLYPHS[objective] ?? objective.charAt(0).toUpperCase();
}

export function timelineValues(timeline: GameTimeline, series: TimelineSeries) {
  return series === "gold" ? timeline.radiantGoldAdv : timeline.radiantXpAdv;
}

/** Builds the chart for one series at a measured width. */
export function buildTimelineChart(
  timeline: GameTimeline,
  objectives: readonly GameObjective[],
  players: readonly GamePlayer[],
  durationSeconds: number | null,
  options: TimelineChartOptions
): TimelineChart {
  const width = Math.max(240, Math.round(options.width));
  const values = timelineValues(timeline, options.series);
  const left = TIMELINE_MARGIN_LEFT;
  const right = width - MARGIN_RIGHT;
  const plotWidth = right - left;
  const toMinute = (seconds: number) => Math.max(0, seconds) / 60;

  const lastEventSeconds = Math.max(
    0,
    ...timeline.kills.map((kill) => kill.timeSeconds),
    ...timeline.teamfights.map((fight) => fight.endSeconds),
    ...objectives.map((objective) => objective.timeSeconds)
  );
  const maxMinute = Math.max(
    1,
    timeline.radiantGoldAdv.length - 1,
    timeline.radiantXpAdv.length - 1,
    durationSeconds !== null ? durationSeconds / 60 : 0,
    lastEventSeconds / 60
  );
  const xOf = (minute: number) => minuteX(minute, { left, right }, maxMinute);

  // Markers, placed first: the lanes are only as tall as their stacks.
  const killEntries = timeline.kills
    .map((kill, index) => ({ index, kill, side: killSide(kill), x: xOf(toMinute(kill.timeSeconds)) }))
    .filter((entry): entry is typeof entry & { side: GameSide } => entry.side !== null)
    .sort((a, b) => a.x - b.x || a.index - b.index);
  const objectiveEntries = objectives
    .map((objective, index) => ({ index, objective, x: xOf(toMinute(objective.timeSeconds)) }))
    .sort((a, b) => a.x - b.x || a.index - b.index);

  function stackSide<T extends { x: number }>(entries: readonly T[], pitch: number, maxLevels: number) {
    const levels = stackLevels(
      entries.map((entry) => entry.x),
      pitch,
      maxLevels
    );
    return {
      count: entries.length === 0 ? 0 : Math.max(...levels) + 1,
      placed: entries.map((entry, index) => ({ entry, level: levels[index] }))
    };
  }

  const radiantKills = stackSide(killEntries.filter((entry) => entry.side === "RADIANT"), KILL_PITCH, KILL_LEVELS);
  const direKills = stackSide(killEntries.filter((entry) => entry.side === "DIRE"), KILL_PITCH, KILL_LEVELS);
  const radiantObjectives = stackSide(
    objectiveEntries.filter((entry) => entry.objective.side === "RADIANT"),
    OBJECTIVE_PITCH,
    OBJECTIVE_LEVELS
  );
  const direObjectives = stackSide(
    objectiveEntries.filter((entry) => entry.objective.side === "DIRE"),
    OBJECTIVE_PITCH,
    OBJECTIVE_LEVELS
  );

  // Vertical layout, top to bottom.
  let cursor = TOP_PADDING;
  const lane = (levels: number, pitch: number) => {
    if (levels === 0) {
      return null;
    }

    const span = { bottom: cursor + levels * pitch, top: cursor };
    cursor = span.bottom + LANE_GAP;
    return span;
  };
  const radiantObjectivesLane = lane(radiantObjectives.count, OBJECTIVE_PITCH);
  const radiantKillsLane = lane(radiantKills.count, KILL_PITCH);
  const plotTop = cursor + 2;
  const plotBottom = plotTop + (options.compact ? TIMELINE_COMPACT_PLOT_HEIGHT : TIMELINE_PLOT_HEIGHT);
  cursor = plotBottom + LANE_GAP + 2;
  const direKillsLane = lane(direKills.count, KILL_PITCH);
  const direObjectivesLane = lane(direObjectives.count, OBJECTIVE_PITCH);
  const axisTop = cursor;
  const height = Math.round(axisTop + AXIS_HEIGHT);

  // Values.
  const maxAbs = values.reduce((max, value) => Math.max(max, Math.abs(value)), 0);
  const { step, yMax } = niceYScale(maxAbs);
  const zeroY = round1((plotTop + plotBottom) / 2);
  const halfHeight = (plotBottom - plotTop) / 2;
  const yOf = (value: number) => round1(zeroY - (value / yMax) * halfHeight);

  const points: TimelinePoint[] = values.map((value, minute) => ({ minute, value, x: xOf(minute), y: yOf(value) }));
  const linePath = points.map((point, index) => `${index === 0 ? "M" : "L"}${point.x} ${point.y}`).join(" ");
  const areaPath =
    points.length > 0
      ? `M${points[0].x} ${zeroY} ${points.map((point) => `L${point.x} ${point.y}`).join(" ")} L${points[points.length - 1].x} ${zeroY} Z`
      : "";

  const yTicks: TimelineTick[] = [];
  for (let value = -yMax; value <= yMax; value += step) {
    yTicks.push({ label: formatCompactSigned(value), position: yOf(value), value });
  }

  const minuteStep = minuteTickStep(plotWidth / maxMinute);
  const xTicks: TimelineTick[] = [];
  for (let minute = 0; minute <= maxMinute + 1e-9; minute += minuteStep) {
    xTicks.push({ label: formatGameClock(minute * 60), position: xOf(minute), value: minute });
  }

  const bands: TimelineBand[] = timeline.teamfights.map((fight, index) => {
    const x = xOf(toMinute(fight.startSeconds));
    return {
      fight,
      key: `fight-${index}`,
      title: teamfightTitle(fight),
      width: round1(Math.max(2, xOf(toMinute(fight.endSeconds)) - x)),
      x
    };
  });

  const kills: TimelineKillMarker[] = [
    ...radiantKills.placed.map(({ entry, level }) => ({
      key: `kill-${entry.index}`,
      side: entry.side,
      title: killTitle(entry.kill, players),
      x: entry.x,
      // Radiant stacks upward from the plot.
      y: round1((radiantKillsLane?.bottom ?? plotTop) - KILL_PITCH / 2 - level * KILL_PITCH)
    })),
    ...direKills.placed.map(({ entry, level }) => ({
      key: `kill-${entry.index}`,
      side: entry.side,
      title: killTitle(entry.kill, players),
      x: entry.x,
      // Dire stacks downward from the plot.
      y: round1((direKillsLane?.top ?? plotBottom) + KILL_PITCH / 2 + level * KILL_PITCH)
    }))
  ];

  const objectiveMarker = (
    entry: (typeof objectiveEntries)[number],
    level: number,
    objectiveSide: GameSide
  ): TimelineObjectiveMarker => ({
    glyph: objectiveGlyph(entry.objective.objective),
    key: `objective-${entry.index}`,
    side: objectiveSide,
    title: objectiveTitle(entry.objective, players),
    x: entry.x,
    y:
      objectiveSide === "RADIANT"
        ? round1((radiantObjectivesLane?.bottom ?? plotTop) - OBJECTIVE_PITCH / 2 - level * OBJECTIVE_PITCH)
        : round1((direObjectivesLane?.top ?? plotBottom) + OBJECTIVE_PITCH / 2 + level * OBJECTIVE_PITCH)
  });

  return {
    areaPath,
    bands,
    height,
    kills,
    lanes: {
      direKills: direKillsLane,
      direObjectives: direObjectivesLane,
      radiantKills: radiantKillsLane,
      radiantObjectives: radiantObjectivesLane
    },
    linePath,
    maxMinute,
    objectives: [
      ...radiantObjectives.placed.map(({ entry, level }) => objectiveMarker(entry, level, "RADIANT")),
      ...direObjectives.placed.map(({ entry, level }) => objectiveMarker(entry, level, "DIRE"))
    ],
    plot: { bottom: plotBottom, left, right, top: plotTop },
    points,
    unplacedObjectives: objectives.filter((objective) => objective.side === null).length,
    width,
    xTicks,
    yMax,
    yTicks,
    zeroY
  };
}

/** The point nearest to an x position of the view box (for the crosshair); `null` without points. */
export function nearestPoint<T extends { x: number }>(points: readonly T[], x: number) {
  let best: T | null = null;

  for (const point of points) {
    if (!best || Math.abs(point.x - x) < Math.abs(best.x - x)) {
      best = point;
    }
  }

  return best;
}

/** Which side leads by how much, in words: "Radiant +3,450", "Dire +1,200" or "Even". */
export function leadText(value: number | null) {
  if (value === null) {
    return "—";
  }

  if (value === 0) {
    return "Even";
  }

  return `${value > 0 ? "Radiant" : "Dire"} +${formatCount(Math.abs(value))}`;
}

/** The chart's text alternative: the largest leads of each side, the final lead and the marker counts. */
export function timelineSummary(timeline: GameTimeline, series: TimelineSeries, objectives: readonly GameObjective[]) {
  const values = timelineValues(timeline, series);
  const noun = series === "gold" ? "Gold" : "Experience";
  const parts: string[] = [];

  if (values.length === 0) {
    parts.push(`${noun} lead: no data.`);
  } else {
    let maxIndex = 0;
    let minIndex = 0;

    values.forEach((value, index) => {
      if (value > values[maxIndex]) {
        maxIndex = index;
      }

      if (value < values[minIndex]) {
        minIndex = index;
      }
    });

    parts.push(`${noun} lead per minute, positive when Radiant is ahead.`);
    parts.push(
      values[maxIndex] > 0
        ? `Radiant's largest lead: ${formatCount(values[maxIndex])} at ${formatGameClock(maxIndex * 60)}.`
        : "Radiant was never ahead."
    );
    parts.push(
      values[minIndex] < 0
        ? `Dire's largest lead: ${formatCount(-values[minIndex])} at ${formatGameClock(minIndex * 60)}.`
        : "Dire was never ahead."
    );
    parts.push(`Last minute: ${leadText(values[values.length - 1])}.`);
  }

  const radiantKills = timeline.kills.filter((kill) => killSide(kill) === "RADIANT").length;
  const direKills = timeline.kills.filter((kill) => killSide(kill) === "DIRE").length;
  parts.push(
    `${radiantKills} Radiant and ${direKills} Dire kills, ${timeline.teamfights.length} ${
      timeline.teamfights.length === 1 ? "teamfight" : "teamfights"
    }, ${objectives.length} ${objectives.length === 1 ? "objective" : "objectives"}.`
  );

  return parts.join(" ");
}

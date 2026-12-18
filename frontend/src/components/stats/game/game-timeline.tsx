"use client";

import { Info } from "lucide-react";
import { useEffect, useId, useMemo, useRef, useState } from "react";
import type { KeyboardEvent, PointerEvent, RefObject } from "react";

import { GameSection, NotParsed } from "@/components/stats/game/game-parts";
import type { GameTimeline as GameTimelineData, GameWinProbability, PublicGame } from "@/lib/public-game-data";
import { formatGameClock, formatSigned } from "@/lib/public-game-format";
import {
  KILL_RADIUS,
  OBJECTIVE_SIZE,
  TIMELINE_MARGIN_LEFT,
  buildTimelineChart,
  leadText,
  minuteX,
  nearestPoint,
  timelineSummary,
  type TimelineChart,
  type TimelineSeries
} from "@/lib/public-game-timeline";
import {
  buildWinProbabilityChart,
  formatWinChance,
  winChanceText,
  WIN_PROBABILITY_HINT,
  winProbabilityLabel,
  winProbabilitySummary,
  type WinProbabilityChart
} from "@/lib/public-game-win-probability";
import { classNames } from "@/lib/utils";

const SERIES_LABELS: Record<TimelineSeries, string> = {
  gold: "Gold lead",
  xp: "XP lead"
};

/** Width of the server render, before the chart is measured. */
const DEFAULT_WIDTH = 960;

/** The content width of an element, kept up to date. */
function useElementWidth(ref: RefObject<HTMLElement | null>, fallback: number) {
  const [width, setWidth] = useState(fallback);

  useEffect(() => {
    const element = ref.current;

    if (!element || typeof ResizeObserver === "undefined") {
      return;
    }

    const observer = new ResizeObserver((entries) => {
      const measured = Math.round(entries[0]?.contentRect.width ?? 0);

      if (measured > 0) {
        setWidth(measured);
      }
    });
    observer.observe(element);
    return () => observer.disconnect();
  }, [ref]);

  return width;
}

/** The readout of one minute: both leads, the win chance, and the teamfight that runs then. */
function minuteReadout(timeline: GameTimelineData, minute: number) {
  const gold = timeline.radiantGoldAdv[minute] ?? null;
  const xp = timeline.radiantXpAdv[minute] ?? null;
  const winText = timeline.winProbability
    ? ` · ${winChanceText(timeline.winProbability.radiant[minute] ?? null)}`
    : "";
  const fight = timeline.teamfights.find(
    (entry) => entry.startSeconds <= minute * 60 + 30 && entry.endSeconds >= minute * 60 - 30
  );
  const fightText = fight
    ? ` · Teamfight ${formatGameClock(fight.startSeconds)}–${formatGameClock(fight.endSeconds)}${
        fight.deaths !== null ? `, ${fight.deaths} ${fight.deaths === 1 ? "death" : "deaths"}` : ""
      }`
    : "";

  return `${formatGameClock(minute * 60)} · Gold lead: ${leadText(gold)} · XP lead: ${leadText(xp)}${winText}${fightText}`;
}

function LaneLabel({ label, span }: Readonly<{ label: string; span: { bottom: number; top: number } | null }>) {
  if (!span) {
    return null;
  }

  return (
    <text
      className="gm-chart-lane-label"
      dominantBaseline="middle"
      textAnchor="end"
      x={TIMELINE_MARGIN_LEFT - 8}
      y={(span.top + span.bottom) / 2}
    >
      {label}
    </text>
  );
}

function Chart({
  chart,
  hoverMinute,
  ids,
  onHover,
  series,
  summary
}: Readonly<{
  chart: TimelineChart;
  hoverMinute: number | null;
  ids: { above: string; below: string; desc: string; title: string };
  onHover: (minute: number | null) => void;
  series: TimelineSeries;
  summary: string;
}>) {
  const { plot } = chart;
  const lastMinute = chart.points.length - 1;
  const hover = hoverMinute !== null ? (chart.points[hoverMinute] ?? null) : null;

  function minuteAt(event: PointerEvent<SVGRectElement>) {
    const svg = event.currentTarget.ownerSVGElement;

    if (!svg) {
      return null;
    }

    const box = svg.getBoundingClientRect();
    const x = ((event.clientX - box.left) / box.width) * chart.width;
    return nearestPoint(chart.points, x)?.minute ?? null;
  }

  function onKeyDown(event: KeyboardEvent<SVGSVGElement>) {
    if (lastMinute < 0) {
      return;
    }

    const current = hoverMinute ?? 0;
    const next =
      event.key === "ArrowRight"
        ? Math.min(lastMinute, current + 1)
        : event.key === "ArrowLeft"
          ? Math.max(0, current - 1)
          : event.key === "Home"
            ? 0
            : event.key === "End"
              ? lastMinute
              : null;

    if (next !== null) {
      event.preventDefault();
      onHover(next);
    }
  }

  return (
    <svg
      aria-describedby={ids.desc}
      aria-labelledby={ids.title}
      className="gm-chart"
      onBlur={() => onHover(null)}
      onFocus={() => onHover(hoverMinute ?? (lastMinute >= 0 ? lastMinute : null))}
      onKeyDown={onKeyDown}
      role="img"
      tabIndex={lastMinute >= 0 ? 0 : undefined}
      viewBox={`0 0 ${chart.width} ${chart.height}`}
    >
      <title id={ids.title}>{`${SERIES_LABELS[series]} over the game`}</title>
      <desc id={ids.desc}>{summary}</desc>
      <defs>
        <clipPath id={ids.above}>
          <rect height={Math.max(0, chart.zeroY - plot.top)} width={plot.right - plot.left} x={plot.left} y={plot.top} />
        </clipPath>
        <clipPath id={ids.below}>
          <rect height={Math.max(0, plot.bottom - chart.zeroY)} width={plot.right - plot.left} x={plot.left} y={chart.zeroY} />
        </clipPath>
      </defs>

      {/* Lanes for markers, labeled in the left margin. */}
      <LaneLabel label="Objectives" span={chart.lanes.radiantObjectives} />
      <LaneLabel label="Kills" span={chart.lanes.radiantKills} />
      <LaneLabel label="Kills" span={chart.lanes.direKills} />
      <LaneLabel label="Objectives" span={chart.lanes.direObjectives} />

      {/* Plot background and teamfights. */}
      <rect className="gm-chart-plot" height={plot.bottom - plot.top} width={plot.right - plot.left} x={plot.left} y={plot.top} />
      {chart.bands.map((band) => (
        <rect className="gm-chart-band" height={plot.bottom - plot.top} key={band.key} width={band.width} x={band.x} y={plot.top}>
          <title>{band.title}</title>
        </rect>
      ))}

      {/* Value grid. */}
      {chart.yTicks.map((tick) => (
        <g key={`y-${tick.value}`}>
          <line
            className={classNames("gm-chart-grid", tick.value === 0 && "is-zero")}
            x1={plot.left}
            x2={plot.right}
            y1={tick.position}
            y2={tick.position}
          />
          <text className="gm-chart-tick" dominantBaseline="middle" textAnchor="end" x={plot.left - 8} y={tick.position}>
            {tick.label}
          </text>
        </g>
      ))}
      <text className="gm-chart-side-label is-radiant" x={plot.left + 8} y={plot.top + 14}>
        Radiant ahead
      </text>
      <text className="gm-chart-side-label is-dire" x={plot.left + 8} y={plot.bottom - 8}>
        Dire ahead
      </text>

      {/* The lead: green above zero, red below. */}
      {chart.areaPath ? (
        <>
          <path className="gm-chart-area is-radiant" clipPath={`url(#${ids.above})`} d={chart.areaPath} />
          <path className="gm-chart-area is-dire" clipPath={`url(#${ids.below})`} d={chart.areaPath} />
          <path className="gm-chart-line" d={chart.linePath} />
        </>
      ) : (
        <text className="gm-chart-empty" dominantBaseline="middle" textAnchor="middle" x={(plot.left + plot.right) / 2} y={chart.zeroY - 14}>
          {`No ${series === "gold" ? "gold" : "XP"} data for this game`}
        </text>
      )}

      {/* Minute axis. */}
      {chart.xTicks.map((tick) => (
        <g key={`x-${tick.value}`}>
          <line className="gm-chart-xtick" x1={tick.position} x2={tick.position} y1={plot.bottom} y2={plot.bottom + 4} />
          <text className="gm-chart-tick is-x" textAnchor="middle" x={tick.position} y={chart.height - 6}>
            {tick.label}
          </text>
        </g>
      ))}

      {/* Kills and objectives. */}
      {chart.kills.map((kill) => (
        <circle
          className={classNames("gm-chart-kill", kill.side === "RADIANT" ? "is-radiant" : "is-dire")}
          cx={kill.x}
          cy={kill.y}
          key={kill.key}
          r={KILL_RADIUS}
        >
          <title>{kill.title}</title>
        </circle>
      ))}
      {chart.objectives.map((marker) => (
        <g className={classNames("gm-chart-objective", marker.side === "RADIANT" ? "is-radiant" : "is-dire")} key={marker.key}>
          <title>{marker.title}</title>
          <rect
            height={OBJECTIVE_SIZE}
            rx={3}
            width={OBJECTIVE_SIZE + (marker.glyph.length > 1 ? 4 : 0)}
            x={marker.x - (OBJECTIVE_SIZE + (marker.glyph.length > 1 ? 4 : 0)) / 2}
            y={marker.y - OBJECTIVE_SIZE / 2}
          />
          <text dominantBaseline="central" textAnchor="middle" x={marker.x} y={marker.y + 0.5}>
            {marker.glyph}
          </text>
        </g>
      ))}

      {/* Crosshair. */}
      {hover ? (
        <g className="gm-chart-cross" pointerEvents="none">
          <line x1={hover.x} x2={hover.x} y1={plot.top} y2={plot.bottom} />
          <circle cx={hover.x} cy={hover.y} r={4} />
        </g>
      ) : null}
      {lastMinute >= 0 ? (
        <rect
          className="gm-chart-hit"
          height={plot.bottom - plot.top}
          onPointerLeave={() => onHover(null)}
          onPointerMove={(event) => onHover(minuteAt(event))}
          width={plot.right - plot.left}
          x={plot.left}
          y={plot.top}
        />
      ) : null}
    </svg>
  );
}

/**
 * Radiant's win chance under the lead chart, on its minute axis: green above the 50 % line, red below. It follows the
 * pointer like the lead chart and shares its hover minute; keyboard reading is on the lead chart, whose readout has the
 * win chance too, and the table holds every value.
 */
function WinProbabilityStrip({
  chart,
  hoverMinute,
  ids,
  label,
  onHover
}: Readonly<{
  chart: WinProbabilityChart;
  hoverMinute: number | null;
  ids: { above: string; below: string };
  label: string;
  onHover: (minute: number | null) => void;
}>) {
  const { plot } = chart;
  const hoverX = hoverMinute !== null ? minuteX(hoverMinute, plot, chart.maxMinute) : null;
  const hoverY = hoverMinute !== null ? (chart.points[hoverMinute]?.y ?? null) : null;

  function minuteAt(event: PointerEvent<SVGRectElement>) {
    const svg = event.currentTarget.ownerSVGElement;

    if (!svg) {
      return null;
    }

    const box = svg.getBoundingClientRect();
    const x = ((event.clientX - box.left) / box.width) * chart.width;
    return nearestPoint(chart.points, x)?.minute ?? null;
  }

  return (
    <svg aria-label={label} className="gm-chart gm-wp-chart" role="img" viewBox={`0 0 ${chart.width} ${chart.height}`}>
      <defs>
        <clipPath id={ids.above}>
          <rect height={Math.max(0, chart.midY - plot.top)} width={plot.right - plot.left} x={plot.left} y={plot.top} />
        </clipPath>
        <clipPath id={ids.below}>
          <rect height={Math.max(0, plot.bottom - chart.midY)} width={plot.right - plot.left} x={plot.left} y={chart.midY} />
        </clipPath>
      </defs>

      <rect className="gm-chart-plot" height={plot.bottom - plot.top} width={plot.right - plot.left} x={plot.left} y={plot.top} />

      {/* 0–100 % scale with the 50 % line. */}
      {chart.yTicks.map((tick) => (
        <g key={`y-${tick.value}`}>
          <line
            className={classNames("gm-chart-grid", tick.value === 50 && "is-zero")}
            x1={plot.left}
            x2={plot.right}
            y1={tick.position}
            y2={tick.position}
          />
          {tick.label ? (
            <text className="gm-chart-tick" dominantBaseline="middle" textAnchor="end" x={plot.left - 8} y={tick.position}>
              {tick.label}
            </text>
          ) : null}
        </g>
      ))}
      <text className="gm-chart-side-label is-radiant" x={plot.left + 8} y={plot.top + 14}>
        Radiant favored
      </text>
      <text className="gm-chart-side-label is-dire" x={plot.left + 8} y={plot.bottom - 8}>
        Dire favored
      </text>

      {/* Radiant's chance: green above 50 %, red below. */}
      <path className="gm-chart-area is-radiant" clipPath={`url(#${ids.above})`} d={chart.areaPath} />
      <path className="gm-chart-area is-dire" clipPath={`url(#${ids.below})`} d={chart.areaPath} />
      <path className="gm-chart-line" d={chart.linePath} />

      {/* The lead chart's minute axis. */}
      {chart.xTicks.map((tick) => (
        <g key={`x-${tick.value}`}>
          <line className="gm-chart-xtick" x1={tick.position} x2={tick.position} y1={plot.bottom} y2={plot.bottom + 4} />
          <text className="gm-chart-tick is-x" textAnchor="middle" x={tick.position} y={chart.height - 6}>
            {tick.label}
          </text>
        </g>
      ))}

      {hoverX !== null ? (
        <g className="gm-chart-cross" pointerEvents="none">
          <line x1={hoverX} x2={hoverX} y1={plot.top} y2={plot.bottom} />
          {hoverY !== null ? <circle cx={hoverX} cy={hoverY} r={4} /> : null}
        </g>
      ) : null}
      <rect
        className="gm-chart-hit"
        height={plot.bottom - plot.top}
        onPointerLeave={() => onHover(null)}
        onPointerMove={(event) => onHover(minuteAt(event))}
        width={plot.right - plot.left}
        x={plot.left}
        y={plot.top}
      />
    </svg>
  );
}

/** The strip with its label and an info button that says what the estimate is based on. */
function WinProbability({
  chart,
  hoverMinute,
  ids,
  line,
  onHover
}: Readonly<{
  chart: WinProbabilityChart;
  hoverMinute: number | null;
  ids: { above: string; below: string };
  line: GameWinProbability;
  onHover: (minute: number | null) => void;
}>) {
  return (
    <div className="gm-wp">
      <p className="gm-wp-head">
        <span className="gm-wp-label">{winProbabilityLabel()}</span>
        <button aria-label={WIN_PROBABILITY_HINT} className="gm-wp-info" data-tip={WIN_PROBABILITY_HINT} type="button">
          <Info aria-hidden="true" size={13} />
        </button>
      </p>
      <WinProbabilityStrip
        chart={chart}
        hoverMinute={hoverMinute}
        ids={ids}
        label={winProbabilitySummary(line)}
        onHover={onHover}
      />
    </div>
  );
}

function TimelineBody({ game, timeline }: Readonly<{ game: PublicGame; timeline: GameTimelineData }>) {
  const [series, setSeries] = useState<TimelineSeries>("gold");
  const [hoverMinute, setHoverMinute] = useState<number | null>(null);
  const wrapRef = useRef<HTMLDivElement | null>(null);
  const width = useElementWidth(wrapRef, DEFAULT_WIDTH);
  // React's ids contain characters that url(#…) references do not accept.
  const baseId = `gm${useId().replace(/[^a-zA-Z0-9_-]/g, "")}`;
  const ids = {
    above: `${baseId}-above`,
    below: `${baseId}-below`,
    desc: `${baseId}-desc`,
    title: `${baseId}-title`
  };
  const winIds = { above: `${baseId}-wp-above`, below: `${baseId}-wp-below` };
  const winLine = timeline.winProbability;

  const chart = useMemo(
    () =>
      buildTimelineChart(timeline, game.objectives, game.players, game.durationSeconds, {
        compact: width < 600,
        series,
        width
      }),
    [game.durationSeconds, game.objectives, game.players, series, timeline, width]
  );
  const summary = useMemo(() => timelineSummary(timeline, series, game.objectives), [game.objectives, series, timeline]);
  // Built on the lead chart's axis; the axis does not depend on the curve, so switching it does not move the strip.
  const winChart = useMemo(
    () => (winLine ? buildWinProbabilityChart(winLine, chart, { compact: chart.width < 600 }) : null),
    [chart, winLine]
  );
  const minutes = Math.max(timeline.radiantGoldAdv.length, timeline.radiantXpAdv.length);

  return (
    <div className="gm-timeline">
      <div className="gm-timeline-bar">
        <div aria-label="Curve" className="ui-segmented gm-small-segmented" role="group">
          {(Object.keys(SERIES_LABELS) as TimelineSeries[]).map((key) => (
            <button
              aria-pressed={series === key}
              className={classNames("ui-segment", series === key && "is-active")}
              key={key}
              onClick={() => setSeries(key)}
              type="button"
            >
              {SERIES_LABELS[key]}
            </button>
          ))}
        </div>
        <ul aria-label="Legend" className="gm-legend">
          <li>
            <span aria-hidden="true" className="gm-legend-swatch is-radiant" />
            Radiant ahead (above zero)
          </li>
          <li>
            <span aria-hidden="true" className="gm-legend-swatch is-dire" />
            Dire ahead (below zero)
          </li>
          <li>
            <span aria-hidden="true" className="gm-legend-swatch is-band" />
            Teamfight
          </li>
          <li>
            <span aria-hidden="true" className="gm-legend-dot" />
            Kill, on the killer&apos;s side
          </li>
          <li>
            <span aria-hidden="true" className="gm-legend-glyph">
              T
            </span>
            Objectives: T tower, B barracks, A Ancient, R Roshan, Ag Aegis, Tm Tormentor, FB first blood
          </li>
        </ul>
      </div>

      <p aria-live="polite" className="gm-readout">
        {hoverMinute !== null
          ? minuteReadout(timeline, hoverMinute)
          : winChart
            ? "Point at the charts, or focus the lead chart and use the arrow keys, to read a minute."
            : "Point at the chart, or focus it and use the arrow keys, to read a minute."}
      </p>

      <div className="gm-chart-wrap" ref={wrapRef}>
        <Chart chart={chart} hoverMinute={hoverMinute} ids={ids} onHover={setHoverMinute} series={series} summary={summary} />
        {winChart && winLine ? (
          <WinProbability chart={winChart} hoverMinute={hoverMinute} ids={winIds} line={winLine} onHover={setHoverMinute} />
        ) : null}
      </div>

      <p className="ui-muted gm-chart-note">
        {series === "gold"
          ? "Gold lead is the difference in gold earned (not net worth): the replay data has no net worth per minute."
          : "XP lead is the difference in experience."}
        {chart.unplacedObjectives > 0
          ? ` ${chart.unplacedObjectives} ${chart.unplacedObjectives === 1 ? "objective has" : "objectives have"} no known side and ${chart.unplacedObjectives === 1 ? "is" : "are"} not drawn.`
          : null}
      </p>

      {minutes > 0 ? (
        <details className="gm-details">
          <summary>{winLine ? "Show the leads and win chance per minute as a table" : "Show the leads per minute as a table"}</summary>
          <div className="gm-scroll gm-minutes-scroll">
            <table className="ui-table gm-table gm-minutes-table">
              <thead>
                <tr>
                  <th className="ui-num" scope="col">
                    Minute
                  </th>
                  <th className="ui-num" scope="col">
                    Gold lead (Radiant)
                  </th>
                  <th className="ui-num" scope="col">
                    XP lead (Radiant)
                  </th>
                  {winLine ? (
                    <th className="ui-num gm-hide-xs" scope="col">
                      Radiant win %
                    </th>
                  ) : null}
                </tr>
              </thead>
              <tbody>
                {Array.from({ length: minutes }, (_, minute) => (
                  <tr key={minute}>
                    <th className="ui-num" scope="row">
                      {formatGameClock(minute * 60)}
                    </th>
                    <td className="ui-num">{formatSigned(timeline.radiantGoldAdv[minute] ?? null)}</td>
                    <td className="ui-num">{formatSigned(timeline.radiantXpAdv[minute] ?? null)}</td>
                    {winLine ? <td className="ui-num gm-hide-xs">{formatWinChance(winLine.radiant[minute] ?? null)}</td> : null}
                  </tr>
                ))}
              </tbody>
            </table>
          </div>
          {winLine ? (
            <p className="ui-muted gm-narrow-note-xs">The win chance column is hidden on a narrow screen; the strip above shows it.</p>
          ) : null}
        </details>
      ) : null}
    </div>
  );
}

/** Gold or XP lead per minute with teamfights, kills and objectives; "Not parsed" without a timeline. */
export function GameTimeline({ game }: Readonly<{ game: PublicGame }>) {
  return (
    <GameSection id="timeline" notParsed={game.timeline === null} title="Timeline">
      {game.timeline ? (
        <TimelineBody game={game} timeline={game.timeline} />
      ) : (
        <NotParsed>
          This game has no per-minute data, so there is no gold or XP graph, no kill log and no teamfights.
        </NotParsed>
      )}
    </GameSection>
  );
}

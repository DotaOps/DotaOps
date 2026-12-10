import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { fullGameJson } from "./public-game-fixtures.ts";
import { mapPublicGame } from "./public-game-parse.ts";
import { buildTimelineChart, nearestPoint } from "./public-game-timeline.ts";
import {
  buildWinProbabilityChart,
  formatWinChance,
  winChanceText,
  winProbabilityLabel,
  winProbabilityPaths,
  winProbabilitySummary,
  type WinProbabilityPoint
} from "./public-game-win-probability.ts";

function game() {
  const mapped = mapPublicGame(fullGameJson());
  assert.ok(mapped.timeline?.winProbability);
  return { ...mapped, line: mapped.timeline.winProbability, timeline: mapped.timeline };
}

function leadChart(width = 1000, compact = false) {
  const { durationSeconds, objectives, players, timeline } = game();
  return buildTimelineChart(timeline, objectives, players, durationSeconds, { compact, series: "gold", width });
}

describe("buildWinProbabilityChart", () => {
  it("shares the lead chart's width and minute axis", () => {
    const { line } = game();
    const lead = leadChart();
    const chart = buildWinProbabilityChart(line, lead);

    assert.equal(chart.width, lead.width);
    assert.equal(chart.plot.left, lead.plot.left);
    assert.equal(chart.plot.right, lead.plot.right);
    assert.deepEqual(chart.xTicks, lead.xTicks);
    assert.equal(chart.points.length, 41);
    chart.points.forEach((point, minute) => assert.equal(point.x, lead.points[minute].x, `minute ${minute}`));
  });

  it("puts 100 % at the top, 50 % in the middle and 0 % at the bottom", () => {
    const { line } = game();
    const chart = buildWinProbabilityChart(line, leadChart());

    assert.equal(chart.midY, (chart.plot.top + chart.plot.bottom) / 2);
    assert.deepEqual(
      chart.yTicks.map((tick) => tick.label),
      ["100%", "", "50%", "", "0%"]
    );
    assert.equal(chart.yTicks[0].position, chart.plot.top);
    assert.equal(chart.yTicks[4].position, chart.plot.bottom);
    assert.ok(chart.height > chart.plot.bottom);

    for (const point of chart.points) {
      assert.ok(point.y !== null && point.y >= chart.plot.top && point.y <= chart.plot.bottom, `y ${point.y}`);
    }
  });

  it("draws Radiant favored above the 50 % line and Dire favored below", () => {
    const { line } = game();
    const chart = buildWinProbabilityChart(line, leadChart());

    // Minute 11: Radiant 43.28 %. Minute 40: Radiant 99.15 %.
    assert.ok((chart.points[11].y ?? 0) > chart.midY);
    assert.ok((chart.points[40].y ?? Infinity) < chart.midY);
    assert.ok(chart.linePath.startsWith(`M${chart.plot.left} `));
    assert.equal(chart.areaPath.split("Z").length - 1, 1);
  });

  it("has the lead chart's plot height, shorter on a narrow chart", () => {
    const { line } = game();
    const lead = leadChart();
    const narrowLead = leadChart(343, true);
    const wide = buildWinProbabilityChart(line, lead);
    const narrow = buildWinProbabilityChart(line, narrowLead, { compact: true });

    assert.equal(wide.plot.bottom - wide.plot.top, lead.plot.bottom - lead.plot.top);
    assert.equal(narrow.plot.bottom - narrow.plot.top, narrowLead.plot.bottom - narrowLead.plot.top);
    assert.equal(narrow.width, 343);
    assert.ok(narrow.height < wide.height);
    assert.ok(narrow.points.every((point) => point.x <= narrow.plot.right));
  });

  it("leaves gaps where a minute has no value", () => {
    const chart = buildWinProbabilityChart({ modelVersion: "wp-2026-1", radiant: [50, 55, null, 60, null, 70] }, leadChart());

    assert.equal(chart.points[2].y, null);
    assert.equal(chart.points[2].value, null);
    // Three runs: minutes 0–1, minute 3 alone, minute 5 alone.
    assert.equal(chart.linePath.match(/M/g)?.length, 3);
    assert.equal(chart.areaPath.match(/Z/g)?.length, 3);
  });

  it("follows the pointer to the nearest minute", () => {
    const { line } = game();
    const chart = buildWinProbabilityChart(line, leadChart());

    assert.equal(nearestPoint(chart.points, chart.points[17].x + 2)?.minute, 17);
    assert.equal(nearestPoint(chart.points, 0)?.minute, 0);
  });
});

describe("winProbabilityPaths", () => {
  const point = (minute: number, y: number | null): WinProbabilityPoint => ({
    minute,
    value: y === null ? null : 100 - y,
    x: 10 + minute * 10,
    y
  });

  it("draws one line and one closed area through the 50 % line", () => {
    const paths = winProbabilityPaths([point(0, 50), point(1, 40), point(2, 60)], 50);

    assert.equal(paths.linePath, "M10 50 L20 40 L30 60");
    assert.equal(paths.areaPath, "M10 50 L10 50 L20 40 L30 60 L30 50 Z");
  });

  it("breaks at gaps and draws a lone minute as a dot", () => {
    const paths = winProbabilityPaths([point(0, 50), point(1, 40), point(2, null), point(3, 30)], 50);

    assert.equal(paths.linePath, "M10 50 L20 40 M40 30 L40 30");
    assert.equal(paths.areaPath, "M10 50 L10 50 L20 40 L20 50 Z M40 50 L40 30 L40 50 Z");
  });

  it("is empty without values", () => {
    assert.deepEqual(winProbabilityPaths([point(0, null)], 50), { areaPath: "", linePath: "" });
    assert.deepEqual(winProbabilityPaths([], 50), { areaPath: "", linePath: "" });
  });
});

describe("win chance text", () => {
  it("formats a chance with one decimal and never as certain", () => {
    assert.equal(formatWinChance(63.42), "63.4");
    assert.equal(formatWinChance(63.47), "63.5");
    assert.equal(formatWinChance(50), "50.0");
    assert.equal(formatWinChance(99.94), "99.9");
    assert.equal(formatWinChance(99.96), ">99.9");
    assert.equal(formatWinChance(100), ">99.9");
    assert.equal(formatWinChance(0.04), "<0.1");
    assert.equal(formatWinChance(0), "<0.1");
    assert.equal(formatWinChance(null), "—");
  });

  it("names the favored side, with Dire's chance as 100 minus Radiant's", () => {
    assert.equal(winChanceText(63.42), "Radiant win chance 63.4%");
    assert.equal(winChanceText(36.58), "Dire win chance 63.4%");
    assert.equal(winChanceText(41.96), "Dire win chance 58.0%");
    assert.equal(winChanceText(99.97), "Radiant win chance >99.9%");
    assert.equal(winChanceText(0.02), "Dire win chance >99.9%");
  });

  it("calls a chance that shows as 50.0 even", () => {
    assert.equal(winChanceText(50), "Win chance 50.0% each");
    assert.equal(winChanceText(50.03), "Win chance 50.0% each");
    assert.equal(winChanceText(49.97), "Win chance 50.0% each");
  });

  it("has a dash for a missing minute", () => {
    assert.equal(winChanceText(null), "Win chance —");
  });

  it("labels the line as a DotaOps model with its version", () => {
    assert.equal(winProbabilityLabel(game().line), "Win chance · DotaOps model (wp-2026-1)");
  });
});

describe("winProbabilitySummary", () => {
  it("says what the line is and reads its high points", () => {
    const summary = winProbabilitySummary(game().line);

    assert.match(summary, /estimated by DotaOps from the gold and XP lead and objectives/);
    assert.doesNotMatch(summary, /wp-2026-1/);
    assert.match(summary, /Radiant's highest: 99\.\d% at 40:00\./);
    assert.match(summary, /Dire's highest: 56\.7% at 11:00\./);
    assert.match(summary, /At 40:00: Radiant win chance 99\.\d%\./);
  });

  it("handles a side that was never favored, and gaps", () => {
    const summary = winProbabilitySummary({ modelVersion: "wp-2026-1", radiant: [50, 58.5, null, 72.25, null] });

    assert.match(summary, /Radiant's highest: 72\.3% at 3:00\./);
    assert.match(summary, /Dire was never favored\./);
    assert.match(summary, /At 3:00: Radiant win chance 72\.3%\./);
  });

  it("handles a line without values", () => {
    assert.match(winProbabilitySummary({ modelVersion: "wp-2026-1", radiant: [null] }), /No values\.$/);
  });
});

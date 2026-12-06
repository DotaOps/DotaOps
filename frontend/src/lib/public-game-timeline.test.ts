import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { fullGameJson } from "./public-game-fixtures.ts";
import { mapPublicGame } from "./public-game-parse.ts";
import {
  TIMELINE_MARGIN_LEFT,
  buildTimelineChart,
  killSide,
  killTitle,
  leadText,
  minuteTickStep,
  minuteX,
  nearestPoint,
  niceYScale,
  objectiveTitle,
  stackLevels,
  teamfightTitle,
  timelineSummary
} from "./public-game-timeline.ts";

function game() {
  const mapped = mapPublicGame(fullGameJson());
  assert.ok(mapped.timeline);
  return { ...mapped, timeline: mapped.timeline };
}

describe("stackLevels", () => {
  it("stacks markers that are too close and reuses free levels", () => {
    assert.deepEqual(stackLevels([0, 2, 4, 20, 21], 8, 4), [0, 1, 2, 0, 1]);
  });

  it("puts overflow on the level that freed up first", () => {
    assert.deepEqual(stackLevels([0, 1, 2, 3], 8, 2), [0, 1, 0, 1]);
  });

  it("handles no markers", () => {
    assert.deepEqual(stackLevels([], 8, 4), []);
  });
});

describe("scales", () => {
  it("picks a symmetric y range with at most three ticks per side", () => {
    assert.deepEqual(niceYScale(14400), { step: 5000, yMax: 15000 });
    assert.deepEqual(niceYScale(1680), { step: 1000, yMax: 2000 });
    assert.deepEqual(niceYScale(0), { step: 250, yMax: 250 });
    assert.deepEqual(niceYScale(60000), { step: 20000, yMax: 60000 });
  });

  it("spaces minute ticks at least 56px apart", () => {
    assert.equal(minuteTickStep(25), 5);
    assert.equal(minuteTickStep(6), 10);
    assert.equal(minuteTickStep(100), 1);
  });
});

describe("buildTimelineChart", () => {
  it("draws one point per minute inside the plot, with the zero line in the middle", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });

    assert.equal(chart.width, 1000);
    assert.equal(chart.points.length, 41);
    assert.equal(chart.points[0].x, TIMELINE_MARGIN_LEFT);
    assert.equal(chart.zeroY, (chart.plot.top + chart.plot.bottom) / 2);
    assert.equal(chart.points[0].y, chart.zeroY);

    for (const point of chart.points) {
      assert.ok(point.x >= chart.plot.left && point.x <= chart.plot.right, `x ${point.x}`);
      assert.ok(point.y >= chart.plot.top && point.y <= chart.plot.bottom, `y ${point.y}`);
    }

    // Radiant ahead is above the zero line (smaller y), Dire ahead below.
    assert.ok(chart.points[40].y < chart.zeroY);
    assert.ok(chart.points[10].y > chart.zeroY);
    assert.ok(chart.linePath.startsWith(`M${TIMELINE_MARGIN_LEFT} `));
    assert.ok(chart.areaPath.endsWith("Z"));
  });

  it("covers the whole game: the duration is longer than the last full minute", () => {
    const { objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, 2465, { series: "gold", width: 1000 });

    assert.ok(Math.abs(chart.maxMinute - 2465 / 60) < 1e-9);
    assert.ok(chart.points[40].x < chart.plot.right);
  });

  it("labels the axes", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });

    assert.deepEqual(
      chart.xTicks.map((tick) => tick.label),
      ["0:00", "5:00", "10:00", "15:00", "20:00", "25:00", "30:00", "35:00", "40:00"]
    );
    assert.deepEqual(
      chart.yTicks.map((tick) => tick.label),
      ["−15k", "−10k", "−5k", "0", "+5k", "+10k", "+15k"]
    );
  });

  it("uses fewer minute ticks on a narrow chart", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { compact: true, series: "gold", width: 343 });

    assert.equal(chart.width, 343);
    assert.ok(chart.xTicks.length <= 6);
    for (let index = 1; index < chart.xTicks.length; index += 1) {
      assert.ok(chart.xTicks[index].position - chart.xTicks[index - 1].position >= 56);
    }
  });

  it("puts Radiant kills above the plot and Dire kills below, colored by the killer's side", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });
    const radiant = chart.kills.filter((kill) => kill.side === "RADIANT");
    const dire = chart.kills.filter((kill) => kill.side === "DIRE");

    assert.equal(radiant.length, 5);
    assert.equal(dire.length, 2);
    assert.ok(radiant.every((kill) => kill.y < chart.plot.top));
    assert.ok(dire.every((kill) => kill.y > chart.plot.bottom));
    // Four Radiant kills within four seconds stack instead of overlapping.
    const fight = radiant.filter((kill) => kill.x > 500);
    assert.equal(new Set(fight.map((kill) => kill.y)).size, fight.length);
  });

  it("places objectives by the side that gained them and leaves out those without a side", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });

    assert.equal(chart.objectives.length, 7);
    assert.equal(chart.unplacedObjectives, 1);
    assert.ok(chart.objectives.filter((marker) => marker.side === "RADIANT").every((marker) => marker.y < chart.plot.top));
    assert.ok(chart.objectives.filter((marker) => marker.side === "DIRE").every((marker) => marker.y > chart.plot.bottom));
    assert.ok(chart.lanes.radiantObjectives && chart.lanes.radiantKills);
    assert.ok(chart.lanes.radiantObjectives.bottom <= chart.lanes.radiantKills.top);
  });

  it("draws teamfight bands from start to end", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });

    assert.equal(chart.bands.length, 1);
    assert.ok(chart.bands[0].width >= 2);
    assert.ok(chart.bands[0].x > chart.plot.left);
  });

  it("switches to the XP curve", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const gold = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });
    const xp = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "xp", width: 1000 });

    assert.notEqual(gold.linePath, xp.linePath);
    assert.equal(xp.points[40].value, (40 - 12) * 450);
  });

  it("places minutes with minuteX, which other charts share", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });

    for (const point of chart.points) {
      assert.equal(point.x, minuteX(point.minute, chart.plot, chart.maxMinute));
    }
    // Past the axis, a minute sits on the right edge.
    assert.equal(minuteX(chart.maxMinute + 5, chart.plot, chart.maxMinute), chart.plot.right);
  });

  it("has no line without a curve, and no lanes without markers", () => {
    const chart = buildTimelineChart(
      { kills: [], radiantGoldAdv: [], radiantXpAdv: [], teamfights: [], winProbability: null },
      [],
      [],
      null,
      { series: "gold", width: 600 }
    );

    assert.equal(chart.linePath, "");
    assert.equal(chart.areaPath, "");
    assert.equal(chart.points.length, 0);
    assert.equal(chart.lanes.radiantKills, null);
    assert.equal(chart.lanes.direObjectives, null);
    assert.ok(chart.height > 0);
  });
});

describe("marker text", () => {
  it("names killer and victim, with an unlinked player as the hero only", () => {
    const { players } = game();

    assert.equal(
      killTitle({ killerSlot: 1, timeSeconds: 83, victimSlot: 132 }, players),
      "1:23 · Radiant kill: Invoker (Mid Two) killed Lion"
    );
    assert.equal(
      killTitle({ killerSlot: 4, timeSeconds: 1244, victimSlot: null }, players),
      "20:44 · Radiant kill: Crystal Maiden (Hard Five) killed an unknown hero"
    );
  });

  it("decides the kill side from the killer, else from the victim", () => {
    assert.equal(killSide({ killerSlot: 130, timeSeconds: 0, victimSlot: 1 }), "DIRE");
    assert.equal(killSide({ killerSlot: null, timeSeconds: 0, victimSlot: 1 }), "DIRE");
    assert.equal(killSide({ killerSlot: null, timeSeconds: 0, victimSlot: null }), null);
  });

  it("describes objectives and teamfights", () => {
    const { objectives, players, timeline } = game();

    assert.equal(objectiveTitle(objectives[1], players), "10:10 · Radiant destroyed Dire tier 1 top tower");
    assert.equal(objectiveTitle(objectives[4], players), "20:52 · Radiant took the Aegis: Anti-Mage (Carry One)");
    assert.equal(objectiveTitle(objectives[6], players), "21:40 · Unknown side killed a Tormentor");
    assert.equal(
      teamfightTitle(timeline.teamfights[0]),
      "Teamfight 20:30–21:00, 5 deaths. Gold swing: Radiant +3,400, Dire −2,100"
    );
  });
});

describe("reading the curve", () => {
  it("snaps to the nearest minute", () => {
    const { durationSeconds, objectives, players, timeline } = game();
    const chart = buildTimelineChart(timeline, objectives, players, durationSeconds, { series: "gold", width: 1000 });

    assert.equal(nearestPoint(chart.points, chart.points[12].x + 3)?.minute, 12);
    assert.equal(nearestPoint(chart.points, 0)?.minute, 0);
    assert.equal(nearestPoint([], 10), null);
  });

  it("says who leads", () => {
    assert.equal(leadText(3450), "Radiant +3,450");
    assert.equal(leadText(-1200), "Dire +1,200");
    assert.equal(leadText(0), "Even");
    assert.equal(leadText(null), "—");
  });

  it("summarizes the chart for screen readers", () => {
    const { objectives, timeline } = game();
    const summary = timelineSummary(timeline, "gold", objectives);

    assert.match(summary, /Radiant's largest lead: 15,000 at 40:00\./);
    assert.match(summary, /Dire's largest lead: 1,680 at 14:00\./);
    assert.match(summary, /Last minute: Radiant \+15,000\./);
    assert.match(summary, /5 Radiant and 2 Dire kills, 1 teamfight, 8 objectives\./);
  });
});

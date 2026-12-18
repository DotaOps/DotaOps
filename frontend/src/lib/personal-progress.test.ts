import assert from "node:assert/strict";
import { describe, it } from "node:test";

import { mapInsightFeed } from "./insight-parse.ts";
import { changeText, lineSegments, metricKeys, metricText, practiceNotes, reading, segmentDirection, seriesMean } from "./personal-progress.ts";

function group(games: number, deaths: number, farm: number) {
  const missing = { games: 0, value: null };
  return {
    from: "2026-03-01T10:00:00Z", to: "2026-03-14T20:00:00Z", games, wins: 3,
    deathsPerTen: { games, value: deaths }, lastHitsPerMinute: { games, value: farm },
    takedownsPerTen: missing, gpm: missing, xpm: missing, kda: missing
  };
}

describe("personal progress", () => {
  it("uses games rather than the number of months as the denominator", () => {
    const groups = [group(5, 1, 4), group(25, 2, 6)];
    assert.equal(seriesMean(groups.map((period) => reading(period, "winRate"))), 20);
    assert.equal(seriesMean(groups.map((period) => reading(period, "xpm"))), null);
    assert.equal(metricText("winRate", 0), "0.0%");
    assert.equal(metricText("lastHitsPerMinute", null), "—");
  });

  it("shows absolute changes against the preceding point only when both values are present", () => {
    assert.equal(changeText("winRate", 60, 50), "+10.0 percentage points");
    assert.equal(changeText("deathsPerTen", 1.15, 1.65), "-0.50");
    assert.equal(changeText("gpm", 420, 420), "No change");
    assert.equal(changeText("gpm", 420, null), null);
    assert.equal(changeText("gpm", null, 420), null);
    assert.equal(changeText("winRate", 0, undefined), null);
  });

  it("uses the opposite colour for deaths and never invents a direction across missing values", () => {
    for (const metric of metricKeys) {
      assert.equal(segmentDirection(metric, 5, 6), metric === "deathsPerTen" ? "improved" : "declined");
      assert.equal(segmentDirection(metric, 6, 5), metric === "deathsPerTen" ? "declined" : "improved");
      assert.equal(segmentDirection(metric, 0, 0), "steady");
      assert.equal(segmentDirection(metric, 0, null), undefined);
      assert.equal(segmentDirection(metric, null, 0), undefined);
      assert.equal(segmentDirection(metric, 1, undefined), undefined);
    }
    assert.equal(segmentDirection("gpm", 510.2, 510.1), "steady");
  });

  it("keeps hero records independent of confidence decisions and rejects incomplete samples", () => {
    const hero = { id: "h", games: 5, otherGames: 45, winRate: 0, otherWinRate: 60, avgKda: 0, otherAvgKda: 2.5 };
    const feed = mapInsightFeed({
      scope: { type: "PERSONAL" },
      personalStats: { heroComparisons: [
        hero, { ...hero, otherGames: 0 }, { ...hero, winRate: 101 }, { ...hero, avgKda: null }
      ] }
    });
    assert.equal(feed.insights.length, 0);
    assert.deepEqual(feed.personalStats?.heroComparisons, [{ ...hero, name: null, iconUrl: null }]);
    const legacy = mapInsightFeed({ scope: { type: "PERSONAL" }, personalStats: {} });
    assert.deepEqual(legacy.personalStats?.heroComparisons, []);
    assert.equal(mapInsightFeed({ scope: { type: "TEAM" }, personalStats: feed.personalStats }).personalStats, null);
  });

  it("treats fewer deaths as a gain and less farm as a drill, always comparing adjacent groups", () => {
    const notes = practiceNotes([group(6, 0, 0), group(6, 2, 5), group(6, 1.4, 3)]);
    assert.deepEqual(notes.map((note) => [note.metric, note.direction]), [
      ["deathsPerTen", "keep"], ["lastHitsPerMinute", "review"]
    ]);
    assert.equal(notes[0].before, 2);
    assert.equal(notes[1].now, 3);
    assert.deepEqual(practiceNotes([group(5, 1, 4), group(5, 1, 4)]).map((note) => note.direction), ["steady"]);
  });

  it("omits a verdict on small or patchy samples and leaves gaps in the chart", () => {
    assert.deepEqual(practiceNotes([group(5, 0, 4)]), []);
    assert.deepEqual(practiceNotes([group(4, 2, 0), group(5, 0, 4)]), []);
    const sparse = { ...group(20, 2, 3), deathsPerTen: { value: 2, games: 5 } };
    assert.deepEqual(practiceNotes([sparse, group(20, 0, 4)]).map((note) => note.metric), ["lastHitsPerMinute"]);
    assert.deepEqual(lineSegments([null, 1, 2, null, null, 0, 2]), [[1, 2], [5, 6]]);
  });

  it("separates heroes from overall results and rejects a sample exceeding the period size", () => {
    const overall = group(12, 1, 4);
    const hero = { ...group(5, 0, 5), gpm: { games: 6, value: 555 } };
    const stats = mapInsightFeed({
      scope: { type: "PERSONAL" },
      personalStats: {
        progress: { groups: [overall, { ...overall, to: "invalid" }] },
        mostPlayed: [{ id: "h", record: hero, progress: { months: [hero] } }]
      }
    }).personalStats;
    assert.equal(stats?.progress.groups.length, 1);
    assert.equal(stats?.progress.groups[0].deathsPerTen.value, 1);
    assert.equal(stats?.mostPlayed[0].progress.months[0].deathsPerTen.value, 0);
    assert.equal(stats?.mostPlayed[0].progress.months[0].gpm.value, null);
  });
});

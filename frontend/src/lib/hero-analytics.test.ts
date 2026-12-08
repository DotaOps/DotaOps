import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  formatHeroDelta,
  formatHeroMetric,
  heroAnalyticsApiPath,
  heroAnalyticsQuery,
  heroDisplayName,
  heroMetricLabel,
  metricOf,
  playedWindowText,
  sampleLabel,
  unknownHeroesText
} from "./hero-analytics-model.ts";
import { mapHeroAnalytics, mapHeroCatalog } from "./hero-analytics-parse.ts";

const HERO = "33333333-0000-4000-8000-000000000003";
const TEAM = "22222222-0000-4000-8000-000000000002";

function metricJson(key: string, value: number | null, games: number, sufficient = games >= 5) {
  return {
    coveragePct: games === 0 ? null : 100,
    firstPlayedAt: games === 0 ? null : "2026-11-01T18:00:00Z",
    games,
    key,
    lastPlayedAt: games === 0 ? null : "2026-11-20T18:00:00Z",
    sufficient,
    value
  };
}

function analyticsJson(): Record<string, unknown> {
  return {
    asOf: "2026-12-08T10:00:00Z",
    baseline: { games: 7, metrics: [metricJson("winRate", 57.14, 7), metricJson("gpm", 528.57, 7)] },
    coverage: {
      applicationLinkedGames: 6,
      failedImports: 0,
      games: 7,
      missingPlayedAtGames: 0,
      parsedGames: 2,
      pendingImports: 1,
      standaloneGames: 1,
      unknownHeroGames: 1,
      unknownOutcomeGames: 1
    },
    heroes: [
      {
        firstPlayedAt: "2026-11-01T18:00:00Z",
        games: 5,
        hero: { dotaHeroId: 1, iconUrl: "/heroes/am.png", id: HERO, name: "Anti-Mage", slug: "anti-mage", status: "ACTIVE" },
        lastPlayedAt: "2026-11-20T18:00:00Z",
        losses: 2,
        metrics: [metricJson("winRate", 60, 5), metricJson("gpm", 600, 5)],
        sufficient: true,
        usagePct: 71.43,
        wins: 3
      }
    ],
    minimumSample: 5,
    scope: { from: null, heroFilterId: null, selectedHeroId: HERO, teamId: TEAM, to: null, tournamentId: null },
    selected: {
      firstPlayedAt: "2026-11-01T18:00:00Z",
      games: 5,
      hero: { dotaHeroId: 1, iconUrl: "/heroes/am.png", id: HERO, name: "Anti-Mage", slug: "anti-mage", status: "ACTIVE" },
      lastPlayedAt: "2026-11-20T18:00:00Z",
      losses: 2,
      mastery: { basis: ["winRate", "gpm"], better: 2, reason: "2 of 10 compared metrics better than your average, 0 worse.", verdict: "STABLE", worse: 0 },
      metrics: [
        {
          baseline: metricJson("gpm", 528.57, 7),
          delta: 71.43,
          direction: "BETTER",
          hero: metricJson("gpm", 600, 5),
          higherIsBetter: true,
          key: "gpm"
        },
        {
          baseline: metricJson("towerDamage", 2000, 3, false),
          delta: null,
          direction: null,
          hero: metricJson("towerDamage", null, 0),
          higherIsBetter: true,
          key: "towerDamage"
        }
      ],
      outsideHeroFilter: false,
      recentForm: {
        changes: [],
        comparable: false,
        current: {
          avgDeaths: 4,
          avgGpm: 600,
          avgHeroDamage: null,
          avgXpm: 610,
          firstPlayedAt: "2026-11-01T18:00:00Z",
          games: 5,
          kda: 3.5,
          lastPlayedAt: "2026-11-20T18:00:00Z",
          losses: 2,
          results: ["W", "L", "W", "X", "L"],
          winRate: 60,
          wins: 3
        },
        games: [
          {
            assists: 10,
            context: "application",
            deaths: 2,
            dotaMatchId: 8123456789,
            durationSeconds: 2100,
            experiencePerMinute: 650,
            goldPerMinute: 700,
            heroDamage: null,
            kda: 9,
            kills: 8,
            matchGameId: "44444444-0000-4000-8000-000000000004",
            parsed: true,
            playedAt: "2026-11-20T18:00:00Z",
            tournamentName: "Winter Cup",
            won: true
          }
        ],
        previous: null,
        windowSize: 5
      },
      state: "OK",
      usagePct: 71.43,
      wins: 3
    },
    state: "PARTIAL",
    unknownHeroes: [{ dotaHeroId: 999123, games: 1 }],
    window: { firstPlayedAt: "2026-11-01T18:00:00Z", from: null, lastPlayedAt: "2026-11-21T18:00:00Z", to: null }
  };
}

describe("hero analytics query", () => {
  it("sends the data filters and the selection, and nothing empty", () => {
    assert.equal(heroAnalyticsQuery({}, null), "");
    assert.equal(
      heroAnalyticsQuery({ from: "2026-11-01T00:00:00.000Z", teamId: TEAM, tournamentId: " " }, HERO),
      `?from=2026-11-01T00%3A00%3A00.000Z&teamId=${TEAM}&selectedHeroId=${HERO}`
    );
    assert.equal(heroAnalyticsApiPath({}, HERO), `/me/analytics/heroes/v2?selectedHeroId=${HERO}`);
  });

  it("never sends a hero filter: the selection only picks the detail", () => {
    const query = heroAnalyticsQuery({ teamId: TEAM }, HERO);
    assert.ok(!query.includes("heroId="));
    assert.ok(!query.includes("heroFilterId="));
  });
});

describe("mapHeroAnalytics", () => {
  it("maps the table, the baseline, the detail and the diagnostics", () => {
    const analytics = mapHeroAnalytics(analyticsJson());

    assert.equal(analytics.state, "PARTIAL");
    assert.equal(analytics.coverage.unknownHeroGames, 1);
    assert.equal(analytics.baseline.games, 7);
    assert.equal(metricOf(analytics.baseline.metrics, "gpm").value, 528.57);
    assert.equal(analytics.heroes[0].hero.name, "Anti-Mage");
    assert.equal(analytics.heroes[0].usagePct, 71.43);
    assert.deepEqual(analytics.unknownHeroes, [{ dotaHeroId: 999123, games: 1 }]);
    assert.equal(analytics.scope.selectedHeroId, HERO);
    assert.equal(analytics.scope.heroFilterId, null);

    const selected = analytics.selected;
    assert.ok(selected);
    assert.equal(selected.mastery?.verdict, "STABLE");
    assert.equal(selected.metrics[0].direction, "BETTER");
    assert.equal(selected.metrics[1].hero.value, null, "missing stays missing, never 0");
    assert.equal(selected.metrics[1].direction, null);
    assert.deepEqual(selected.recentForm.current?.results, ["W", "L", "W", "L"], "an unknown result letter is dropped");
    assert.equal(selected.recentForm.current?.avgHeroDamage, null);
    assert.equal(selected.recentForm.games[0].dotaMatchId, "8123456789");
    assert.equal(selected.recentForm.games[0].heroDamage, null);
  });

  it("keeps a never-played hero as an empty detail without a verdict", () => {
    const json = analyticsJson();
    json.selected = {
      games: 0,
      hero: { dotaHeroId: 2, id: HERO, name: "Axe", status: "ACTIVE" },
      losses: 0,
      mastery: { verdict: "STRONG" },
      metrics: [],
      recentForm: { changes: [], comparable: false, current: null, games: [], previous: null, windowSize: 5 },
      state: "EMPTY",
      wins: 0
    };

    const selected = mapHeroAnalytics(json).selected;
    assert.equal(selected?.state, "EMPTY");
    assert.equal(selected?.mastery, null, "a verdict on a hero without games is not shown");
    assert.equal(selected?.recentForm.current, null);
  });

  it("reads wrong types as missing and an unknown status as UNKNOWN", () => {
    const json = analyticsJson();
    json.heroes = [{ games: "x", hero: { id: null, status: "RETIRED" }, metrics: [{ key: "gpm", value: "abc" }, { value: 3 }] }];
    json.selected = null;

    const analytics = mapHeroAnalytics(json);
    assert.equal(analytics.heroes[0].games, 0);
    assert.equal(analytics.heroes[0].hero.status, "UNKNOWN");
    assert.equal(analytics.heroes[0].metrics.length, 1, "a metric without a key is dropped");
    assert.equal(analytics.heroes[0].metrics[0].value, null);
    assert.equal(analytics.selected, null);
  });

  it("rejects an answer that is not hero analytics", () => {
    assert.throws(() => mapHeroAnalytics(null));
    assert.throws(() => mapHeroAnalytics({ heroes: "none" }));
  });
});

describe("mapHeroCatalog", () => {
  it("keeps heroes with an id and a name, by name", () => {
    const catalog = mapHeroCatalog([
      { heroId: "b", localizedName: "Zeus", dotaHeroId: 22, imageUrl: "/z.png" },
      { heroId: "a", localizedName: "Axe", dotaHeroId: 2, iconUrl: "/a.png" },
      { heroId: null, localizedName: "Nobody" },
      { heroId: "c", name: null }
    ]);
    assert.deepEqual(
      catalog.map((hero) => [hero.id, hero.name, hero.iconUrl]),
      [
        ["a", "Axe", "/a.png"],
        ["b", "Zeus", "/z.png"]
      ]
    );
  });
});

describe("hero analytics texts", () => {
  it("formats values and differences per metric", () => {
    assert.equal(formatHeroMetric("winRate", 60), "60.0%");
    assert.equal(formatHeroMetric("kda", 3.456), "3.46");
    assert.equal(formatHeroMetric("heroDamage", 18250.4), "18,250");
    assert.equal(formatHeroMetric("deaths", 4.25), "4.3");
    assert.equal(formatHeroMetric("gpm", null), "—");
    assert.equal(formatHeroDelta("winRate", 5.04), "+5.0 pp");
    assert.equal(formatHeroDelta("gpm", -40.2), "−40");
    assert.equal(formatHeroDelta("kda", 0.001), "±0.00");
    assert.equal(formatHeroDelta("kda", null), "—");
    assert.equal(heroMetricLabel("towerDamage"), "Tower damage");
    assert.equal(heroMetricLabel("stunSeconds"), "Stun seconds");
  });

  it("labels every metric with its sample, and too few games as such", () => {
    const enough = sampleLabel({ ...metricJson("gpm", 600, 5) }, 5);
    assert.equal(enough.insufficient, false);
    assert.equal(enough.short, "5 games");
    assert.match(enough.title, /5 games, 100% of the games, Nov 1, 2026 – Nov 20, 2026\./);

    const few = sampleLabel({ ...metricJson("towerDamage", 2000, 3, false), coveragePct: 60 }, 5);
    assert.equal(few.insufficient, true);
    assert.equal(few.short, "3 games · too few");
    assert.match(few.title, /60% of the games.*At least 5 are needed/);

    const none = sampleLabel({ ...metricJson("towerDamage", null, 0) }, 5);
    assert.equal(none.insufficient, true);
    assert.equal(none.short, "no data");
  });

  it("names unknown heroes and explains the unknown references", () => {
    assert.equal(heroDisplayName({ dotaHeroId: 999123, name: null }), "Unknown hero (Dota id 999123)");
    assert.equal(heroDisplayName({ dotaHeroId: null, name: null }), "Unknown hero");
    assert.equal(unknownHeroesText([]), null);
    assert.match(
      unknownHeroesText([
        { dotaHeroId: 999123, games: 2 },
        { dotaHeroId: null, games: 1 }
      ]) ?? "",
      /^3 games in this scope have a hero DotaOps doesn't know: Dota id 999123 \(2 games\), no hero id \(1 game\)\./
    );
  });

  it("writes a played window as one day or a range", () => {
    assert.equal(playedWindowText(null, null), null);
    assert.equal(playedWindowText("2026-11-01T10:00:00Z", "2026-11-01T22:00:00Z"), "Nov 1, 2026");
    assert.equal(playedWindowText("2026-11-01T10:00:00Z", "2026-11-20T10:00:00Z"), "Nov 1, 2026 – Nov 20, 2026");
  });
});

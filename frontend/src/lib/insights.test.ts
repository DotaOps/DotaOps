import assert from "node:assert/strict";
import { describe, it } from "node:test";

import {
  confidenceLabel,
  coverageText,
  insightDeltaText,
  insightHref,
  insightValueText,
  personalInsightsPath,
  populationText,
  sampleText,
  seriesInsightsPath,
  stabilityText,
  teamInsightsPath,
  tournamentInsightsPath,
  windowText,
  withheldText
} from "./insight-model.ts";
import { mapInsight, mapInsightFeed } from "./insight-parse.ts";

const INSIGHT = {
  baseline: { from: "2026-11-01T10:00:00Z", games: 15, label: "Your 15 games before them", to: "2026-11-20T10:00:00Z", value: 40.0 },
  confidence: {
    comparisons: 5,
    completenessFactor: 1.0,
    level: "HIGH",
    requiredZ: 2.33,
    sampleFactor: 1.0,
    score: 1.0,
    stabilityFactor: 1.0,
    test: "two-proportion",
    z: 3.3
  },
  coverage: { gamesInScope: 30, gamesWithValue: 30, ratio: 1.0 },
  delta: 33.3,
  direction: "HIGHER",
  id: "personal.recent-form:winRate:self",
  link: { id: null, slug: null, target: "PERSONAL_OVERVIEW" },
  metric: { key: "winRate", label: "Win rate", unit: "percent" },
  rule: { id: "personal.recent-form", version: 1 },
  sample: { baselineGames: 15, full: 15, games: 15, minimum: 5, standaloneGames: 2 },
  statement: "You won 11 of your last 15 games (73%), compared with 40% in the 15 games before them.",
  subject: { iconUrl: null, id: null, name: "You", slug: null, type: "SELF" },
  value: 73.3,
  window: { from: "2026-11-21T10:00:00Z", to: "2026-12-07T10:00:00Z" }
};

const FEED = {
  asOf: "2026-12-08T12:00:00Z",
  confidenceMethod: "confidence-v1",
  insights: [INSIGHT, { id: "broken", statement: "No confidence." }, "nonsense"],
  notEvaluated: [
    {
      detail: "Hero comparisons need a hero with at least 5 games and 5 games on other heroes.",
      games: 3,
      minimum: 5,
      reason: "NO_ELIGIBLE_SUBJECT",
      rule: { id: "personal.hero-vs-rest", version: 1 }
    },
    { rule: { id: "x", version: 1 } }
  ],
  population: { excludedGames: 2, firstPlayedAt: "2026-11-01T10:00:00Z", games: 30, lastPlayedAt: "2026-12-07T10:00:00Z", standaloneGames: 2 },
  ruleSet: "insights-v1",
  scope: { access: "self", id: "p1", linkage: "profile-linked", name: null, slug: null, type: "PERSONAL" },
  withheld: [
    {
      coverage: { gamesInScope: 30, gamesWithValue: 12, ratio: 0.4 },
      id: "personal.recent-form:gpm:self",
      metric: { key: "gpm", label: "Gold per minute", unit: "per_minute" },
      reason: "COVERAGE_TOO_LOW",
      requiredZ: 2.33,
      rule: { id: "personal.recent-form", version: 1 },
      sample: { baselineGames: 6, full: 15, games: 6, minimum: 5, standaloneGames: 0 },
      score: 0.4,
      subject: { name: "You", type: "SELF" },
      z: 4.1
    },
    { id: "broken", reason: "MADE_UP" }
  ]
};

describe("insight feed parsing", () => {
  it("keeps complete entries and drops malformed ones", () => {
    const feed = mapInsightFeed(FEED);

    assert.equal(feed.ruleSet, "insights-v1");
    assert.equal(feed.confidenceMethod, "confidence-v1");
    assert.equal(feed.scope.type, "PERSONAL");
    assert.equal(feed.scope.linkage, "profile-linked");
    assert.equal(feed.insights.length, 1);
    assert.equal(feed.withheld.length, 1);
    assert.equal(feed.notEvaluated.length, 1);
    assert.equal(feed.population.standaloneGames, 2);

    const [insight] = feed.insights;
    assert.equal(insight.confidence.level, "HIGH");
    assert.equal(insight.rule.version, 1);
    assert.equal(insight.sample.baselineGames, 15);
    assert.equal(insight.baseline.label, "Your 15 games before them");
    assert.equal(insight.link?.target, "PERSONAL_OVERVIEW");
  });

  it("needs an id, a statement, a rule, a metric and a confidence level", () => {
    assert.equal(mapInsight({ ...INSIGHT, statement: " " }), null);
    assert.equal(mapInsight({ ...INSIGHT, confidence: { ...INSIGHT.confidence, level: "LOW" } }), null);
    assert.equal(mapInsight({ ...INSIGHT, rule: null }), null);
    assert.equal(mapInsight({ ...INSIGHT, link: { target: "ELSEWHERE" } })?.link, null);
  });

  it("reads an empty answer as an empty feed", () => {
    const feed = mapInsightFeed(null);

    assert.deepEqual(feed.insights, []);
    assert.equal(feed.population.games, 0);
    assert.equal(feed.scope.type, null);
  });
});

describe("insight feed texts", () => {
  it("builds the four API paths", () => {
    assert.equal(personalInsightsPath({}), "/me/analytics/insights/v2");
    assert.equal(
      personalInsightsPath({ from: "2026-11-01T00:00:00.000Z", teamId: "t1", tournamentId: " " }),
      "/me/analytics/insights/v2?from=2026-11-01T00%3A00%3A00.000Z&teamId=t1"
    );
    assert.equal(teamInsightsPath("t 1", { tournamentId: "c1" }), "/teams/t%201/insights?tournamentId=c1");
    assert.equal(
      tournamentInsightsPath("c1", { fromDay: "2026-12-01", groupId: null, heroId: null, stage: "Playoffs", teamId: null, toDay: null }),
      "/public/tournaments/c1/insights?stage=Playoffs&from=2026-12-01T00%3A00%3A00Z"
    );
    assert.equal(seriesInsightsPath("m1"), "/public/matches/m1/insights");
  });

  it("formats values, differences, sample and coverage", () => {
    assert.equal(insightValueText(73.3, "percent"), "73.3%");
    assert.equal(insightValueText(2310.4, "per_minute"), "2,310");
    assert.equal(insightValueText(4.5, "ratio"), "4.50");
    assert.equal(insightValueText(null, "ratio"), "—");
    assert.equal(insightDeltaText(33.3, "percent"), "+33.3 pp");
    assert.equal(insightDeltaText(-1.5, "per_game"), "−1.50");
    assert.equal(insightDeltaText(420.2, "per_minute"), "+420");
    assert.equal(sampleText(mapInsight(INSIGHT)!), "15 games against 15");
    assert.equal(sampleText({ sample: { ...INSIGHT.sample, baselineGames: null, games: 1 } }), "1 game");
    assert.equal(coverageText({ gamesInScope: 30, gamesWithValue: 12, ratio: 0.4 }), "12 of 30 games have the value (40%)");
    assert.equal(confidenceLabel("MEDIUM"), "Medium confidence");
  });

  it("describes the time window and the population", () => {
    assert.equal(windowText({ from: "2026-11-21T10:00:00Z", to: "2026-12-07T10:00:00Z" }), "Nov 21, 2026 – Dec 7, 2026");
    assert.equal(windowText({ from: "2026-12-07T01:00:00Z", to: "2026-12-07T23:00:00Z" }), "Dec 7, 2026");
    assert.equal(windowText(null), null);
    assert.equal(
      populationText(mapInsightFeed(FEED)),
      "Based on 30 games (2 without tournament context), Nov 1, 2026 – Dec 7, 2026. 2 games left out: no result, no time or missing player data."
    );
  });

  it("keeps personal results without a trend and rejects impossible or out-of-scope scores", () => {
    const personalStats = {
      heroesPlayed: 73,
      recent: { record: { games: 15, wins: 9 }, avgKda: 2.4 },
      recentWins: [true, false, "false"],
      longGames: { games: 125, wins: 55 },
      shortGames: { games: 0, wins: 1 },
      mostPlayed: [{ id: "h", name: "Razor", record: { games: 13, wins: 7 } }, { id: "bad" }]
    };
    const { personalStats: stats } = mapInsightFeed({ ...FEED, insights: [], personalStats });
    assert.deepEqual(stats?.recentWins, [true, false]);
    assert.equal(stats?.mostPlayed.length, 1);
    assert.equal(stats?.recent?.avgGpm, null);
    assert.equal(stats?.shortGames, null);
    assert.equal(stats?.longGames?.wins, 55);
    assert.equal(mapInsightFeed({ ...FEED, scope: { type: "TEAM" }, personalStats }).personalStats, null);
    assert.equal(mapInsightFeed(FEED).personalStats, null);
  });

  it("explains a held-back comparison in plain words, without statistics", () => {
    const [entry] = mapInsightFeed(FEED).withheld;
    const heroEntry = {
      ...entry,
      reason: "DIFFERENCE_NOT_STABLE" as const,
      rule: { id: "personal.hero-vs-rest", version: 1 },
      subject: { ...entry.subject, name: "Tiny", type: "HERO" as const },
      z: 0.9
    };

    assert.equal(withheldText(entry), "Gold per minute — Too many matches are missing this stat");
    assert.equal(withheldText(heroEntry), "Tiny · Gold per minute — The difference could be down to chance");
    assert.equal(
      withheldText({ ...entry, reason: "DIFFERENCE_NOT_STABLE" }),
      "Gold per minute — The difference could be down to chance"
    );
    assert.equal(
      withheldText({ ...heroEntry, reason: "SAMPLE_TOO_SMALL", sample: { ...entry.sample, games: 3, minimum: 5 } }),
      "Tiny · Gold per minute — Needs more matches to confirm a trend (3 of 5 games so far)"
    );
    for (const reason of ["COVERAGE_TOO_LOW", "DIFFERENCE_NOT_STABLE", "LOW_CONFIDENCE", "SAMPLE_TOO_SMALL"] as const) {
      assert.doesNotMatch(withheldText({ ...heroEntry, reason }), /\|z\||confidence|needed/i);
    }
  });

  it("links each insight to the view its numbers come from", () => {
    assert.deepEqual(insightHref({ id: null, slug: null, target: "PERSONAL_OVERVIEW" }, "personal.recent-form"), {
      href: "/analitika",
      label: "Open your overview"
    });
    assert.equal(
      insightHref({ id: "h1", slug: "lion", target: "PERSONAL_HERO" }, "personal.hero-vs-rest")?.href,
      "/analitika?tab=heroes&selectedHeroId=h1"
    );
    assert.equal(insightHref({ id: "h1", slug: "lion", target: "HERO_PAGE" }, "tournament.hero-win-rate")?.href, "/stats/heroes/lion");
    assert.equal(insightHref({ id: "h1", slug: null, target: "HERO_PAGE" }, "tournament.hero-win-rate"), null);
    assert.equal(insightHref({ id: "m1", slug: null, target: "SERIES" }, "match.player-standout")?.href, "#players");
    assert.equal(insightHref({ id: "m1", slug: null, target: "SERIES" }, "match.economy-gap")?.href, "#teams");
    assert.equal(insightHref(null, "x"), null);
  });

  it("describes the stability check in plain words, without z-scores or test names", () => {
    const { confidence } = mapInsight(INSIGHT)!;

    assert.equal(stabilityText(confidence), "The difference is large enough for this many games that it is unlikely to be chance");
    assert.doesNotMatch(stabilityText({ ...confidence, test: "welch", z: -2.5 }) ?? "", /\|z\||t-test|proportion/);
    assert.equal(stabilityText({ ...confidence, requiredZ: null, test: null }), null);
  });
});

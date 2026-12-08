import {
  parseIsRecord as isRecord,
  parseNum as num,
  parseRecords as records,
  parseText as text
} from "./public-game-parse.ts";
import type {
  Insight,
  InsightConfidence,
  InsightCoverage,
  InsightDirection,
  InsightFeed,
  InsightLevel,
  InsightLink,
  InsightLinkTarget,
  InsightMetric,
  InsightNotEvaluatedReason,
  InsightRule,
  InsightSample,
  InsightScopeType,
  InsightSubject,
  InsightSubjectType,
  InsightWindow,
  InsightWithheldReason,
  NotEvaluatedRule,
  WithheldInsight
} from "./insight-data";

type Json = Record<string, unknown>;

function oneOf<T extends string>(value: unknown, options: readonly T[]): T | null {
  return options.find((option) => option === value) ?? null;
}

const LEVELS: readonly InsightLevel[] = ["HIGH", "MEDIUM"];
const DIRECTIONS: readonly InsightDirection[] = ["HIGHER", "LOWER"];
const SCOPES: readonly InsightScopeType[] = ["PERSONAL", "TEAM", "TOURNAMENT", "MATCH"];
const SUBJECTS: readonly InsightSubjectType[] = ["SELF", "TEAM", "HERO", "PLAYER", "SIDE"];
const TARGETS: readonly InsightLinkTarget[] = [
  "PERSONAL_OVERVIEW",
  "PERSONAL_HERO",
  "TEAM_ANALYTICS",
  "TOURNAMENT_ANALYTICS",
  "HERO_PAGE",
  "SERIES"
];
const WITHHELD: readonly InsightWithheldReason[] = [
  "SAMPLE_TOO_SMALL",
  "COVERAGE_TOO_LOW",
  "DIFFERENCE_NOT_STABLE",
  "LOW_CONFIDENCE"
];
const NOT_EVALUATED: readonly InsightNotEvaluatedReason[] = ["NOT_ENOUGH_GAMES", "NO_ELIGIBLE_SUBJECT"];

function record(value: unknown): Json {
  return isRecord(value) ? value : {};
}

function count(value: unknown) {
  const parsed = num(value);
  return parsed === null ? 0 : Math.max(0, Math.round(parsed));
}

function rule(value: unknown): InsightRule | null {
  const source = record(value);
  const id = text(source.id);
  return id ? { id, version: count(source.version) } : null;
}

function subject(value: unknown): InsightSubject {
  const source = record(value);
  return {
    iconUrl: text(source.iconUrl),
    id: text(source.id),
    name: text(source.name),
    slug: text(source.slug),
    type: oneOf(source.type, SUBJECTS)
  };
}

function metric(value: unknown): InsightMetric | null {
  const source = record(value);
  const key = text(source.key);
  return key ? { key, label: text(source.label) ?? key, unit: text(source.unit) ?? "" } : null;
}

function sample(value: unknown): InsightSample {
  const source = record(value);
  return {
    baselineGames: num(source.baselineGames),
    full: num(source.full),
    games: count(source.games),
    minimum: num(source.minimum),
    standaloneGames: num(source.standaloneGames)
  };
}

function coverage(value: unknown): InsightCoverage {
  const source = record(value);
  return {
    gamesInScope: count(source.gamesInScope),
    gamesWithValue: count(source.gamesWithValue),
    ratio: num(source.ratio)
  };
}

function window(value: unknown): InsightWindow | null {
  if (!isRecord(value)) {
    return null;
  }
  const from = text(value.from);
  const to = text(value.to);
  return from || to ? { from, to } : null;
}

function link(value: unknown): InsightLink | null {
  const source = record(value);
  const target = oneOf(source.target, TARGETS);
  return target ? { id: text(source.id), slug: text(source.slug), target } : null;
}

function confidence(value: unknown): InsightConfidence | null {
  const source = record(value);
  const level = oneOf(source.level, LEVELS);
  if (!level) {
    return null;
  }
  return {
    comparisons: num(source.comparisons),
    completenessFactor: num(source.completenessFactor),
    level,
    requiredZ: num(source.requiredZ),
    sampleFactor: num(source.sampleFactor),
    score: num(source.score),
    stabilityFactor: num(source.stabilityFactor),
    test: text(source.test),
    z: num(source.z)
  };
}

/** One insight, or `null` without an id, a statement, a rule, a metric or a confidence level. */
export function mapInsight(value: unknown): Insight | null {
  if (!isRecord(value)) {
    return null;
  }
  const id = text(value.id);
  const statement = text(value.statement);
  const parsedRule = rule(value.rule);
  const parsedMetric = metric(value.metric);
  const parsedConfidence = confidence(value.confidence);
  if (!id || !statement || !parsedRule || !parsedMetric || !parsedConfidence) {
    return null;
  }
  const baseline = record(value.baseline);

  return {
    baseline: {
      from: text(baseline.from),
      games: num(baseline.games),
      label: text(baseline.label),
      to: text(baseline.to),
      value: num(baseline.value)
    },
    confidence: parsedConfidence,
    coverage: coverage(value.coverage),
    delta: num(value.delta),
    direction: oneOf(value.direction, DIRECTIONS),
    id,
    link: link(value.link),
    metric: parsedMetric,
    rule: parsedRule,
    sample: sample(value.sample),
    statement,
    subject: subject(value.subject),
    value: num(value.value),
    window: window(value.window)
  };
}

function withheld(value: Json): WithheldInsight | null {
  const id = text(value.id);
  const parsedRule = rule(value.rule);
  const parsedMetric = metric(value.metric);
  const reason = oneOf(value.reason, WITHHELD);
  if (!id || !parsedRule || !parsedMetric || !reason) {
    return null;
  }
  return {
    coverage: coverage(value.coverage),
    id,
    metric: parsedMetric,
    reason,
    requiredZ: num(value.requiredZ),
    rule: parsedRule,
    sample: sample(value.sample),
    score: num(value.score),
    subject: subject(value.subject),
    z: num(value.z)
  };
}

function notEvaluated(value: Json): NotEvaluatedRule | null {
  const parsedRule = rule(value.rule);
  const detail = text(value.detail);
  if (!parsedRule || !detail) {
    return null;
  }
  return {
    detail,
    games: count(value.games),
    minimum: count(value.minimum),
    reason: oneOf(value.reason, NOT_EVALUATED),
    rule: parsedRule
  };
}

function present<T>(value: T | null): value is T {
  return value !== null;
}

/** The feed; malformed entries are dropped, never shown half-filled. */
export function mapInsightFeed(value: unknown): InsightFeed {
  const source = record(value);
  const scope = record(source.scope);
  const population = record(source.population);

  return {
    asOf: text(source.asOf),
    confidenceMethod: text(source.confidenceMethod),
    insights: records(source.insights).map(mapInsight).filter(present),
    notEvaluated: records(source.notEvaluated).map(notEvaluated).filter(present),
    population: {
      excludedGames: count(population.excludedGames),
      firstPlayedAt: text(population.firstPlayedAt),
      games: count(population.games),
      lastPlayedAt: text(population.lastPlayedAt),
      standaloneGames: num(population.standaloneGames)
    },
    ruleSet: text(source.ruleSet),
    scope: {
      access: text(scope.access),
      id: text(scope.id),
      linkage: text(scope.linkage),
      name: text(scope.name),
      slug: text(scope.slug),
      type: oneOf(scope.type, SCOPES)
    },
    withheld: records(source.withheld).map(withheld).filter(present)
  };
}

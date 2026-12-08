import { parseIsRecord as isRecord, parseNum as num, parseRecords as records, parseText as text } from "./public-game-parse.ts";
import type {
  HeroAnalytics,
  HeroAnalyticsRow,
  HeroAnalyticsState,
  HeroCatalogEntry,
  HeroCatalogStatus,
  HeroComparison,
  HeroDirection,
  HeroFormChange,
  HeroFormWindow,
  HeroGameContext,
  HeroMasteryV2,
  HeroMasteryVerdictV2,
  HeroMetric,
  HeroRecentForm,
  HeroRecentGame,
  HeroRef,
  HeroSelected
} from "./hero-analytics-data";

/**
 * Turns the Hero Analytics V2 answer into `HeroAnalytics`. Pure, so it is unit-tested directly. A value of the wrong
 * type becomes `null` (never 0); counts default to 0 only where the contract always sends them. Throws when the answer
 * is not hero analytics at all.
 */

type Json = Record<string, unknown>;

function obj(value: unknown): Json {
  return isRecord(value) ? value : {};
}

function count(value: unknown) {
  const parsed = num(value);
  return parsed !== null && parsed >= 0 ? Math.round(parsed) : 0;
}

function nullableCount(value: unknown) {
  const parsed = num(value);
  return parsed !== null && parsed >= 0 ? Math.round(parsed) : null;
}

function flag(value: unknown) {
  return value === true;
}

function idText(value: unknown) {
  return typeof value === "number" && Number.isSafeInteger(value) && value >= 0 ? String(value) : text(value);
}

function state(value: unknown): HeroAnalyticsState | null {
  return value === "EMPTY" || value === "INSUFFICIENT_DATA" || value === "PARTIAL" || value === "OK" ? value : null;
}

function status(value: unknown): HeroCatalogStatus {
  return value === "ACTIVE" || value === "INACTIVE" ? value : "UNKNOWN";
}

function direction(value: unknown): HeroDirection | null {
  return value === "BETTER" || value === "WORSE" || value === "SIMILAR" ? value : null;
}

function verdict(value: unknown): HeroMasteryVerdictV2 | null {
  return value === "STRONG" || value === "STABLE" || value === "NEEDS_WORK" || value === "INSUFFICIENT_DATA" ? value : null;
}

function context(value: unknown): HeroGameContext | null {
  return value === "application" || value === "standalone" ? value : null;
}

function strings(value: unknown) {
  return Array.isArray(value) ? value.filter((entry): entry is string => typeof entry === "string" && entry !== "") : [];
}

function metric(value: unknown): HeroMetric | null {
  if (!isRecord(value)) {
    return null;
  }
  const key = text(value.key);
  if (!key) {
    return null;
  }
  return {
    coveragePct: num(value.coveragePct),
    firstPlayedAt: text(value.firstPlayedAt),
    games: count(value.games),
    key,
    lastPlayedAt: text(value.lastPlayedAt),
    sufficient: flag(value.sufficient),
    value: num(value.value)
  };
}

function metrics(value: unknown): HeroMetric[] {
  return records(value).flatMap((entry) => {
    const mapped = metric(entry);
    return mapped ? [mapped] : [];
  });
}

function hero(value: unknown): HeroRef {
  const record = obj(value);
  return {
    dotaHeroId: nullableCount(record.dotaHeroId),
    iconUrl: text(record.iconUrl),
    id: text(record.id),
    name: text(record.name),
    slug: text(record.slug),
    status: status(record.status)
  };
}

function row(value: Json): HeroAnalyticsRow {
  return {
    firstPlayedAt: text(value.firstPlayedAt),
    games: count(value.games),
    hero: hero(value.hero),
    lastPlayedAt: text(value.lastPlayedAt),
    losses: count(value.losses),
    metrics: metrics(value.metrics),
    sufficient: flag(value.sufficient),
    usagePct: num(value.usagePct),
    wins: count(value.wins)
  };
}

function comparison(value: Json): HeroComparison | null {
  const key = text(value.key);
  const heroMetric = metric(value.hero);
  const baseline = metric(value.baseline);
  if (!key || !heroMetric || !baseline) {
    return null;
  }
  return {
    baseline,
    delta: num(value.delta),
    direction: direction(value.direction),
    hero: heroMetric,
    higherIsBetter: value.higherIsBetter !== false,
    key
  };
}

function formWindow(value: unknown): HeroFormWindow | null {
  if (!isRecord(value)) {
    return null;
  }
  return {
    avgDeaths: num(value.avgDeaths),
    avgGpm: num(value.avgGpm),
    avgHeroDamage: num(value.avgHeroDamage),
    avgXpm: num(value.avgXpm),
    firstPlayedAt: text(value.firstPlayedAt),
    games: count(value.games),
    kda: num(value.kda),
    lastPlayedAt: text(value.lastPlayedAt),
    losses: count(value.losses),
    results: strings(value.results).filter((result): result is "W" | "L" => result === "W" || result === "L"),
    winRate: num(value.winRate),
    wins: count(value.wins)
  };
}

function formChange(value: Json): HeroFormChange | null {
  const key = text(value.key);
  return key
    ? {
        current: num(value.current),
        delta: num(value.delta),
        direction: direction(value.direction),
        key,
        previous: num(value.previous)
      }
    : null;
}

function recentGame(value: Json): HeroRecentGame {
  return {
    assists: nullableCount(value.assists),
    context: context(value.context),
    deaths: nullableCount(value.deaths),
    dotaMatchId: idText(value.dotaMatchId),
    durationSeconds: num(value.durationSeconds),
    experiencePerMinute: num(value.experiencePerMinute),
    goldPerMinute: num(value.goldPerMinute),
    heroDamage: num(value.heroDamage),
    kda: num(value.kda),
    kills: nullableCount(value.kills),
    matchGameId: text(value.matchGameId),
    parsed: flag(value.parsed),
    playedAt: text(value.playedAt),
    tournamentName: text(value.tournamentName),
    won: typeof value.won === "boolean" ? value.won : null
  };
}

function recentForm(value: unknown): HeroRecentForm {
  const record = obj(value);
  const windowSize = count(record.windowSize);
  return {
    changes: records(record.changes).flatMap((entry) => {
      const mapped = formChange(entry);
      return mapped ? [mapped] : [];
    }),
    comparable: flag(record.comparable),
    current: formWindow(record.current),
    games: records(record.games).map(recentGame),
    previous: formWindow(record.previous),
    windowSize: windowSize > 0 ? windowSize : 5
  };
}

function mastery(value: unknown): HeroMasteryV2 | null {
  if (!isRecord(value)) {
    return null;
  }
  const parsed = verdict(value.verdict);
  return parsed
    ? { basis: strings(value.basis), better: count(value.better), reason: text(value.reason), verdict: parsed, worse: count(value.worse) }
    : null;
}

function selected(value: unknown): HeroSelected | null {
  if (!isRecord(value)) {
    return null;
  }
  const games = count(value.games);
  return {
    firstPlayedAt: text(value.firstPlayedAt),
    games,
    hero: hero(value.hero),
    lastPlayedAt: text(value.lastPlayedAt),
    losses: count(value.losses),
    // No games, no verdict: a stray verdict on an empty hero is dropped rather than shown.
    mastery: games === 0 ? null : mastery(value.mastery),
    metrics: records(value.metrics).flatMap((entry) => {
      const mapped = comparison(entry);
      return mapped ? [mapped] : [];
    }),
    outsideHeroFilter: flag(value.outsideHeroFilter),
    recentForm: recentForm(value.recentForm),
    state: state(value.state) ?? (games === 0 ? "EMPTY" : "INSUFFICIENT_DATA"),
    usagePct: num(value.usagePct),
    wins: count(value.wins)
  };
}

export function mapHeroAnalytics(value: unknown): HeroAnalytics {
  if (!isRecord(value) || !Array.isArray(value.heroes)) {
    throw new Error("The hero analytics answer has an unexpected shape.");
  }

  const scope = obj(value.scope);
  const window = obj(value.window);
  const coverage = obj(value.coverage);
  const baseline = obj(value.baseline);
  const minimumSample = count(value.minimumSample);

  return {
    asOf: text(value.asOf),
    baseline: { games: count(baseline.games), metrics: metrics(baseline.metrics) },
    coverage: {
      applicationLinkedGames: count(coverage.applicationLinkedGames),
      failedImports: count(coverage.failedImports),
      games: count(coverage.games),
      missingPlayedAtGames: count(coverage.missingPlayedAtGames),
      parsedGames: count(coverage.parsedGames),
      pendingImports: count(coverage.pendingImports),
      standaloneGames: count(coverage.standaloneGames),
      unknownHeroGames: count(coverage.unknownHeroGames),
      unknownOutcomeGames: count(coverage.unknownOutcomeGames)
    },
    heroes: records(value.heroes).map(row),
    minimumSample: minimumSample > 0 ? minimumSample : 5,
    scope: {
      from: text(scope.from),
      heroFilterId: text(scope.heroFilterId),
      selectedHeroId: text(scope.selectedHeroId),
      teamId: text(scope.teamId),
      to: text(scope.to),
      tournamentId: text(scope.tournamentId)
    },
    selected: selected(value.selected),
    state: state(value.state) ?? "EMPTY",
    unknownHeroes: records(value.unknownHeroes).map((entry) => ({
      dotaHeroId: nullableCount(entry.dotaHeroId),
      games: count(entry.games)
    })),
    window: {
      firstPlayedAt: text(window.firstPlayedAt),
      from: text(window.from),
      lastPlayedAt: text(window.lastPlayedAt),
      to: text(window.to)
    }
  };
}

/** The hero catalog lookup; an entry without an id or a name is left out. */
export function mapHeroCatalog(value: unknown): HeroCatalogEntry[] {
  return records(value)
    .flatMap((entry) => {
      const id = text(entry.heroId);
      const name = text(entry.localizedName) ?? text(entry.name);
      return id && name ? [{ dotaHeroId: nullableCount(entry.dotaHeroId), iconUrl: text(entry.iconUrl) ?? text(entry.imageUrl), id, name }] : [];
    })
    .sort((first, second) => first.name.localeCompare(second.name));
}

import type {
  HeroAnalyticsFilters,
  HeroDirection,
  HeroMasteryVerdictV2,
  HeroMetric,
  HeroRef,
  HeroUnknownReference
} from "./hero-analytics-data";

/*
 * Paths, labels and texts of Hero Analytics V2 (docs/reference/hero-analytics-v2.md). Pure and without value imports, so it is
 * unit-tested directly.
 */

const NO_VALUE = "—";

/** `?from=…&to=…&teamId=…&tournamentId=…&selectedHeroId=…`, empty values left out; `""` when there is nothing. */
export function heroAnalyticsQuery(filters: HeroAnalyticsFilters, selectedHeroId: string | null) {
  const params = new URLSearchParams();
  const entries: [string, string | null | undefined][] = [
    ["from", filters.from],
    ["to", filters.to],
    ["teamId", filters.teamId],
    ["tournamentId", filters.tournamentId],
    ["selectedHeroId", selectedHeroId]
  ];

  for (const [name, value] of entries) {
    const clean = value?.trim();
    if (clean) {
      params.set(name, clean);
    }
  }

  const query = params.toString();
  return query ? `?${query}` : "";
}

export function heroAnalyticsApiPath(filters: HeroAnalyticsFilters, selectedHeroId: string | null) {
  return `/me/analytics/heroes/v2${heroAnalyticsQuery(filters, selectedHeroId)}`;
}

const METRIC_LABELS: Record<string, string> = {
  assists: "Assists",
  deaths: "Deaths",
  denies: "Denies",
  gpm: "GPM",
  healing: "Healing",
  heroDamage: "Hero damage",
  kda: "KDA",
  kills: "Kills",
  lastHits: "Last hits",
  level: "Level",
  netWorth: "Net worth",
  towerDamage: "Tower damage",
  winRate: "Win rate",
  xpm: "XPM"
};

/** "heroDamage" → "Hero damage"; a key the frontend does not know yet is spelled out from its name. */
export function heroMetricLabel(key: string) {
  const known = METRIC_LABELS[key];
  if (known) {
    return known;
  }

  const words = key.replace(/([a-z])([A-Z])/g, "$1 $2").toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

function digits(key: string) {
  if (key === "winRate") {
    return 1;
  }
  if (key === "kda" || key === "level") {
    return 2;
  }
  return key === "kills" || key === "deaths" || key === "assists" ? 1 : 0;
}

function number(value: number, places: number) {
  return value.toLocaleString("en-US", { maximumFractionDigits: places, minimumFractionDigits: places });
}

/** A metric's value: rates as percentages (60.0%), KDA and level with two decimals, the rest per game. */
export function formatHeroMetric(key: string, value: number | null) {
  if (value === null) {
    return NO_VALUE;
  }

  const text = number(value, digits(key));
  return key === "winRate" ? `${text}%` : text;
}

/** A signed difference (`+1.25`, `−40`, `±0`); win rate in percentage points. */
export function formatHeroDelta(key: string, delta: number | null) {
  if (delta === null) {
    return NO_VALUE;
  }

  const places = digits(key);
  const rounded = Number(delta.toFixed(places));
  let sign = "±";
  if (rounded > 0) {
    sign = "+";
  } else if (rounded < 0) {
    sign = "−";
  }
  return `${sign}${number(Math.abs(rounded), places)}${key === "winRate" ? " pp" : ""}`;
}

function day(value: string | null) {
  if (!value) {
    return null;
  }

  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime())
    ? null
    : new Intl.DateTimeFormat("en", { day: "numeric", month: "short", timeZone: "UTC", year: "numeric" }).format(parsed);
}

/** "Sep 3, 2026 – Dec 1, 2026", one day when both ends fall on it, `null` without dates. */
export function playedWindowText(firstPlayedAt: string | null, lastPlayedAt: string | null) {
  const first = day(firstPlayedAt);
  const last = day(lastPlayedAt);

  if (!first && !last) {
    return null;
  }
  if (!first || !last || first === last) {
    return first ?? last;
  }
  return `${first} – ${last}`;
}

export interface SampleLabel {
  /** Too few games for the number to mean much. */
  insufficient: boolean;
  /** "5 games", "3 games · too few", "no data". */
  short: string;
  /** The full sentence, for a tooltip or screen readers. */
  title: string;
}

function games(count: number) {
  return `${count} ${count === 1 ? "game" : "games"}`;
}

/** The sample next to a metric: how many games have a value, their share and window, and whether they are enough. */
export function sampleLabel(metric: HeroMetric, minimumSample: number): SampleLabel {
  if (metric.games === 0 || metric.value === null) {
    return { insufficient: true, short: "no data", title: "No game in this sample has a value for this metric." };
  }

  const coverage = metric.coveragePct === null ? null : `${number(metric.coveragePct, 0)}% of the games`;
  const window = playedWindowText(metric.firstPlayedAt, metric.lastPlayedAt);
  const facts = [games(metric.games), coverage, window].filter(Boolean).join(", ");

  return metric.sufficient
    ? { insufficient: false, short: games(metric.games), title: `${facts}.` }
    : {
        insufficient: true,
        short: `${games(metric.games)} · too few`,
        title: `${facts}. At least ${minimumSample} are needed before this number means much.`
      };
}

export const MASTERY_LABELS: Record<HeroMasteryVerdictV2, { label: string; text: string }> = {
  INSUFFICIENT_DATA: {
    label: "Not enough games",
    text: "Too few games for a verdict. The numbers below are exact, but they don't say much yet."
  },
  NEEDS_WORK: {
    label: "Focus area",
    text: "Parts of your game on this hero are below your own average."
  },
  STABLE: {
    label: "Stable pick",
    text: "You play this hero about as well as your heroes overall."
  },
  STRONG: {
    label: "Strong hero",
    text: "You play this hero better than your heroes overall."
  }
};

export const DIRECTION_LABELS: Record<HeroDirection, string> = {
  BETTER: "Better",
  SIMILAR: "Similar",
  WORSE: "Worse"
};

/** The hero's name; a hero the catalog does not know is named by its Dota id. */
export function heroDisplayName(hero: Pick<HeroRef, "dotaHeroId" | "name">) {
  if (hero.name) {
    return hero.name;
  }
  return hero.dotaHeroId === null ? "Unknown hero" : `Unknown hero (Dota id ${hero.dotaHeroId})`;
}

/** The note under the table about games whose hero is not in the catalog; `null` when there are none. */
export function unknownHeroesText(unknown: readonly HeroUnknownReference[]) {
  const total = unknown.reduce((sum, entry) => sum + entry.games, 0);
  if (total === 0) {
    return null;
  }

  const ids = unknown.map((entry) =>
    entry.dotaHeroId === null ? `no hero id (${games(entry.games)})` : `Dota id ${entry.dotaHeroId} (${games(entry.games)})`
  );
  return `${games(total)} in this scope ${total === 1 ? "has" : "have"} a hero DotaOps doesn't know: ${ids.join(", ")}. They count in your totals but not under any hero.`;
}

/** Looks up a metric by key; a missing one is an empty sample. */
export function metricOf(metrics: readonly HeroMetric[], key: string): HeroMetric {
  return (
    metrics.find((metric) => metric.key === key) ?? {
      coveragePct: null,
      firstPlayedAt: null,
      games: 0,
      key,
      lastPlayedAt: null,
      sufficient: false,
      value: null
    }
  );
}

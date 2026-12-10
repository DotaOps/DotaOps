/*
 * Paths, links and texts of the insight feeds (docs/reference/insights.md). Pure and without `@/` imports, so it is unit-tested
 * directly.
 */
import { tournamentAnalyticsQuery, type TournamentAnalyticsFilters } from "./public-tournament-analytics-model.ts";
import type {
  Insight,
  InsightFeed,
  InsightLevel,
  InsightLink,
  InsightNotEvaluatedReason,
  WithheldInsight
} from "./insight-data";

export interface PersonalInsightFilters {
  from?: string;
  teamId?: string;
  to?: string;
  tournamentId?: string;
}

export interface TeamInsightFilters {
  from?: string;
  to?: string;
  tournamentId?: string;
}

const NO_VALUE = "—";

function query(entries: readonly [string, string | undefined][]) {
  const params = new URLSearchParams();
  for (const [name, value] of entries) {
    const clean = value?.trim();
    if (clean) {
      params.set(name, clean);
    }
  }
  const text = params.toString();
  return text ? `?${text}` : "";
}

export function personalInsightsPath(filters: PersonalInsightFilters) {
  return `/me/analytics/insights/v2${query([
    ["from", filters.from],
    ["to", filters.to],
    ["teamId", filters.teamId],
    ["tournamentId", filters.tournamentId]
  ])}`;
}

/** A hero filter of Team Analytics does not narrow the team feed. */
export function teamInsightsPath(teamId: string, filters: TeamInsightFilters) {
  return `/teams/${encodeURIComponent(teamId)}/insights${query([
    ["from", filters.from],
    ["to", filters.to],
    ["tournamentId", filters.tournamentId]
  ])}`;
}

export function tournamentInsightsPath(tournamentId: string, filters: TournamentAnalyticsFilters) {
  return `/public/tournaments/${encodeURIComponent(tournamentId)}/insights${tournamentAnalyticsQuery(filters)}`;
}

export function seriesInsightsPath(matchId: string) {
  return `/public/matches/${encodeURIComponent(matchId)}/insights`;
}

export function confidenceLabel(level: InsightLevel) {
  return level === "HIGH" ? "High confidence" : "Medium confidence";
}

/** A value in its unit: win rates as percentages, ratios with two decimals, per-minute values whole. */
export function insightValueText(value: number | null, unit: string) {
  if (value === null) {
    return NO_VALUE;
  }
  switch (unit) {
    case "percent":
      return `${value.toFixed(1)}%`;
    case "per_minute":
      return Math.round(value).toLocaleString("en-US");
    default:
      return value.toFixed(2);
  }
}

function deltaSign(delta: number) {
  if (delta > 0) {
    return "+";
  }
  return delta < 0 ? "−" : "±";
}

/** The difference with its sign; win rates in percentage points. */
export function insightDeltaText(delta: number | null, unit: string) {
  if (delta === null) {
    return NO_VALUE;
  }
  const sign = deltaSign(delta);
  const size = Math.abs(delta);
  if (unit === "percent") {
    return `${sign}${size.toFixed(1)} pp`;
  }
  return `${sign}${unit === "per_minute" ? Math.round(size).toLocaleString("en-US") : size.toFixed(2)}`;
}

export function gamesText(count: number) {
  return `${count} ${count === 1 ? "game" : "games"}`;
}

/** "15 games against 15", or "12 games" when the baseline is a fixed value. */
export function sampleText(insight: Pick<Insight, "sample">) {
  const { baselineGames, games } = insight.sample;
  return baselineGames === null ? gamesText(games) : `${gamesText(games)} against ${baselineGames}`;
}

export function coverageText(coverage: Insight["coverage"]) {
  if (coverage.gamesInScope === 0) {
    return NO_VALUE;
  }
  const percent = coverage.ratio === null ? "" : ` (${Math.round(coverage.ratio * 100)}%)`;
  return `${coverage.gamesWithValue} of ${coverage.gamesInScope} games have the value${percent}`;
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

/** "3 Dec 2026 – 8 Dec 2026", one day when both ends are the same day, `null` without times. */
export function windowText(window: { from: string | null; to: string | null } | null) {
  const from = day(window?.from ?? null);
  const to = day(window?.to ?? null);
  if (!from && !to) {
    return null;
  }
  if (!from || !to || from === to) {
    return from ?? to;
  }
  return `${from} – ${to}`;
}

/*
 * Why an insight was held back, in player-facing words (issue #207): no z-scores or test names, only what is missing.
 * The backend decides what is held back; these strings only describe it.
 */
const NEEDS_MORE_MATCHES = "Needs more matches to confirm a trend";
const NEEDS_RECENT_GAMES = "Not enough recent games to spot a clear pattern";
const RECENT_FORM_RULES = new Set(["personal.recent-form", "team.recent-form"]);

/** The plain reason an insight was held back; recent-form rules talk about recent games. */
export function withheldReasonText(entry: Pick<WithheldInsight, "reason" | "rule">) {
  if (entry.reason === "COVERAGE_TOO_LOW") {
    return "Too many matches are missing this stat";
  }
  return RECENT_FORM_RULES.has(entry.rule.id) ? NEEDS_RECENT_GAMES : NEEDS_MORE_MATCHES;
}

/** How many games are still missing, for example " (3 of 5 games so far)", or "" when that is not the reason. */
function withheldShortfall(entry: WithheldInsight) {
  if (entry.reason === "SAMPLE_TOO_SMALL" && entry.sample.minimum !== null) {
    return ` (${entry.sample.games} of ${entry.sample.minimum} games so far)`;
  }
  return "";
}

/** "Tiny · Win rate — Needs more matches to confirm a trend". */
export function withheldText(entry: WithheldInsight) {
  const subject = entry.subject.type === "SELF" ? null : entry.subject.name;
  const head = subject ? `${subject} · ${entry.metric.label}` : entry.metric.label;
  return `${head} — ${withheldReasonText(entry)}${withheldShortfall(entry)}`;
}

const TEST_TEXT: Record<string, string> = {
  "one-proportion": "one-proportion test against 50%",
  "one-sample-mean": "one-sample t-test",
  "paired-mean": "paired t-test over the same games",
  "two-proportion": "two-proportion test",
  welch: "Welch's t-test"
};

/** "|z| 3.41 against 2.58 needed for 5 comparisons, two-proportion test". */
export function stabilityText(confidence: Insight["confidence"]) {
  const parts: string[] = [];
  if (confidence.z !== null && confidence.requiredZ !== null) {
    parts.push(`|z| ${Math.abs(confidence.z).toFixed(2)} against ${confidence.requiredZ.toFixed(2)} needed`);
    if (confidence.comparisons !== null) {
      parts[0] += ` for ${confidence.comparisons} ${confidence.comparisons === 1 ? "comparison" : "comparisons"}`;
    }
  }
  if (confidence.test) {
    parts.push(TEST_TEXT[confidence.test] ?? confidence.test);
  }
  return parts.length ? parts.join(", ") : null;
}

/** "0.82 = sample 1.00 × completeness 0.95 × stability 0.86". */
export function scoreText(confidence: Insight["confidence"]) {
  const { completenessFactor, sampleFactor, score, stabilityFactor } = confidence;
  if (score === null) {
    return null;
  }
  const factors = [
    ["sample", sampleFactor],
    ["completeness", completenessFactor],
    ["stability", stabilityFactor]
  ] as const;
  if (factors.some(([, value]) => value === null)) {
    return score.toFixed(2);
  }
  const product = factors.map(([name, value]) => `${name} ${(value ?? 0).toFixed(2)}`).join(" × ");
  return `${score.toFixed(2)} = ${product}`;
}

const RULE_LABELS: Record<string, string> = {
  "match.economy-gap": "Economy",
  "match.player-standout": "Player standout",
  "personal.hero-vs-rest": "Hero against your other heroes",
  "personal.recent-form": "Recent form",
  "team.duration-split": "Long and short games",
  "team.recent-form": "Recent form",
  "tournament.hero-win-rate": "Hero win rates",
  "tournament.side-balance": "Radiant and Dire"
};

export function ruleLabel(ruleId: string) {
  return RULE_LABELS[ruleId] ?? ruleId;
}

export function notEvaluatedReasonText(reason: InsightNotEvaluatedReason | null) {
  return reason === "NO_ELIGIBLE_SUBJECT" ? "Nothing to compare yet" : "Not enough games yet";
}

/** Where an insight's evidence is: another view, or a section of the page the feed is on. */
export interface InsightHref {
  href: string;
  label: string;
}

export function insightHref(link: InsightLink | null, ruleId: string): InsightHref | null {
  if (!link) {
    return null;
  }
  switch (link.target) {
    case "PERSONAL_OVERVIEW":
      return { href: "/analitika", label: "Open your overview" };
    case "PERSONAL_HERO":
      return link.id
        ? { href: `/analitika?tab=heroes&selectedHeroId=${encodeURIComponent(link.id)}`, label: "Open the hero in your analytics" }
        : null;
    case "TEAM_ANALYTICS":
      return { href: "#team-analytics", label: "See the team numbers" };
    case "TOURNAMENT_ANALYTICS":
      return { href: "#td-an-overview", label: "See the overview" };
    case "HERO_PAGE":
      return link.slug ? { href: `/stats/heroes/${encodeURIComponent(link.slug)}`, label: "Open the hero page" } : null;
    case "SERIES":
      return ruleId === "match.player-standout"
        ? { href: "#players", label: "See the players" }
        : { href: "#teams", label: "See the teams" };
  }
}

/** "Based on 42 games (3 without tournament context), 1 Dec 2026 – 8 Dec 2026. 2 games left out." */
export function populationText(feed: Pick<InsightFeed, "population">) {
  const { excludedGames, firstPlayedAt, games, lastPlayedAt, standaloneGames } = feed.population;
  const parts = [`Based on ${gamesText(games)}`];
  if (standaloneGames) {
    parts[0] += ` (${standaloneGames} without tournament context)`;
  }
  const range = windowText({ from: firstPlayedAt, to: lastPlayedAt });
  let text = range ? `${parts[0]}, ${range}.` : `${parts[0]}.`;
  if (excludedGames > 0) {
    text += ` ${gamesText(excludedGames)} left out: no result, no time or missing player data.`;
  }
  return text;
}

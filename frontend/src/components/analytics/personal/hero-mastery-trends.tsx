import { formatDecimal, formatWhole } from "@/components/analytics/personal/personal-analytics-format";
import type {
  HeroMasteryComparisonDirection,
  HeroMasteryRecentMatch,
  HeroMasteryResponse,
  HeroMasteryTrendMetric
} from "@/lib/analytics-data";
import { classNames } from "@/lib/utils";

// Keyed by the metric name in lower case without separators, so "KDA", "kda" and "hero_damage" all match.
const METRIC_LABELS: Record<string, string> = {
  assists: "Assists",
  deaths: "Deaths",
  denies: "Denies",
  goldpermin: "GPM",
  gpm: "GPM",
  herodamage: "Hero damage",
  herohealing: "Healing",
  kda: "KDA",
  kills: "Kills",
  lasthits: "Last hits",
  networth: "Net worth",
  towerdamage: "Tower damage",
  winrate: "Win rate",
  xpm: "XPM",
  xppermin: "XPM"
};

/** "heroDamage" → "Hero damage"; known metrics keep their usual short name (KDA, GPM). */
export function heroMetricLabel(metric: string) {
  const known = METRIC_LABELS[metric.replace(/[\s_-]/g, "").toLowerCase()];

  if (known) {
    return known;
  }

  const words = metric.replace(/([a-z])([A-Z])/g, "$1 $2").replace(/_/g, " ").toLowerCase();
  return words.charAt(0).toUpperCase() + words.slice(1);
}

/** Green when the change is good for the player, red when it is bad (the backend knows which way is better). */
export function directionClass(direction: HeroMasteryComparisonDirection) {
  return direction === "BETTER" ? "an-better" : direction === "WORSE" ? "an-worse" : undefined;
}

function signed(value: number, digits: number) {
  const rounded = Number(value.toFixed(digits));
  const sign = rounded > 0 ? "+" : rounded < 0 ? "−" : "±";
  return `${sign}${Math.abs(rounded).toLocaleString("en-US", { maximumFractionDigits: digits, minimumFractionDigits: digits })}`;
}

function metricDigits(metric: string) {
  return /kda|level/i.test(metric) ? 2 : /deaths|kills|assists/i.test(metric) ? 1 : 0;
}

function metricValue(metric: string, value: number) {
  const digits = metricDigits(metric);
  return value.toLocaleString("en-US", { maximumFractionDigits: digits, minimumFractionDigits: digits });
}

function ResultStrip({ matches }: Readonly<{ matches: HeroMasteryRecentMatch[] }>) {
  const label = `Newest first: ${matches.map((match) => (match.won === true ? "win" : match.won === false ? "loss" : "unknown")).join(", ")}`;

  return (
    <ol aria-label={label} className="an-strip" data-testid="hero-mastery-strip">
      {matches.map((match, index) => (
        <li
          className={classNames(match.won === true && "is-win", match.won === false && "is-loss", match.won === null && "is-missing")}
          key={`${match.matchGameId ?? match.matchId ?? "match"}-${index}`}
        >
          {match.won === true ? "W" : match.won === false ? "L" : "?"}
        </li>
      ))}
    </ol>
  );
}

function TrendTable({
  metrics,
  previousSize,
  recentSize
}: Readonly<{ metrics: HeroMasteryTrendMetric[]; previousSize: number; recentSize: number }>) {
  return (
    <div className="ui-table-wrap">
      <table className="ui-table an-table an-form-table an-stack">
        <thead>
          <tr>
            <th scope="col">Per game</th>
            <th className="ui-num" scope="col">Last {recentSize}</th>
            <th className="ui-num" scope="col">Previous {previousSize}</th>
            <th className="ui-num" scope="col">Change</th>
          </tr>
        </thead>
        <tbody>
          {metrics.map((metric) => (
            <tr key={metric.metric}>
              <th scope="row">{heroMetricLabel(metric.metric)}</th>
              <td className="ui-num" data-label={`Last ${recentSize}`}>
                {metricValue(metric.metric, metric.recentValue)}
              </td>
              <td className="ui-num" data-label={`Previous ${previousSize}`}>
                {metricValue(metric.metric, metric.previousValue)}
              </td>
              <td className={classNames("ui-num", directionClass(metric.direction))} data-label="Change">
                {signed(metric.delta, metricDigits(metric.metric))}
              </td>
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

type TrendSeries = { format: (value: number) => string; label: string; values: Array<{ value: number | null; won: boolean | null }> };

function Sparkline({ series }: Readonly<{ series: TrendSeries }>) {
  const points = series.values.filter((point): point is { value: number; won: boolean | null } => point.value !== null);

  if (points.length < 2) {
    return null;
  }

  const values = points.map((point) => point.value);
  const min = Math.min(...values);
  const range = Math.max(...values) - min || 1;
  const step = 100 / (points.length - 1);
  const coords = points.map((point, index) => ({ ...point, x: index * step, y: 34 - ((point.value - min) / range) * 28 }));

  return (
    <figure className="ui-card an-spark" data-testid="hero-mastery-trend">
      <figcaption>
        <span className="ui-label">{series.label}</span>
        <strong>{series.format(points.at(-1)?.value ?? 0)}</strong>
      </figcaption>
      <svg aria-hidden="true" focusable="false" preserveAspectRatio="none" viewBox="-3 0 106 40">
        <polyline points={coords.map((point) => `${point.x.toFixed(1)},${point.y.toFixed(1)}`).join(" ")} />
        {/* Zero-length lines with round caps: dots that stay round when the chart stretches. */}
        {coords.map((point, index) => (
          <line
            className={classNames(point.won === true && "is-win", point.won === false && "is-loss")}
            key={index}
            x1={point.x}
            x2={point.x}
            y1={point.y}
            y2={point.y}
          />
        ))}
      </svg>
      <span className="ui-muted an-spark-axis">Oldest to newest</span>
    </figure>
  );
}

/** Recent form on the hero: the results strip, the last games against the ones before, and small trend lines. */
export function HeroMasteryTrends({ mastery }: Readonly<{ mastery: HeroMasteryResponse }>) {
  const trend = mastery.recentTrend;
  const matches = mastery.recentMatches;
  const oldestFirst = [...matches].reverse();
  const series: TrendSeries[] = [
    { format: (value) => value.toFixed(2), label: "KDA", values: oldestFirst.map((match) => ({ value: match.kda, won: match.won })) },
    { format: (value) => formatWhole(value), label: "GPM", values: oldestFirst.map((match) => ({ value: match.goldPerMin, won: match.won })) },
    {
      format: (value) => formatWhole(value),
      label: "Hero damage",
      values: oldestFirst.map((match) => ({ value: match.heroDamage, won: match.won }))
    },
    { format: (value) => formatDecimal(value, 0), label: "Deaths", values: oldestFirst.map((match) => ({ value: match.deaths, won: match.won })) }
  ];
  const sparkCount = series.filter((item) => item.values.filter((point) => point.value !== null).length >= 2).length;

  if (matches.length === 0 && trend.metrics.length === 0) {
    return null;
  }

  return (
    <section className="an-subsection" data-testid="hero-mastery-trends">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Recent form</h3>
          <p className="ui-section-desc">
            {trend.metrics.length > 0
              ? `Your last ${trend.recentWindowSize} games on this hero against the ${trend.previousWindowSize} before them.`
              : "Your latest games on this hero."}
          </p>
        </div>
      </div>
      <div className="ui-card an-form-card">
        {matches.length > 0 ? <ResultStrip matches={matches} /> : null}
        {trend.metrics.length > 0 ? (
          <TrendTable metrics={trend.metrics} previousSize={trend.previousWindowSize} recentSize={trend.recentWindowSize} />
        ) : null}
      </div>
      {sparkCount > 0 ? (
        <div className="an-sparks">
          {series.map((item) => (
            <Sparkline key={item.label} series={item} />
          ))}
        </div>
      ) : null}
    </section>
  );
}

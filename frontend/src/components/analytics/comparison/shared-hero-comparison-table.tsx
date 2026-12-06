import { safeMetricNumber } from "@/components/analytics/analytics-formatters";
import type { CSSProperties } from "react";
import { SeriesMark } from "@/components/analytics/comparison/comparison-summary";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { type PlayerComparisonSharedHero } from "@/lib/analytics-data";
import { formatPercent } from "@/lib/utils";

function heroStatsSummary(stats: PlayerComparisonSharedHero["profileA"]) {
  if (!stats) {
    return (
      <>
        <strong>No data</strong>
        <span>Hero row unavailable</span>
      </>
    );
  }

  return (
    <>
      <strong>{stats.gamesPlayed} games / {formatPercent(stats.winRate)} WR</strong>
      <span>KDA {safeMetricNumber(stats.kda, 2)} / deaths {safeMetricNumber(stats.avgDeaths)}</span>
      <span>GPM/XPM {safeMetricNumber(stats.avgGpm)} / {safeMetricNumber(stats.avgXpm)}</span>
      <span>{Math.round(stats.avgHeroDamage).toLocaleString("en-US")} hero / {Math.round(stats.avgTowerDamage).toLocaleString("en-US")} tower</span>
    </>
  );
}

function signedMetric(value: number | null | undefined, digits = 1, suffix = "") {
  if (typeof value !== "number" || !Number.isFinite(value)) {
    return "No data";
  }

  const rounded = Number(value.toFixed(digits));
  const sign = rounded > 0 ? "+" : "";
  const formatted = rounded.toLocaleString("en-US", { maximumFractionDigits: digits, minimumFractionDigits: digits });
  return `${sign}${formatted}${suffix}`;
}

type DeltaMetric = {
  label: string;
  delta: number | null | undefined;
  a: number | null | undefined;
  b: number | null | undefined;
  digits: number;
  suffix?: string;
  /** Fewer is better (deaths). */
  lowerIsBetter?: boolean;
  /** A gap this big gets the strongest color; smaller gaps fade towards neutral. */
  fullAt: (a: number, b: number) => number;
};

/** A relative gap: full color when one side is 50 % ahead of the other. */
const relativeGap = (a: number, b: number) => Math.max(Math.abs(a), Math.abs(b)) * 0.5;

/**
 * Colors one A − B difference: green when A is better, red when B is better,
 * stronger the bigger the gap. Neutral when equal or unknown.
 */
function deltaStyle(metric: DeltaMetric): CSSProperties | undefined {
  const { a, b, delta } = metric;
  if (typeof delta !== "number" || !Number.isFinite(delta) || delta === 0) {
    return undefined;
  }

  const aIsBetter = (delta > 0) !== Boolean(metric.lowerIsBetter);
  const full = typeof a === "number" && typeof b === "number" ? metric.fullAt(a, b) : 0;
  const strength = full > 0 ? Math.min(1, Math.abs(delta) / full) : 1;
  const tone = aIsBetter ? "var(--ops-green)" : "var(--ops-primary)";
  const mix = Math.round(45 + strength * 55);

  return { color: `color-mix(in srgb, ${tone} ${mix}%, var(--ops-muted))` };
}

/** One labelled difference, label and number in the same color. */
function DeltaValue({ metric, after = false }: Readonly<{ metric: DeltaMetric; after?: boolean }>) {
  const value = signedMetric(metric.delta, metric.digits, metric.suffix);
  return (
    <span className="cmp-delta" style={deltaStyle(metric)}>
      {after ? `${value} ${metric.label}` : `${metric.label} ${value}`}
    </span>
  );
}

/** The A − B cell, laid out line for line like the A and B cells next to it. */
function HeroDeltaCell({ hero }: Readonly<{ hero: PlayerComparisonSharedHero }>) {
  const a = hero.profileA;
  const b = hero.profileB;
  const delta = hero.delta;
  const metric = (
    key: "winRate" | "kda" | "avgDeaths" | "avgGpm" | "avgXpm" | "avgHeroDamage",
    label: string,
    digits: number,
    extra: Partial<DeltaMetric> = {}
  ): DeltaMetric => ({
    a: a?.[key],
    b: b?.[key],
    delta: delta?.[key],
    digits,
    fullAt: relativeGap,
    label,
    ...extra
  });

  return (
    <>
      <div className="cmp-delta-main">
        <DeltaValue after metric={metric("winRate", "WR", 1, { fullAt: () => 40, suffix: "%" })} />
      </div>
      <div className="cmp-delta-line">
        <DeltaValue metric={metric("kda", "KDA", 2)} /> /{" "}
        <DeltaValue metric={metric("avgDeaths", "deaths", 1, { lowerIsBetter: true })} />
      </div>
      <div className="cmp-delta-line">
        <DeltaValue metric={metric("avgGpm", "GPM", 0)} /> / <DeltaValue metric={metric("avgXpm", "XPM", 0)} />
      </div>
      <div className="cmp-delta-line">
        <DeltaValue after metric={metric("avgHeroDamage", "hero damage", 0)} />
      </div>
    </>
  );
}

export function SharedHeroComparisonTable({
  heroes,
  nameA,
  nameB
}: Readonly<{
  heroes: PlayerComparisonSharedHero[];
  nameA: string;
  nameB: string;
}>) {
  if (heroes.length === 0) {
    return <p className="ui-muted">The two players have no hero in common in this scope.</p>;
  }

  return (
    <>
      <div className="analytics-real-table-wrap">
        <table className="analytics-real-table cmp-table cmp-fit cmp-equal-cols an-stack an-stack-roomy">
          <thead>
            <tr>
              <th>Hero</th>
              <th className="cmp-a">
                <span className="cmp-th">
                  <SeriesMark series="A" />
                  {nameA}
                </span>
              </th>
              <th className="cmp-b">
                <span className="cmp-th">
                  <SeriesMark series="B" />
                  {nameB}
                </span>
              </th>
              <th>A − B</th>
            </tr>
          </thead>
          <tbody>
            {heroes.slice(0, 12).map((hero) => {
              const smallestSample = Math.min(
                hero.profileA?.gamesPlayed ?? 0,
                hero.profileB?.gamesPlayed ?? 0
              );

              return (
                <tr key={`${hero.heroId ?? hero.heroName ?? "hero"}-${hero.profileA?.profileId ?? "a"}-${hero.profileB?.profileId ?? "b"}`}>
                  <td>
                    <span className="an-hero-cell">
                      <HeroIcon iconUrl={hero.iconUrl} name={hero.heroName} size={28} />
                      <span className="an-hero-cell-text">
                        <strong>{hero.heroName ?? "Hero unavailable"}</strong>
                        {smallestSample < 3 ? <span>Small sample</span> : null}
                      </span>
                    </span>
                  </td>
                  <td data-label={`A · ${nameA}`}>{heroStatsSummary(hero.profileA)}</td>
                  <td data-label={`B · ${nameB}`}>{heroStatsSummary(hero.profileB)}</td>
                  <td data-label="A − B">
                    <HeroDeltaCell hero={hero} />
                  </td>
                </tr>
              );
            })}
          </tbody>
        </table>
      </div>
      <p className="cmp-delta-legend">
        A − B: <span className="cmp-delta-key is-a">green</span> means {nameA} is better,{" "}
        <span className="cmp-delta-key is-b">red</span> means {nameB} is better. The stronger the color, the bigger the gap.
        Fewer deaths counts as better.
      </p>
    </>
  );
}

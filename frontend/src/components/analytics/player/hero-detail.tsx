"use client";

import Link from "next/link";
import type { ReactNode } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import {
  formatDecimal,
  formatDuration,
  formatPlayedAt,
  formatWhole
} from "@/components/analytics/personal/personal-analytics-format";
import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { EmptyState, Section } from "@/components/ui/ui";
import { ownGamePath } from "@/lib/own-game-data";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type {
  HeroAnalytics,
  HeroCatalogStatus,
  HeroComparison,
  HeroDirection,
  HeroFormWindow,
  HeroMasteryV2,
  HeroMetric,
  HeroRecentForm,
  HeroRecentGame,
  HeroSelected
} from "@/lib/hero-analytics-data";
import {
  DIRECTION_LABELS,
  MASTERY_LABELS,
  formatHeroDelta,
  formatHeroMetric,
  heroDisplayName,
  heroMetricLabel,
  metricOf,
  playedWindowText,
  sampleLabel
} from "@/lib/hero-analytics-model";
import { classNames } from "@/lib/utils";

const VERDICT_PILL: Record<HeroMasteryV2["verdict"], string> = {
  INSUFFICIENT_DATA: "ui-pill",
  NEEDS_WORK: "ui-pill ui-pill-accent",
  STABLE: "ui-pill",
  STRONG: "ui-pill ui-pill-ok"
};

const DIRECTION_PILL: Record<HeroDirection, string> = {
  BETTER: "ui-pill ui-pill-ok",
  SIMILAR: "ui-pill",
  WORSE: "ui-pill ui-pill-accent"
};

/** Green when the change is good for the player, red when it is bad (the backend knows which way is better). */
function directionClass(direction: HeroDirection | null) {
  if (direction === "BETTER") {
    return "an-better";
  }
  return direction === "WORSE" ? "an-worse" : undefined;
}

/** A hero that is no longer current, or one the catalog does not know. */
export function HeroStatusPill({ status }: Readonly<{ status: HeroCatalogStatus }>) {
  if (status === "ACTIVE") {
    return null;
  }

  return (
    <span className="ui-pill an-hero-status" data-status={status}>
      {status === "INACTIVE" ? "Not current" : "Not in catalog"}
    </span>
  );
}

/** A metric's sample under its value: the games with a value, and "too few" under the minimum. */
export function SampleNote({ metric, minimumSample }: Readonly<{ metric: HeroMetric; minimumSample: number }>) {
  const label = sampleLabel(metric, minimumSample);

  return (
    <span className={classNames("an-cell-sub an-sample", label.insufficient && "is-few")} data-sufficient={!label.insufficient} title={label.title}>
      {label.short}
    </span>
  );
}

function Stat({ children, detail, label }: Readonly<{ children: ReactNode; detail?: ReactNode; label: string }>) {
  return (
    <div className="ui-stat">
      <span className="ui-label">{label}</span>
      <strong className="ui-stat-value">{children}</strong>
      {detail ? <span className="ui-muted">{detail}</span> : null}
    </div>
  );
}

function Verdict({ mastery }: Readonly<{ mastery: HeroMasteryV2 }>) {
  const label = MASTERY_LABELS[mastery.verdict];

  return (
    <div className="ui-card an-hero-verdict" data-testid="hero-verdict">
      <span className={VERDICT_PILL[mastery.verdict]} data-verdict={mastery.verdict}>
        {label.label}
      </span>
      <p>
        {label.text}
        {mastery.reason ? <span className="ui-muted"> {mastery.reason}</span> : null}
      </p>
    </div>
  );
}

function Summary({ minimumSample, selected, totalGames }: Readonly<{ minimumSample: number; selected: HeroSelected; totalGames: number }>) {
  const winRate = metricOf(selected.metrics.map((comparison) => comparison.hero), "winRate");
  const kda = metricOf(selected.metrics.map((comparison) => comparison.hero), "kda");
  const gpm = metricOf(selected.metrics.map((comparison) => comparison.hero), "gpm");

  return (
    <div className="ui-card an-stats" data-testid="hero-summary">
      <Stat
        detail={
          <>
            {selected.wins}–{selected.losses} W–L
            {selected.games < minimumSample ? <span className="an-few-label"> · too few</span> : null}
          </>
        }
        label="Games"
      >
        {selected.games}
      </Stat>
      <Stat detail={`of your ${totalGames} ${totalGames === 1 ? "game" : "games"} in these filters`} label="Share">
        {selected.usagePct === null ? "—" : `${selected.usagePct.toFixed(1)}%`}
      </Stat>
      <Stat detail={<SampleNote metric={winRate} minimumSample={minimumSample} />} label="Win rate">
        {formatHeroMetric("winRate", winRate.value)}
      </Stat>
      <Stat detail={<SampleNote metric={kda} minimumSample={minimumSample} />} label="KDA">
        {formatHeroMetric("kda", kda.value)}
      </Stat>
      <Stat detail={<SampleNote metric={gpm} minimumSample={minimumSample} />} label="GPM">
        {formatHeroMetric("gpm", gpm.value)}
      </Stat>
      <Stat detail="first and last game" label="Played">
        <span className="an-stat-small">{playedWindowText(selected.firstPlayedAt, selected.lastPlayedAt) ?? "—"}</span>
      </Stat>
    </div>
  );
}

function Comparison({
  baselineGames,
  comparisons,
  minimumSample
}: Readonly<{ baselineGames: number; comparisons: HeroComparison[]; minimumSample: number }>) {
  if (comparisons.length === 0) {
    return null;
  }

  return (
    <section className="an-subsection" data-testid="hero-baseline">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Against your average</h3>
          <p className="ui-section-desc">
            This hero against all your {baselineGames} {baselineGames === 1 ? "game" : "games"} in these filters. Better or worse is
            only called when both sides have at least {minimumSample} games with a value; for deaths, lower is better.
          </p>
        </div>
      </div>
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table an-table an-stack">
          <thead>
            <tr>
              <th scope="col">Per game</th>
              <th className="ui-num" scope="col">This hero</th>
              <th className="ui-num" scope="col">Your average</th>
              <th className="ui-num" scope="col">Difference</th>
              <th className="an-verdict-cell" scope="col">Verdict</th>
            </tr>
          </thead>
          <tbody>
            {comparisons.map((comparison) => (
              <tr data-metric={comparison.key} key={comparison.key}>
                <th scope="row">{heroMetricLabel(comparison.key)}</th>
                <td className="ui-num" data-label="This hero">
                  {formatHeroMetric(comparison.key, comparison.hero.value)}
                  <SampleNote metric={comparison.hero} minimumSample={minimumSample} />
                </td>
                <td className="ui-num" data-label="Your average">
                  {formatHeroMetric(comparison.key, comparison.baseline.value)}
                  <SampleNote metric={comparison.baseline} minimumSample={minimumSample} />
                </td>
                <td className={classNames("ui-num", directionClass(comparison.direction))} data-label="Difference">
                  {formatHeroDelta(comparison.key, comparison.delta)}
                </td>
                <td className="an-verdict-cell" data-label="Verdict">
                  {comparison.direction ? (
                    <span className={DIRECTION_PILL[comparison.direction]}>{DIRECTION_LABELS[comparison.direction]}</span>
                  ) : (
                    <span className="ui-muted" title="Too few games on one side to call it.">
                      Too few
                    </span>
                  )}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

const FORM_ROWS: { key: string; value: (window: HeroFormWindow) => number | null }[] = [
  { key: "winRate", value: (window) => window.winRate },
  { key: "kda", value: (window) => window.kda },
  { key: "gpm", value: (window) => window.avgGpm },
  { key: "xpm", value: (window) => window.avgXpm },
  { key: "heroDamage", value: (window) => window.avgHeroDamage },
  { key: "deaths", value: (window) => window.avgDeaths }
];

/** A game's result as a word for screen readers and as the strip's letter. */
function gameResult(won: boolean | null) {
  if (won === true) {
    return { letter: "W", word: "win" };
  }
  if (won === false) {
    return { letter: "L", word: "loss" };
  }
  return { letter: "?", word: "unknown" };
}

function ResultStrip({ games }: Readonly<{ games: HeroRecentGame[] }>) {
  const label = `Newest first: ${games.map((game) => gameResult(game.won).word).join(", ")}`;

  return (
    <ol aria-label={label} className="an-strip" data-testid="hero-form-strip">
      {games.map((game, index) => (
        <li
          className={classNames(game.won === true && "is-win", game.won === false && "is-loss", game.won === null && "is-missing")}
          key={`${game.matchGameId ?? "game"}-${index}`}
        >
          {gameResult(game.won).letter}
        </li>
      ))}
    </ol>
  );
}

type SparkPoint = { key: string; value: number; won: boolean | null };

function Sparkline({ format, label, points }: Readonly<{ format: (value: number) => string; label: string; points: SparkPoint[] }>) {
  if (points.length < 2) {
    return null;
  }

  const values = points.map((point) => point.value);
  const min = Math.min(...values);
  const range = Math.max(...values) - min || 1;
  const step = 100 / (points.length - 1);
  const coords = points.map((point, index) => ({ ...point, x: index * step, y: 34 - ((point.value - min) / range) * 28 }));

  return (
    <figure className="ui-card an-spark" data-testid="hero-form-trend">
      <figcaption>
        <span className="ui-label">{label}</span>
        <strong>{format(points.at(-1)?.value ?? 0)}</strong>
      </figcaption>
      <svg aria-hidden="true" focusable="false" preserveAspectRatio="none" viewBox="-3 0 106 40">
        <polyline points={coords.map((point) => `${point.x.toFixed(1)},${point.y.toFixed(1)}`).join(" ")} />
        {/* Zero-length lines with round caps: dots that stay round when the chart stretches. */}
        {coords.map((point) => (
          <line
            className={classNames(point.won === true && "is-win", point.won === false && "is-loss")}
            key={point.key}
            x1={point.x}
            x2={point.x}
            y1={point.y}
            y2={point.y}
          />
        ))}
      </svg>
      <span className="ui-muted an-spark-axis">
        {points.length} games, oldest to newest
      </span>
    </figure>
  );
}

function RecentForm({ form, totalGames }: Readonly<{ form: HeroRecentForm; totalGames: number }>) {
  const { comparable, current, previous, windowSize } = form;
  const oldestFirst = [...form.games].reverse();
  const series = [
    { format: (value: number) => value.toFixed(2), label: "KDA", pick: (game: HeroRecentGame) => game.kda },
    { format: (value: number) => formatWhole(value), label: "GPM", pick: (game: HeroRecentGame) => game.goldPerMinute },
    { format: (value: number) => formatWhole(value), label: "Hero damage", pick: (game: HeroRecentGame) => game.heroDamage },
    { format: (value: number) => formatDecimal(value, 0), label: "Deaths", pick: (game: HeroRecentGame) => game.deaths }
  ].map((item) => ({
    ...item,
    points: oldestFirst.flatMap((game, index) => {
      const value = item.pick(game);
      return value === null ? [] : [{ key: game.matchGameId ?? `game-${index}`, value, won: game.won }];
    })
  }));
  const changes = new Map(form.changes.map((change) => [change.key, change]));

  if (!current || current.games === 0) {
    return null;
  }

  const latest = current.games === 1 ? "game" : `${current.games} games`;

  return (
    <section className="an-subsection" data-testid="hero-form">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Recent form</h3>
          <p className="ui-section-desc">
            {comparable
              ? `Your last ${windowSize} games on this hero against the ${windowSize} before them.`
              : `Comparing your form needs ${windowSize * 2} games on this hero; you have ${totalGames}. Below are your latest ${latest}.`}
          </p>
        </div>
      </div>
      <div className="ui-card an-form-card">
        <ResultStrip games={form.games} />
        <div className="ui-table-wrap">
          <table className="ui-table an-table an-form-table an-stack" data-comparable={comparable} data-testid="hero-form-table">
            <thead>
              <tr>
                <th scope="col">Per game</th>
                <th className="ui-num" scope="col">
                  Last {current.games}
                  {current.games < windowSize ? <span className="an-cell-sub an-few-label">too few</span> : null}
                </th>
                {comparable && previous ? (
                  <>
                    <th className="ui-num" scope="col">Previous {previous.games}</th>
                    <th className="ui-num" scope="col">Change</th>
                  </>
                ) : null}
              </tr>
            </thead>
            <tbody>
              {FORM_ROWS.map((row) => {
                const change = changes.get(row.key);

                return (
                  <tr key={row.key}>
                    <th scope="row">{heroMetricLabel(row.key)}</th>
                    <td className="ui-num" data-label={`Last ${current.games}`}>
                      {formatHeroMetric(row.key, row.value(current))}
                    </td>
                    {comparable && previous ? (
                      <>
                        <td className="ui-num" data-label={`Previous ${previous.games}`}>
                          {formatHeroMetric(row.key, row.value(previous))}
                        </td>
                        <td className={classNames("ui-num", directionClass(change?.direction ?? null))} data-label="Change">
                          {formatHeroDelta(row.key, change?.delta ?? null)}
                        </td>
                      </>
                    ) : null}
                  </tr>
                );
              })}
            </tbody>
          </table>
        </div>
      </div>
      {series.some((item) => item.points.length >= 2) ? (
        <div className="an-sparks">
          {series.map((item) => (
            <Sparkline format={item.format} key={item.label} label={item.label} points={item.points} />
          ))}
        </div>
      ) : null}
    </section>
  );
}

function ResultPill({ won }: Readonly<{ won: boolean | null }>) {
  if (won === null) {
    return <span className="ui-pill an-result">?</span>;
  }

  return won ? <span className="ui-pill ui-pill-ok an-result">Win</span> : <span className="ui-pill ui-pill-accent an-result">Loss</span>;
}

function RecentGames({ games }: Readonly<{ games: HeroRecentGame[] }>) {
  if (games.length === 0) {
    return null;
  }

  return (
    <section className="an-subsection" data-testid="hero-games">
      <div className="ui-section-head">
        <div>
          <h3 className="ui-section-title">Recent games</h3>
          <p className="ui-section-desc">Your latest {games.length === 1 ? "game" : `${games.length} games`} on this hero, newest first.</p>
        </div>
      </div>
      <div className="ui-card ui-card-flush ui-table-wrap">
        <table className="ui-table an-table an-stack an-stack-wide">
          <thead>
            <tr>
              <th scope="col">Game</th>
              <th scope="col">Result</th>
              <th className="ui-num" scope="col">K/D/A</th>
              <th className="ui-num" scope="col">GPM / XPM</th>
              <th className="ui-num" scope="col">Hero damage</th>
              <th className="ui-num" scope="col">Length</th>
            </tr>
          </thead>
          <tbody>
            {games.map((game, index) => (
              <tr {...rowNavigation} key={`${game.matchGameId ?? "game"}-${index}`}>
                <td className="an-cell-full">
                  <strong>
                    {game.matchGameId && game.dotaMatchId ? (
                      <Link className="an-imports-link" data-row-link href={ownGamePath(game.dotaMatchId)} prefetch={false}>
                        {formatPlayedAt(game.playedAt)}
                      </Link>
                    ) : formatPlayedAt(game.playedAt)}
                  </strong>
                  <span className="an-cell-sub">
                    {[
                      game.context === "standalone" ? "Own import" : game.tournamentName,
                      game.dotaMatchId ? `Match ${game.dotaMatchId}` : null,
                      game.parsed ? null : "not parsed"
                    ]
                      .filter(Boolean)
                      .join(" · ") || "—"}
                  </span>
                </td>
                <td data-label="Result">
                  <ResultPill won={game.won} />
                </td>
                <td className="ui-num" data-label="K/D/A">
                  {game.kills ?? "—"}/{game.deaths ?? "—"}/{game.assists ?? "—"}
                  <span className="an-cell-sub">KDA {formatDecimal(game.kda)}</span>
                </td>
                <td className="ui-num" data-label="GPM / XPM">
                  {formatWhole(game.goldPerMinute)} / {formatWhole(game.experiencePerMinute)}
                </td>
                <td className="ui-num" data-label="Hero damage">
                  {formatWhole(game.heroDamage)}
                </td>
                <td className="ui-num" data-label="Length">
                  {formatDuration(game.durationSeconds)}
                </td>
              </tr>
            ))}
          </tbody>
        </table>
      </div>
    </section>
  );
}

function EmptyHero({ filtered, selected }: Readonly<{ filtered: boolean; selected: HeroSelected }>) {
  let title = filtered ? "No games on this hero in these filters." : "No games on this hero yet.";
  let detail = filtered
    ? "Try a wider time range, or clear the team or tournament filter."
    : "Tournament games and your own imports on this hero will show up here.";

  if (selected.hero.status === "UNKNOWN") {
    title = "DotaOps doesn't know this hero.";
    detail = "The link may be old. Pick a hero from the list above.";
  } else if (selected.outsideHeroFilter) {
    detail = "The hero filter is on another hero, so this one has no games here.";
  }

  return (
    <div data-testid="hero-empty">
      <EmptyState detail={detail} title={title} />
    </div>
  );
}

function body(analytics: HeroAnalytics, selected: HeroSelected, filtered: boolean) {
  if (selected.state === "EMPTY" || selected.games === 0) {
    return <EmptyHero filtered={filtered} selected={selected} />;
  }

  return (
    <div className="an-hero">
      {selected.mastery ? <Verdict mastery={selected.mastery} /> : null}
      <Summary minimumSample={analytics.minimumSample} selected={selected} totalGames={analytics.coverage.games} />
      <Comparison baselineGames={analytics.baseline.games} comparisons={selected.metrics} minimumSample={analytics.minimumSample} />
      <RecentForm form={selected.recentForm} totalGames={selected.games} />
      <RecentGames games={selected.recentForm.games} />
    </div>
  );
}

/** The picked hero: its verdict, numbers against the player's own average, recent form and recent games. */
export function HeroDetail({
  filtered,
  onClose,
  resource,
  selectedHeroId
}: Readonly<{
  filtered: boolean;
  onClose: () => void;
  resource: AnalyticsResource<HeroAnalytics>;
  selectedHeroId: string;
}>) {
  const analytics = resource.data;
  const selected = analytics?.selected?.hero.id === selectedHeroId ? analytics.selected : null;
  const loading = resource.status === "loading" && !selected;

  function content() {
    if (resource.status === "error") {
      return <PanelError message={resource.error ?? "This hero couldn't be loaded."} onRetry={resource.reload} />;
    }
    if (!analytics || !selected) {
      return loading ? <PanelLoading label="Loading the hero" /> : null;
    }
    return body(analytics, selected, filtered);
  }

  return (
    <Section
      action={
        <button className="ui-button ui-button-ghost ui-button-sm" onClick={onClose} type="button">
          Clear hero
        </button>
      }
      className="an-hero-panel"
      description={
        filtered ? "Your games on this hero in the selected filters." : "Your tournament games and own imports on this hero."
      }
      title={
        <span className="an-hero-title">
          <HeroIcon iconUrl={selected?.hero.iconUrl ?? null} name={selected?.hero.name ?? null} size={32} />
          <span data-testid="hero-detail-name">{selected ? heroDisplayName(selected.hero) : "Selected hero"}</span>
          {selected ? <HeroStatusPill status={selected.hero.status} /> : null}
        </span>
      }
    >
      <div aria-busy={loading} aria-live="polite">
        {content()}
      </div>
    </Section>
  );
}

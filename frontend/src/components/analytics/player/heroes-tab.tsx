"use client";

import { useEffect, useRef } from "react";

import { rowNavigation } from "@/components/ui/row-navigation";
import { HeroIcon } from "@/components/analytics/hero-icon";
import { HeroDetail, HeroStatusPill, SampleNote } from "@/components/analytics/player/hero-detail";
import { formatPlayedAt } from "@/components/analytics/personal/personal-analytics-format";
import { PanelError, PanelLoading, PersonalEmptyState } from "@/components/analytics/personal/personal-panel-states";
import { EmptyState, Section } from "@/components/ui/ui";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type { HeroAnalytics, HeroAnalyticsRow, HeroCatalogEntry } from "@/lib/hero-analytics-data";
import { formatHeroMetric, heroDisplayName, metricOf, unknownHeroesText } from "@/lib/hero-analytics-model";
import { classNames } from "@/lib/utils";

const TABLE_METRICS = [
  { key: "winRate", label: "Win rate" },
  { key: "kda", label: "KDA" },
  { key: "gpm", label: "GPM" },
  { key: "xpm", label: "XPM" },
  { key: "heroDamage", label: "Hero damage" }
] as const;

/**
 * A metric in the table. The row's Games column is the sample of every metric that has a value in all its games; a
 * metric with a value in fewer games says how many, and a sample under the minimum is marked as too few.
 */
function MetricCell({ label, metricKey, minimumSample, row }: Readonly<{ label: string; metricKey: string; minimumSample: number; row: HeroAnalyticsRow }>) {
  const metric = metricOf(row.metrics, metricKey);
  const partial = metric.value !== null && metric.games < row.games;

  return (
    <td
      className={classNames("ui-num", !metric.sufficient && "an-few")}
      data-label={label}
      data-sample={metric.games}
      data-sufficient={metric.sufficient}
    >
      {formatHeroMetric(metricKey, metric.value)}
      {partial ? <SampleNote metric={metric} minimumSample={minimumSample} /> : null}
    </td>
  );
}

function HeroTable({
  analytics,
  onSelectHero,
  selectedHeroId
}: Readonly<{
  analytics: HeroAnalytics;
  onSelectHero: (heroId: string) => void;
  selectedHeroId: string | null;
}>) {
  const { minimumSample } = analytics;

  return (
    <div className="ui-card ui-card-flush ui-table-wrap">
      <table className="ui-table an-table an-stack" data-testid="heroes-table">
        <thead>
          <tr>
            <th scope="col">Hero</th>
            <th className="ui-num" scope="col">Games</th>
            <th className="ui-num" scope="col">Share</th>
            {TABLE_METRICS.map((metric) => (
              <th className="ui-num" key={metric.key} scope="col">
                {metric.label}
              </th>
            ))}
            <th className="ui-num" scope="col">Last played</th>
          </tr>
        </thead>
        <tbody>
          {analytics.heroes.map((row, index) => {
            const heroId = row.hero.id;
            const name = heroDisplayName(row.hero);

            return (
              <tr
                {...rowNavigation}
                className={classNames(heroId && heroId === selectedHeroId && "an-row-selected")}
                data-hero-id={heroId ?? undefined}
                key={heroId ?? `hero-${index}`}
              >
                <td>
                  <span className="an-hero-cell">
                    <HeroIcon iconUrl={row.hero.iconUrl} name={row.hero.name} size={28} />
                    {heroId ? (
                      <button className="an-link-button" data-row-link onClick={() => onSelectHero(heroId)} type="button">
                        {name}
                      </button>
                    ) : (
                      name
                    )}
                    <HeroStatusPill status={row.hero.status} />
                  </span>
                </td>
                <td className="ui-num" data-label="Games" data-sufficient={row.sufficient}>
                  {row.games}
                  <span className="an-cell-sub">
                    {row.wins}–{row.losses}
                    {row.sufficient ? null : <span className="an-few-label"> · too few</span>}
                  </span>
                </td>
                <td className="ui-num" data-label="Share">
                  {row.usagePct === null ? "—" : `${row.usagePct.toFixed(1)}%`}
                </td>
                {TABLE_METRICS.map((metric) => (
                  <MetricCell key={metric.key} label={metric.label} metricKey={metric.key} minimumSample={minimumSample} row={row} />
                ))}
                <td className="ui-num" data-label="Last played">
                  {row.lastPlayedAt ? formatPlayedAt(row.lastPlayedAt) : "—"}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/** Opens any current hero, played or not. */
function HeroPicker({
  catalog,
  onSelectHero,
  selectedHeroId
}: Readonly<{
  catalog: AnalyticsResource<HeroCatalogEntry[]>;
  onSelectHero: (heroId: string | null) => void;
  selectedHeroId: string | null;
}>) {
  const heroes = catalog.data ?? [];
  const known = selectedHeroId === null || heroes.some((hero) => hero.id === selectedHeroId);

  return (
    <label className="an-filter-field an-hero-picker">
      <span className="ui-label">Open a hero</span>
      <select
        className="ui-input"
        data-testid="hero-picker"
        disabled={catalog.status === "error" || (catalog.data === null && catalog.status === "loading")}
        onChange={(event) => onSelectHero(event.target.value || null)}
        value={selectedHeroId ?? ""}
      >
        <option value="">{catalog.status === "error" ? "Heroes couldn't be loaded" : "Any hero…"}</option>
        {known ? null : <option value={selectedHeroId ?? ""}>Selected hero</option>}
        {heroes.map((hero) => (
          <option key={hero.id} value={hero.id}>
            {hero.name}
          </option>
        ))}
      </select>
    </label>
  );
}

function pendingImportsText(count: number) {
  if (count <= 0) {
    return null;
  }
  const subject = count === 1 ? "import is" : "imports are";
  return `${count} ${subject} still running; their games appear when they finish.`;
}

function CoverageNotes({ analytics }: Readonly<{ analytics: HeroAnalytics }>) {
  const { coverage } = analytics;
  const unknown = unknownHeroesText(analytics.unknownHeroes);
  const skipped = [
    coverage.unknownOutcomeGames > 0 ? `${coverage.unknownOutcomeGames} without a result` : null,
    coverage.missingPlayedAtGames > 0 ? `${coverage.missingPlayedAtGames} without a played time` : null
  ].filter(Boolean);
  const imports = pendingImportsText(coverage.pendingImports);

  if (!unknown && skipped.length === 0 && !imports) {
    return null;
  }

  return (
    <div className="ui-alert an-note" data-testid="heroes-coverage" role="note">
      {unknown ? <p data-testid="heroes-unknown">{unknown}</p> : null}
      {skipped.length > 0 ? <p>Not counted: {skipped.join(", ")}.</p> : null}
      {imports ? <p>{imports}</p> : null}
    </div>
  );
}

/**
 * Hero Analytics V2 (27. Nadgradi Hero Analytics na različico V2): every hero the player has played in the filters,
 * with each number's sample, and the detail of the hero picked (`selectedHeroId` in the URL). Picking a hero changes
 * only the detail: the table, its filters and the URL's filters stay as they are.
 */
export function HeroesTab({
  catalog,
  detail,
  filtered,
  onSelectHero,
  selectedHeroId,
  table
}: Readonly<{
  catalog: AnalyticsResource<HeroCatalogEntry[]>;
  detail: AnalyticsResource<HeroAnalytics>;
  filtered: boolean;
  onSelectHero: (heroId: string | null) => void;
  selectedHeroId: string | null;
  table: AnalyticsResource<HeroAnalytics>;
}>) {
  const analytics = table.data;
  const detailRef = useRef<HTMLDivElement | null>(null);
  const scrolledTo = useRef<string | null>(null);
  const tableLoaded = analytics !== null;
  const games = analytics?.coverage.games ?? 0;
  const gamesLabel = games === 1 ? "1 game" : `${games} games`;

  // A picked hero scrolls to its detail, once per pick. It waits for the table above, which moves it down.
  useEffect(() => {
    if (!selectedHeroId) {
      scrolledTo.current = null;
      return;
    }

    if (!tableLoaded || scrolledTo.current === selectedHeroId || !detailRef.current) {
      return;
    }

    scrolledTo.current = selectedHeroId;
    const reduced = window.matchMedia("(prefers-reduced-motion: reduce)").matches;
    detailRef.current.scrollIntoView({ behavior: reduced ? "auto" : "smooth", block: "start" });
  }, [selectedHeroId, tableLoaded]);

  function body() {
    if (table.status === "error") {
      return <PanelError message={table.error ?? "Heroes couldn't be loaded."} onRetry={table.reload} />;
    }
    if (analytics === null) {
      return <PanelLoading label="Loading your heroes" />;
    }
    if (analytics.heroes.length === 0) {
      return analytics.coverage.games > 0 ? (
        <>
          <EmptyState detail="Your games in these filters have no hero DotaOps knows." title="No heroes to show." />
          <CoverageNotes analytics={analytics} />
        </>
      ) : (
        <PersonalEmptyState filtered={filtered} pendingImports={analytics.coverage.pendingImports} />
      );
    }
    return (
      <>
        <HeroTable analytics={analytics} onSelectHero={onSelectHero} selectedHeroId={selectedHeroId} />
        <CoverageNotes analytics={analytics} />
      </>
    );
  }

  return (
    <>
      <Section
        action={<HeroPicker catalog={catalog} onSelectHero={onSelectHero} selectedHeroId={selectedHeroId} />}
        description={
          games > 0
            ? `${gamesLabel} in these filters, tournament games and your own imports. Pick a hero to see how you play it.`
            : "Your tournament games and your own imports. Pick a hero to see how you play it."
        }
        title="Heroes"
      >
        <div aria-busy={table.status === "loading"} aria-live="polite">
          {body()}
        </div>
      </Section>
      {selectedHeroId ? (
        <div className="an-hero-mastery-anchor" data-testid="hero-detail" ref={detailRef}>
          <HeroDetail filtered={filtered} onClose={() => onSelectHero(null)} resource={detail} selectedHeroId={selectedHeroId} />
        </div>
      ) : null}
    </>
  );
}

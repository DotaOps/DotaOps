"use client";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { HeroMasteryPanel } from "@/components/analytics/personal/hero-mastery-panel";
import { EmptyState, Section } from "@/components/ui/ui";
import type { AnalyticsResource } from "@/hooks/use-analytics-resource";
import type { AnalyticsFilters, PlayerHeroPerformance } from "@/lib/analytics-data";
import { classNames } from "@/lib/utils";

function formatPlayed(value: string | null) {
  if (!value) {
    return "—";
  }

  const parsed = new Date(value);
  return Number.isNaN(parsed.getTime())
    ? "—"
    : new Intl.DateTimeFormat("en", { day: "numeric", month: "short", year: "numeric" }).format(parsed);
}

function HeroTable({
  heroes,
  onSelectHero,
  selectedHeroId
}: Readonly<{
  heroes: PlayerHeroPerformance[];
  onSelectHero: (heroId: string) => void;
  selectedHeroId: string | null;
}>) {
  return (
    <div className="ui-card ui-card-flush ui-table-wrap">
      <table className="ui-table an-table an-stack" data-testid="heroes-table">
        <thead>
          <tr>
            <th>Hero</th>
            <th className="ui-num">Games</th>
            <th className="ui-num">W–L</th>
            <th className="ui-num">Win rate</th>
            <th className="ui-num">KDA</th>
            <th className="ui-num">GPM / XPM</th>
            <th className="ui-num">Last played</th>
          </tr>
        </thead>
        <tbody>
          {heroes.map((hero, index) => {
            const name = hero.heroName ?? "Unknown hero";

            return (
              <tr className={classNames(hero.heroId && hero.heroId === selectedHeroId && "an-row-selected")} key={hero.heroId ?? `hero-${index}`}>
                <td>
                  <span className="an-hero-cell">
                    <HeroIcon iconUrl={hero.iconUrl} name={hero.heroName} size={28} />
                    {hero.heroId ? (
                      <button className="an-link-button" onClick={() => onSelectHero(hero.heroId as string)} type="button">
                        {name}
                      </button>
                    ) : (
                      name
                    )}
                  </span>
                </td>
                <td className="ui-num" data-label="Games">
                  {hero.matches}
                </td>
                <td className="ui-num" data-label="W–L">
                  {hero.wins}–{hero.losses}
                </td>
                <td className="ui-num" data-label="Win rate">
                  {hero.winRate.toFixed(1)}%
                </td>
                <td className="ui-num" data-label="KDA">
                  {hero.avgKda.toFixed(2)}
                </td>
                <td className="ui-num" data-label="GPM / XPM">
                  {Math.round(hero.avgGpm)} / {Math.round(hero.avgXpm)}
                </td>
                <td className="ui-num" data-label="Last played">
                  {formatPlayed(hero.recentPlayedAt)}
                </td>
              </tr>
            );
          })}
        </tbody>
      </table>
    </div>
  );
}

/** Every hero the player has played, and the hero mastery drill-in for the one picked (heroId in the URL). */
export function HeroesTab({
  filters,
  onSelectHero,
  resource,
  selectedHeroId
}: Readonly<{
  filters: AnalyticsFilters;
  onSelectHero: (heroId: string | null) => void;
  resource: AnalyticsResource<PlayerHeroPerformance[]>;
  selectedHeroId: string | null;
}>) {
  const heroes = resource.data;
  const selectedHero = heroes?.find((hero) => hero.heroId === selectedHeroId) ?? null;

  return (
    <>
      <p className="ui-alert" role="note">
        Heroes counts tournament games only for now. Your own imports aren&apos;t included here yet; they are in Me.
      </p>
      <Section description="Pick a hero to see how you play it." title="Heroes">
        {resource.status === "error" ? (
          <PanelError message={resource.error ?? "Heroes couldn't be loaded."} onRetry={resource.reload} />
        ) : heroes === null ? (
          <PanelLoading label="Loading your heroes" />
        ) : heroes.length === 0 ? (
          <EmptyState detail="No tournament games match the selected filters." title="No hero data yet." />
        ) : (
          <HeroTable heroes={heroes} onSelectHero={onSelectHero} selectedHeroId={selectedHeroId} />
        )}
      </Section>
      {selectedHeroId ? (
        <div data-testid="hero-mastery">
          <HeroMasteryPanel
            filters={filters}
            heroId={selectedHeroId}
            heroName={selectedHero?.heroName ?? null}
            iconUrl={selectedHero?.iconUrl ?? null}
            onClose={() => onSelectHero(null)}
          />
        </div>
      ) : null}
    </>
  );
}

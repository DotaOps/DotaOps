"use client";

import { HeroIcon } from "@/components/analytics/hero-icon";
import { analyticsErrorMessage } from "@/components/analytics/analytics-errors";
import { HeroMasteryBaselineComparison } from "@/components/analytics/personal/hero-mastery-baseline-comparison";
import { HeroMasteryContextSummary } from "@/components/analytics/personal/hero-mastery-context-summary";
import { HeroMasteryNotes } from "@/components/analytics/personal/hero-mastery-notes";
import { HeroMasteryRecentMatches } from "@/components/analytics/personal/hero-mastery-recent-matches";
import { HeroMasterySummary } from "@/components/analytics/personal/hero-mastery-summary";
import { HeroMasteryTrends } from "@/components/analytics/personal/hero-mastery-trends";
import { PanelError, PanelLoading } from "@/components/analytics/personal/personal-panel-states";
import { EmptyState, Section } from "@/components/ui/ui";
import { useAnalyticsResource } from "@/hooks/use-analytics-resource";
import { getMyHeroMastery, type AnalyticsFilters } from "@/lib/analytics-data";
import { personalAnalyticsFilterKey } from "@/lib/personal-analytics-data";

/** How the player plays one hero: results, recent form, the comparison with their own average, and recent games. */
export function HeroMasteryPanel({
  filters,
  heroId,
  heroName,
  iconUrl = null,
  onClose,
  refreshVersion
}: Readonly<{
  filters: AnalyticsFilters;
  heroId: string;
  heroName: string | null;
  iconUrl?: string | null;
  onClose: () => void;
  refreshVersion: number;
}>) {
  const resource = useAnalyticsResource({
    enabled: true,
    errorMessage: analyticsErrorMessage,
    key: `${heroId}|${personalAnalyticsFilterKey(filters)}|${refreshVersion}`,
    load: (signal) => getMyHeroMastery(heroId, filters, signal)
  });
  const { data: mastery, error, status } = resource;
  const isLoading = status === "loading";

  const name = mastery?.heroName ?? heroName ?? "Selected hero";
  const isEmptyHero = Boolean(mastery && mastery.games === 0 && mastery.recentMatches.length === 0);
  const hasScopeFilters = Boolean(filters.teamId || filters.tournamentId || filters.from || filters.to);

  function body() {
    if (isLoading) {
      return <PanelLoading label={`Loading ${name}`} />;
    }

    if (error) {
      return <PanelError message={error} onRetry={resource.reload} />;
    }

    if (!mastery) {
      return null;
    }

    if (isEmptyHero) {
      return hasScopeFilters ? (
        <EmptyState detail="Try a wider time range, or clear the team or tournament filter." title="No games on this hero in these filters." />
      ) : (
        <EmptyState detail="Tournament games on this hero will show up here." title="No games on this hero yet." />
      );
    }

    return (
      <div className="an-hero">
        <HeroMasterySummary mastery={mastery} />
        <HeroMasteryTrends mastery={mastery} />
        <HeroMasteryBaselineComparison comparisons={mastery.comparisonToPlayerOverallBaseline} />
        <HeroMasteryNotes notes={mastery.deterministicNotes} />
        <HeroMasteryContextSummary contextSummary={mastery.contextSummary} />
        <HeroMasteryRecentMatches matches={mastery.recentMatches} />
      </div>
    );
  }

  return (
    <Section
      action={(
        <button className="ui-button ui-button-ghost ui-button-sm" onClick={onClose} type="button">
          Clear hero
        </button>
      )}
      className="an-hero-panel"
      description={hasScopeFilters ? "Your tournament games on this hero in the selected filters." : "Your tournament games on this hero."}
      title={(
        <span className="an-hero-title">
          <HeroIcon iconUrl={iconUrl} name={mastery?.heroName ?? heroName} size={32} />
          <span>{name}</span>
        </span>
      )}
    >
      <div aria-busy={isLoading} aria-live="polite">
        {body()}
      </div>
    </Section>
  );
}

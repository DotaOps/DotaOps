"use client";

import { useEffect, useRef, useState } from "react";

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
import { getMyHeroMastery, type AnalyticsFilters, type HeroMasteryResponse } from "@/lib/analytics-data";

/** How the player plays one hero: results, recent form, the comparison with their own average, and recent games. */
export function HeroMasteryPanel({
  filters,
  heroId,
  heroName,
  iconUrl = null,
  onClose
}: Readonly<{
  filters: AnalyticsFilters;
  heroId: string;
  heroName: string | null;
  iconUrl?: string | null;
  onClose: () => void;
}>) {
  const [error, setError] = useState<string | null>(null);
  const [isLoading, setIsLoading] = useState(true);
  const [mastery, setMastery] = useState<HeroMasteryResponse | null>(null);
  const [retryNonce, setRetryNonce] = useState(0);
  const requestSerial = useRef(0);

  useEffect(() => {
    let cancelled = false;
    const requestId = requestSerial.current + 1;
    requestSerial.current = requestId;
    const isCurrent = () => !cancelled && requestSerial.current === requestId;

    async function loadMastery() {
      await Promise.resolve();

      if (!isCurrent()) {
        return;
      }

      setError(null);
      setIsLoading(true);
      setMastery(null);

      try {
        const nextMastery = await getMyHeroMastery(heroId, filters);

        if (isCurrent()) {
          setMastery(nextMastery);
        }
      } catch (loadError) {
        if (isCurrent()) {
          setError(analyticsErrorMessage(loadError));
        }
      } finally {
        if (isCurrent()) {
          setIsLoading(false);
        }
      }
    }

    void loadMastery();

    return () => {
      cancelled = true;
      requestSerial.current += 1;
    };
  }, [filters, heroId, retryNonce]);

  const name = mastery?.heroName ?? heroName ?? "Selected hero";
  const isEmptyHero = Boolean(mastery && mastery.games === 0 && mastery.recentMatches.length === 0);
  const hasScopeFilters = Boolean(filters.teamId || filters.tournamentId || filters.from || filters.to);

  function body() {
    if (isLoading) {
      return <PanelLoading label={`Loading ${name}`} />;
    }

    if (error) {
      return <PanelError message={error} onRetry={() => setRetryNonce((current) => current + 1)} />;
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

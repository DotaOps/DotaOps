import { PlayerHeroPerformanceTable } from "@/components/analytics/analytics-tables";
import { SeriesMark, type Series } from "@/components/analytics/comparison/comparison-summary";
import type { PlayerHeroPerformance } from "@/lib/analytics-data";

/** One player's hero pool in a comparison: only that player's games, never mixed with the other side. */
export function PlayerHeroDetailsPanel({
  heroDetails,
  playerName,
  series
}: Readonly<{
  heroDetails: PlayerHeroPerformance[];
  playerName: string;
  series: Series;
}>) {
  return (
    <div className={`cmp-${series.toLowerCase()}`} data-testid={`player-hero-pool-${series.toLowerCase()}`}>
      <h3 className="cmp-pool-title">
        <SeriesMark series={series} />
        {playerName}
        <span className="ui-muted">· hero pool</span>
      </h3>
      {heroDetails.length > 0 ? (
        <PlayerHeroPerformanceTable heroes={heroDetails} />
      ) : (
        <p className="ui-muted">No hero data for this player in this scope.</p>
      )}
    </div>
  );
}

package si.um.feri.dotaops.backend.analytics.web;

import java.util.List;
import java.util.UUID;

/**
 * Team Compare V2. Team A and team B stay two separate series everywhere, hero metrics included; there is no A+B
 * aggregate. {@code recentMatches} lists only head-to-head games (both teams played).
 */
public record TeamComparisonResponse(
        UUID teamAId,
        UUID teamBId,
        AnalyticsComparisonFiltersResponse filters,
        ComparisonSummaryResponse summary,
        TeamMetricsResponse teamA,
        TeamMetricsResponse teamB,
        List<TeamMetricsResponse> teams,
        TeamMetricsDeltaResponse delta,
        List<TeamHeroMetricsResponse> teamAHeroes,
        List<TeamHeroMetricsResponse> teamBHeroes,
        List<TeamHeroComparisonResponse> heroComparisons,
        List<AnalyticsMatchHistoryResponse> recentMatches
) {
}

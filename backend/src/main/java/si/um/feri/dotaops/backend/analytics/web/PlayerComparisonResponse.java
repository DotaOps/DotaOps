package si.um.feri.dotaops.backend.analytics.web;

import java.util.List;
import java.util.UUID;

/**
 * Player Compare V2. Both players are read from the same server-derived application scope ({@code summary.scope});
 * every per-player list belongs to one side only.
 */
public record PlayerComparisonResponse(
        UUID profileAId,
        UUID profileBId,
        AnalyticsComparisonFiltersResponse filters,
        ComparisonSummaryResponse summary,
        PlayerMetricsResponse playerA,
        PlayerMetricsResponse playerB,
        List<PlayerMetricsResponse> players,
        List<AnalyticsMatchHistoryResponse> recentMatches,
        PlayerComparisonHeadlineResponse headlineComparison,
        List<PlayerHeroPerformanceResponse> profileAHeroDetails,
        List<PlayerHeroPerformanceResponse> profileBHeroDetails,
        List<PlayerComparisonSharedHeroResponse> sharedHeroComparisons,
        List<PlayerComparisonMatchResponse> enrichedMatchHistory,
        List<PlayerComparisonWarningResponse> warnings
) {
}

package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * The player's own games against OpenDota's per-hero benchmarks (#165, docs/reference/analytics-benchmarks.md section 3).
 *
 * @param gamesWithoutBenchmarks the player's own games with a played-at time but no benchmarks object
 */
public record PersonalBenchmarksResponse(
        OffsetDateTime asOf,
        String cohort,
        int window,
        int gamesInWindow,
        int gamesWithoutBenchmarks,
        int minimumGames,
        PersonalAnalyticsState state,
        List<Metric> metrics
) {

    /**
     * @param percentile the median of the per-game percentiles (0–100, higher is better); {@code null} below the
     *                   minimum
     * @param medianValue the median raw value over the same games
     */
    public record Metric(
            String key,
            int games,
            Integer percentile,
            BigDecimal medianValue,
            PersonalAnalyticsState state
    ) {
    }
}

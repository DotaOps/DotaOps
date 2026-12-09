package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * A team's players against the DotaOps cohort at their position (#165, docs/reference/analytics-benchmarks.md section 4).
 * Holds only the team's own players; other cohort members appear only as a cohort size and median.
 */
public record TeamBenchmarksResponse(
        OffsetDateTime asOf,
        TeamRef team,
        Scope scope,
        String cohort,
        int minimumGames,
        int minimumCohort,
        List<Player> players
) {

    public record TeamRef(UUID id, String name) {
    }

    public record Scope(
            String access,
            UUID tournamentId,
            String tournamentName,
            OffsetDateTime from,
            OffsetDateTime to
    ) {
    }

    /** @param games the player's eligible games at {@code position} in the scope, for any team */
    public record Player(
            UUID profileId,
            String displayName,
            int position,
            int games,
            boolean currentMember,
            List<Metric> metrics
    ) {
    }

    /**
     * @param cohortMedian {@code null} when the cohort is below the minimum, so a small cohort never shows one other
     *                     player's value
     * @param percentile mid-rank, 0–100, higher is better (deaths already inverted); {@code null} below a minimum
     */
    public record Metric(
            String key,
            boolean higherIsBetter,
            BigDecimal value,
            int games,
            int cohortSize,
            BigDecimal cohortMedian,
            Integer percentile,
            PersonalAnalyticsState state
    ) {
    }
}

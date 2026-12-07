package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.util.Map;
import java.util.UUID;

/**
 * One player at one position in the team benchmark scope (#165): their eligible games there, how many of those they
 * played for the requested team, and each metric's value with the number of games behind it. Never returned as-is:
 * only the requested team's players reach the response.
 */
public record BenchmarkCohortEntry(
        UUID profileId,
        String displayName,
        int position,
        int games,
        int teamGames,
        Map<TeamBenchmarkMetric, MetricValue> metrics
) {

    /** A metric value ({@code null} when no game has it) and the games it is built from. */
    public record MetricValue(BigDecimal value, int games) {
    }
}

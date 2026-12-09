package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/** {@code GET /api/me/analytics/form} (#164), as docs/reference/personal-analytics-snapshot-api.md describes it. */
public record PersonalAnalyticsFormResponse(
        OffsetDateTime asOf,
        PersonalAnalyticsFiltersResponse filters,
        PersonalAnalyticsState state,
        int minimumSample,
        int totalGames,
        List<Window> windows,
        Splits splits
) {

    public record Window(int size, WindowStats current, WindowStats previous, boolean complete, boolean comparable) {
    }

    public record WindowStats(
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt,
            List<String> results
    ) {
    }

    public record Splits(List<Split> side, int sideUnknownGames, List<Split> context) {
    }

    public record Split(
            String key,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            boolean insufficient
    ) {
    }
}

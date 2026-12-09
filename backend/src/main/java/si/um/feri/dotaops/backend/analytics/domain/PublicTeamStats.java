package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A row of the public teams table ({@code docs/reference/public-analytics-api.md}, section 6). Only complete games (all ten
 * player rows) count; the per-game averages are means over games of the sum over the team's five rows.
 */
public record PublicTeamStats(
        UUID teamId,
        String name,
        String tag,
        String slug,
        String logoUrl,
        int games,
        int wins,
        int losses,
        BigDecimal winRate,
        int series,
        int seriesWins,
        int seriesLosses,
        BigDecimal avgKills,
        BigDecimal avgDeaths,
        BigDecimal avgAssists,
        BigDecimal avgGpm,
        BigDecimal avgXpm,
        BigDecimal avgLastHits,
        BigDecimal avgDenies,
        BigDecimal avgDurationSeconds,
        BigDecimal avgDurationWinsSeconds,
        BigDecimal avgDurationLossesSeconds
) {
}

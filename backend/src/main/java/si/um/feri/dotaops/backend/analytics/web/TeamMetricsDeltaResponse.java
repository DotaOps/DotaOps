package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;

/** Team A minus team B for the headline team metrics. A value is null when either side has no value. */
public record TeamMetricsDeltaResponse(
        int gamesPlayed,
        int wins,
        int losses,
        BigDecimal winRate,
        BigDecimal avgKda,
        BigDecimal avgKills,
        BigDecimal avgDeaths,
        BigDecimal avgAssists,
        BigDecimal avgGpm,
        BigDecimal avgXpm,
        BigDecimal avgHeroDamage
) {
}

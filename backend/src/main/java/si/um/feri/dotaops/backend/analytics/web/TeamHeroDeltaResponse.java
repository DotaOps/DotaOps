package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;

/** Team A minus team B for one hero. A value is null when either side has no value. */
public record TeamHeroDeltaResponse(
        int gamesPlayed,
        BigDecimal winRate,
        BigDecimal pickRate,
        BigDecimal kda,
        BigDecimal avgDeaths,
        BigDecimal avgGpm,
        BigDecimal avgXpm,
        BigDecimal avgHeroDamage
) {
}

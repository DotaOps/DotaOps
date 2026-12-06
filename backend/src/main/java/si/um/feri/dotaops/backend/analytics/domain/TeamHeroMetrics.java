package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * One hero for one team in a team comparison. Every number counts only that team's rows, and the pick rate divides
 * by that team's own eligible games ({@code teamGames}), never by both teams together.
 */
public record TeamHeroMetrics(
        UUID teamId,
        UUID heroId,
        Integer dotaHeroId,
        String name,
        String localizedName,
        String iconUrl,
        int teamGames,
        int gamesPlayed,
        int wins,
        int losses,
        BigDecimal winRate,
        BigDecimal pickRate,
        BigDecimal kda,
        BigDecimal avgKills,
        BigDecimal avgDeaths,
        BigDecimal avgAssists,
        BigDecimal avgGpm,
        BigDecimal avgXpm,
        BigDecimal avgHeroDamage
) {
}

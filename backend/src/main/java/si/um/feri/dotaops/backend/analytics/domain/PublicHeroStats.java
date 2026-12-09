package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A row of the public heroes table ({@code docs/reference/public-analytics-api.md}, section 4). Rates are percentages; rates and
 * averages are rounded to two decimals, and null when nothing was measured. {@code bans}, {@code banRate} and
 * {@code contestRate} are null when the table is filtered by position.
 */
public record PublicHeroStats(
        UUID heroId,
        Integer dotaHeroId,
        String name,
        String slug,
        String iconUrl,
        String imageUrl,
        int games,
        int wins,
        int losses,
        BigDecimal winRate,
        int radiantGames,
        BigDecimal radiantWinRate,
        int direGames,
        BigDecimal direWinRate,
        BigDecimal pickRate,
        Integer bans,
        BigDecimal banRate,
        BigDecimal contestRate,
        BigDecimal avgKills,
        BigDecimal avgDeaths,
        BigDecimal avgAssists,
        BigDecimal kda,
        BigDecimal avgGpm,
        BigDecimal avgXpm,
        BigDecimal avgLastHits,
        BigDecimal avgDenies,
        BigDecimal avgLevel,
        BigDecimal avgHeroDamage,
        BigDecimal avgTowerDamage,
        BigDecimal avgHealing,
        BigDecimal avgNetWorth
) {
}

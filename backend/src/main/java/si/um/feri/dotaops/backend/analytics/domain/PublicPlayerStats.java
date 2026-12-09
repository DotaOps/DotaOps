package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * A row of the public players table ({@code docs/reference/public-analytics-api.md}, section 5): one linked profile. The team is
 * the one the player has the most counted rows for in scope; the name is the only profile field shown.
 */
public record PublicPlayerStats(
        UUID profileId,
        String name,
        UUID teamId,
        String teamName,
        String teamSlug,
        String teamLogoUrl,
        int games,
        int wins,
        int losses,
        BigDecimal winRate,
        Integer mostPlayedPosition,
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

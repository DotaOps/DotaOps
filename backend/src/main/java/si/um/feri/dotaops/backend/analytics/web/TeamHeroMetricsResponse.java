package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.TeamHeroMetrics;

/** One hero for one team; {@code pickRate} = {@code gamesPlayed} / {@code teamGames} of that team only. */
public record TeamHeroMetricsResponse(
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

    public static TeamHeroMetricsResponse from(TeamHeroMetrics metrics) {
        return new TeamHeroMetricsResponse(
                metrics.teamId(),
                metrics.heroId(),
                metrics.dotaHeroId(),
                metrics.name(),
                metrics.localizedName(),
                metrics.iconUrl(),
                metrics.teamGames(),
                metrics.gamesPlayed(),
                metrics.wins(),
                metrics.losses(),
                metrics.winRate(),
                metrics.pickRate(),
                metrics.kda(),
                metrics.avgKills(),
                metrics.avgDeaths(),
                metrics.avgAssists(),
                metrics.avgGpm(),
                metrics.avgXpm(),
                metrics.avgHeroDamage());
    }
}

package si.um.feri.dotaops.backend.analytics.web;

import java.util.UUID;

/**
 * A hero both teams played: each team's own row side by side, and A minus B.
 *
 * @param sufficientSample true when both teams played the hero at least {@code minimumGames} times
 */
public record TeamHeroComparisonResponse(
        UUID heroId,
        Integer dotaHeroId,
        String heroName,
        String iconUrl,
        TeamHeroMetricsResponse teamA,
        TeamHeroMetricsResponse teamB,
        TeamHeroDeltaResponse delta,
        boolean sufficientSample,
        int minimumGames
) {
}

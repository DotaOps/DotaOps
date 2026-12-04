package si.um.feri.dotaops.backend.analytics.domain;

import java.util.UUID;

/**
 * How many games one side of a comparison has in the comparison scope, and what was left out.
 *
 * @param eligibleGames games with a known result that the side's metrics count (its own denominator)
 * @param unknownOutcomeGames games in scope that were left out because the result is unknown
 * @param missingHeroRows eligible rows without an internal hero, left out of the hero metrics only
 */
public record ComparisonSideCoverage(
        UUID id,
        String name,
        int eligibleGames,
        int unknownOutcomeGames,
        int missingHeroRows
) {
}

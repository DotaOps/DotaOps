package si.um.feri.dotaops.backend.analytics.web;

import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.ComparisonSideCoverage;

/**
 * One side (series A or B) of a comparison: its sample, coverage and sample state.
 *
 * @param state EMPTY (no eligible games), INSUFFICIENT_DATA (below {@code minimumGames}) or OK
 */
public record ComparisonSideResponse(
        String series,
        UUID id,
        String name,
        String state,
        int eligibleGames,
        int minimumGames,
        int unknownOutcomeGames,
        int missingHeroRows
) {

    public static ComparisonSideResponse from(String series, ComparisonSideCoverage coverage, int minimumGames) {
        String state = coverage.eligibleGames() == 0
                ? "EMPTY"
                : coverage.eligibleGames() < minimumGames ? "INSUFFICIENT_DATA" : "OK";
        return new ComparisonSideResponse(
                series,
                coverage.id(),
                coverage.name(),
                state,
                coverage.eligibleGames(),
                minimumGames,
                coverage.unknownOutcomeGames(),
                coverage.missingHeroRows());
    }
}

package si.um.feri.dotaops.backend.analytics.web;

import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.domain.ComparisonSideCoverage;

import static org.assertj.core.api.Assertions.assertThat;

class ComparisonSummaryResponseTest {

    private static final ComparisonScopeResponse SCOPE =
            new ComparisonScopeResponse("PUBLIC", "public", null, null, "Public tournament games only.");

    @Test
    void bothSidesWithoutGamesIsEmpty() {
        ComparisonSummaryResponse summary = summary(0, 0);

        assertThat(summary.status()).isEqualTo("EMPTY");
        assertThat(summary.sideA().state()).isEqualTo("EMPTY");
        assertThat(summary.sideB().state()).isEqualTo("EMPTY");
    }

    @Test
    void oneSideWithoutGamesIsNotComparableAndNamesThatSide() {
        ComparisonSummaryResponse summary = summary(12, 0);

        assertThat(summary.status()).isEqualTo("NOT_COMPARABLE");
        assertThat(summary.message()).startsWith("Side B");
        assertThat(summary.sideA().state()).isEqualTo("OK");
    }

    @Test
    void aLargeSideDoesNotHideASmallOne() {
        ComparisonSummaryResponse summary = summary(40, 4);

        assertThat(summary.status()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(summary.sideA().state()).isEqualTo("OK");
        assertThat(summary.sideB().state()).isEqualTo("INSUFFICIENT_DATA");
        assertThat(summary.sideB().minimumGames()).isEqualTo(5);
    }

    @Test
    void bothSidesAtTheMinimumAreComparable() {
        ComparisonSummaryResponse summary = summary(5, 5);

        assertThat(summary.status()).isEqualTo("COMPARABLE");
        assertThat(summary.sideA().series()).isEqualTo("A");
        assertThat(summary.sideB().series()).isEqualTo("B");
    }

    private ComparisonSummaryResponse summary(int gamesA, int gamesB) {
        return ComparisonSummaryResponse.of(
                SCOPE,
                ComparisonSideResponse.from("A", coverage("Side A", gamesA), 5),
                ComparisonSideResponse.from("B", coverage("Side B", gamesB), 5));
    }

    private ComparisonSideCoverage coverage(String name, int games) {
        return new ComparisonSideCoverage(UUID.randomUUID(), name, games, 0, 0);
    }
}

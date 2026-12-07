package si.um.feri.dotaops.backend.analytics.web;

/**
 * Whether A and B can be compared in the resolved scope.
 *
 * <ul>
 *   <li>EMPTY: neither side has an eligible game in the scope.</li>
 *   <li>NOT_COMPARABLE: one side has no eligible game, so there is nothing shared to compare.</li>
 *   <li>INSUFFICIENT_DATA: both sides have games, but at least one is below the minimum sample. Raw values are
 *   still returned; the larger side never hides the smaller one.</li>
 *   <li>COMPARABLE: both sides reach the minimum sample.</li>
 * </ul>
 */
public record ComparisonSummaryResponse(
        String status,
        String message,
        ComparisonScopeResponse scope,
        ComparisonSideResponse sideA,
        ComparisonSideResponse sideB
) {

    public static ComparisonSummaryResponse of(
            ComparisonScopeResponse scope,
            ComparisonSideResponse sideA,
            ComparisonSideResponse sideB
    ) {
        if (sideA.eligibleGames() == 0 && sideB.eligibleGames() == 0) {
            return new ComparisonSummaryResponse(
                    "EMPTY", "Neither side has games in this scope.", scope, sideA, sideB);
        }
        if (sideA.eligibleGames() == 0 || sideB.eligibleGames() == 0) {
            ComparisonSideResponse empty = sideA.eligibleGames() == 0 ? sideA : sideB;
            return new ComparisonSummaryResponse(
                    "NOT_COMPARABLE", empty.name() + " has no games in this scope.", scope, sideA, sideB);
        }
        if (!"OK".equals(sideA.state()) || !"OK".equals(sideB.state())) {
            return new ComparisonSummaryResponse(
                    "INSUFFICIENT_DATA",
                    "At least one side has fewer than " + Math.max(sideA.minimumGames(), sideB.minimumGames())
                            + " games, so differences are not reliable yet.",
                    scope,
                    sideA,
                    sideB);
        }
        return new ComparisonSummaryResponse("COMPARABLE", "Both sides have enough games.", scope, sideA, sideB);
    }
}

package si.um.feri.dotaops.backend.analytics.insight;

/**
 * The confidence method {@value #METHOD} (docs/reference/insights.md and docs/reference/analytics-metric-dictionary.md, "Insight
 * confidence"). A comparison becomes an insight only when its sample reaches the rule's minimum, at least
 * {@value #MINIMUM_COVERAGE} of its games have the metric, its |z| reaches the Bonferroni bound for the rule's
 * comparisons and the product of the three factors reaches {@value #MEDIUM}.
 */
public final class InsightConfidence {

    public static final String METHOD = "confidence-v1";
    /** The family-wise two-sided error rate of one rule, split over its comparisons. */
    public static final double FAMILY_ALPHA = 0.10;
    public static final double MINIMUM_COVERAGE = 0.6;
    public static final double HIGH = 0.75;
    public static final double MEDIUM = 0.45;

    private InsightConfidence() {
    }

    /** The |z| a comparison needs when its rule makes {@code comparisons} of them: Φ⁻¹(1 − α / 2k). */
    public static double requiredZ(int comparisons) {
        return -InsightStatistics.normalQuantile(FAMILY_ALPHA / (2.0 * Math.max(1, comparisons)));
    }

    /** {@code n / full}, at most 1: a sample of {@code full} games or more counts in full. */
    public static double sampleFactor(int games, int full) {
        return Math.min(1.0, (double) games / full);
    }

    /** 0.5 at the required |z|, 1 one z unit above it. */
    public static double stabilityFactor(double absoluteZ, double requiredZ) {
        return Math.max(0.0, Math.min(1.0, 0.5 + 0.5 * (absoluteZ - requiredZ)));
    }

    /** {@code null} below {@link #MEDIUM}. */
    public static InsightFeed.Level level(double score) {
        if (score >= HIGH) {
            return InsightFeed.Level.HIGH;
        }
        return score >= MEDIUM ? InsightFeed.Level.MEDIUM : null;
    }
}

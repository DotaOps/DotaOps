package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Collection;
import java.util.List;
import java.util.Objects;

/** The benchmark arithmetic of #165 (docs/reference/analytics-benchmarks.md): mid-rank percentiles and medians. */
final class Percentiles {

    private Percentiles() {
    }

    /**
     * {@code round(100 × (B + E / 2) / N)}: B cohort values worse than {@code value}, E values equal to it (the player
     * included, so {@code cohort} must contain {@code value}), N the cohort size. Halves round up.
     */
    static int midRank(Collection<BigDecimal> cohort, BigDecimal value, boolean higherIsBetter) {
        Objects.requireNonNull(value, "value");
        long worse = 0;
        long equal = 0;
        for (BigDecimal other : cohort) {
            int comparison = other.compareTo(value);
            if (comparison == 0) {
                equal++;
            } else if (higherIsBetter ? comparison < 0 : comparison > 0) {
                worse++;
            }
        }
        if (equal == 0) {
            throw new IllegalArgumentException("The cohort must contain the value being ranked.");
        }
        return BigDecimal.valueOf((2 * worse + equal) * 100)
                .divide(BigDecimal.valueOf(2L * cohort.size()), 0, RoundingMode.HALF_UP)
                .intValueExact();
    }

    /** The median, the mean of the two middle values for an even count; {@code null} for no values. */
    static BigDecimal median(List<BigDecimal> values) {
        if (values.isEmpty()) {
            return null;
        }
        List<BigDecimal> sorted = values.stream().sorted().toList();
        int middle = sorted.size() / 2;
        if (sorted.size() % 2 == 1) {
            return sorted.get(middle);
        }
        return sorted.get(middle - 1).add(sorted.get(middle)).divide(BigDecimal.valueOf(2), 6, RoundingMode.HALF_UP);
    }
}

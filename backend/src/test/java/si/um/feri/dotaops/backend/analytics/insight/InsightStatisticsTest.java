package si.um.feri.dotaops.backend.analytics.insight;

import java.util.List;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.insight.InsightStatistics.Comparison;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

class InsightStatisticsTest {

    @Test
    void normalQuantileMatchesKnownValues() {
        assertThat(InsightStatistics.normalQuantile(0.5)).isCloseTo(0.0, within(1e-9));
        assertThat(InsightStatistics.normalQuantile(0.975)).isCloseTo(1.959964, within(1e-5));
        assertThat(InsightStatistics.normalQuantile(0.05)).isCloseTo(-1.644854, within(1e-5));
        assertThat(InsightStatistics.normalQuantile(0.995)).isCloseTo(2.575829, within(1e-5));
        assertThat(InsightStatistics.normalQuantile(1e-10)).isCloseTo(-6.361341, within(1e-4));
    }

    @Test
    void studentTBecomesTheZWithTheSameTwoSidedP() {
        // t = 2.228 with 10 degrees of freedom has p = 0.05, as z = 1.96 does.
        assertThat(InsightStatistics.zFromT(2.228, 10)).isCloseTo(1.96, within(0.002));
        assertThat(InsightStatistics.zFromT(-2.228, 10)).isCloseTo(-1.96, within(0.002));
        // t = 4.303 with 2 degrees of freedom has p = 0.05 too: a small sample needs a larger t.
        assertThat(InsightStatistics.zFromT(4.303, 2)).isCloseTo(1.96, within(0.002));
        // Many degrees of freedom: t and z agree.
        assertThat(InsightStatistics.zFromT(2.5, 100_000)).isCloseTo(2.5, within(0.001));
        assertThat(InsightStatistics.zFromT(0, 5)).isZero();
        // A huge t from three values is still only three values.
        assertThat(InsightStatistics.zFromT(1e6, 3)).isBetween(8.0, InsightStatistics.Z_CAP);
        assertThat(InsightStatistics.zFromT(Double.POSITIVE_INFINITY, Double.NaN)).isEqualTo(InsightStatistics.Z_CAP);
    }

    @Test
    void incompleteBetaAndGammaAreRight() {
        assertThat(InsightStatistics.regularizedIncompleteBeta(0.5, 3, 3)).isCloseTo(0.5, within(1e-12));
        assertThat(InsightStatistics.regularizedIncompleteBeta(0.3, 1, 1)).isCloseTo(0.3, within(1e-12));
        assertThat(InsightStatistics.lnGamma(5)).isCloseTo(Math.log(24), within(1e-10));
        assertThat(InsightStatistics.lnGamma(0.5)).isCloseTo(Math.log(Math.sqrt(Math.PI)), within(1e-10));
    }

    @Test
    void proportionTests() {
        Comparison two = InsightStatistics.twoProportion(7, 10, 3, 10);
        assertThat(two.test()).isEqualTo(InsightStatistics.TWO_PROPORTION);
        assertThat(two.delta()).isCloseTo(0.4, within(1e-12));
        assertThat(two.z()).isCloseTo(0.4 / Math.sqrt(0.25 * 0.2), within(1e-9));

        Comparison one = InsightStatistics.oneProportion(32, 50, 0.5);
        assertThat(one.subject()).isCloseTo(0.64, within(1e-12));
        assertThat(one.z()).isCloseTo(0.14 / Math.sqrt(0.25 / 50), within(1e-9));

        // No difference is no signal, even with no spread at all.
        assertThat(InsightStatistics.twoProportion(5, 5, 5, 5).z()).isZero();
    }

    @Test
    void meanTests() {
        Comparison welch = InsightStatistics.welch(List.of(10.0, 12.0, 11.0, 13.0), List.of(5.0, 6.0, 4.0, 5.0));
        assertThat(welch.delta()).isCloseTo(6.5, within(1e-12));
        assertThat(welch.z()).isPositive().isLessThan(InsightStatistics.Z_CAP);

        // Identical values on both sides with a difference: as stable as it gets.
        assertThat(InsightStatistics.welch(List.of(3.0, 3.0), List.of(1.0, 1.0)).z()).isEqualTo(InsightStatistics.Z_CAP);
        assertThat(InsightStatistics.welch(List.of(1.0, 1.0), List.of(3.0, 3.0)).z()).isEqualTo(-InsightStatistics.Z_CAP);

        Comparison paired = InsightStatistics.paired(List.of(3000.0, 3100.0, 2900.0), List.of(2300.0, 2350.0, 2250.0));
        assertThat(paired.test()).isEqualTo(InsightStatistics.PAIRED_MEAN);
        assertThat(paired.subject()).isCloseTo(3000.0, within(1e-9));
        assertThat(paired.baseline()).isCloseTo(2300.0, within(1e-9));
        assertThat(paired.z()).isPositive();
    }
}

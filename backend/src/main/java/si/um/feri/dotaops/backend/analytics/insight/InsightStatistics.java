package si.um.feri.dotaops.backend.analytics.insight;

import java.util.List;

/**
 * The tests behind an insight's stability factor (docs/reference/insights.md, "Confidence"). Every test returns a z value: the
 * proportion tests use the normal approximation, and the mean tests turn Student's t into the z value with the same
 * two-sided p, so a small sample needs a larger difference. {@code |z|} is capped at {@link #Z_CAP}.
 */
public final class InsightStatistics {

    /** The largest |z| an insight reports; beyond it the p value is too small to mean anything more. */
    public static final double Z_CAP = 10.0;

    public static final String TWO_PROPORTION = "two-proportion";
    public static final String ONE_PROPORTION = "one-proportion";
    public static final String WELCH = "welch";
    public static final String ONE_SAMPLE_MEAN = "one-sample-mean";
    public static final String PAIRED_MEAN = "paired-mean";

    private static final double[] LANCZOS = {
            0.99999999999980993, 676.5203681218851, -1259.1392167224028, 771.32342877765313,
            -176.61502916214059, 12.507343278686905, -0.13857109526572012, 9.9843695780195716e-6,
            1.5056327351493116e-7
    };

    private InsightStatistics() {
    }

    /** One comparison: the two values, their difference ({@code subject - baseline}) and its z value. */
    public record Comparison(String test, double subject, double baseline, double delta, double z) {
    }

    public static double mean(List<Double> values) {
        double sum = 0;
        for (double value : values) {
            sum += value;
        }
        return values.isEmpty() ? Double.NaN : sum / values.size();
    }

    /** The sample variance (n - 1). */
    public static double variance(List<Double> values) {
        if (values.size() < 2) {
            return Double.NaN;
        }
        double mean = mean(values);
        double sum = 0;
        for (double value : values) {
            sum += (value - mean) * (value - mean);
        }
        return sum / (values.size() - 1);
    }

    /** Two win rates (pooled two-proportion test); rates are fractions, the delta is in fraction points. */
    public static Comparison twoProportion(int subjectWins, int subjectGames, int baselineWins, int baselineGames) {
        double subject = (double) subjectWins / subjectGames;
        double baseline = (double) baselineWins / baselineGames;
        double pooled = (double) (subjectWins + baselineWins) / (subjectGames + baselineGames);
        double standardError = Math.sqrt(pooled * (1 - pooled) * (1.0 / subjectGames + 1.0 / baselineGames));
        return new Comparison(TWO_PROPORTION, subject, baseline, subject - baseline,
                ratio(subject - baseline, standardError));
    }

    /** One win rate against a fixed rate {@code expected} (0 < expected < 1). */
    public static Comparison oneProportion(int wins, int games, double expected) {
        double subject = (double) wins / games;
        double standardError = Math.sqrt(expected * (1 - expected) / games);
        return new Comparison(ONE_PROPORTION, subject, expected, subject - expected,
                ratio(subject - expected, standardError));
    }

    /** Two means with unequal variances (Welch); both samples need at least two values. */
    public static Comparison welch(List<Double> subjectValues, List<Double> baselineValues) {
        double subject = mean(subjectValues);
        double baseline = mean(baselineValues);
        double subjectTerm = variance(subjectValues) / subjectValues.size();
        double baselineTerm = variance(baselineValues) / baselineValues.size();
        double standardError = Math.sqrt(subjectTerm + baselineTerm);
        double t = tValue(subject - baseline, standardError);
        double degreesOfFreedom = (subjectTerm + baselineTerm) * (subjectTerm + baselineTerm)
                / (subjectTerm * subjectTerm / (subjectValues.size() - 1)
                + baselineTerm * baselineTerm / (baselineValues.size() - 1));
        return new Comparison(WELCH, subject, baseline, subject - baseline, zFromT(t, degreesOfFreedom));
    }

    /** One mean against a fixed value {@code expected}; at least two values. */
    public static Comparison oneSampleMean(List<Double> values, double expected) {
        double subject = mean(values);
        double standardError = Math.sqrt(variance(values) / values.size());
        double t = tValue(subject - expected, standardError);
        return new Comparison(ONE_SAMPLE_MEAN, subject, expected, subject - expected, zFromT(t, values.size() - 1));
    }

    /** Two values measured in the same games (pair i of both lists): the one-sample test of their differences. */
    public static Comparison paired(List<Double> subjectValues, List<Double> baselineValues) {
        List<Double> differences = new java.util.ArrayList<>();
        for (int i = 0; i < subjectValues.size(); i++) {
            differences.add(subjectValues.get(i) - baselineValues.get(i));
        }
        double subject = mean(subjectValues);
        double baseline = mean(baselineValues);
        return new Comparison(PAIRED_MEAN, subject, baseline, subject - baseline,
                oneSampleMean(differences, 0).z());
    }

    /**
     * The z value with the same two-sided p as Student's {@code t} with {@code degreesOfFreedom}. A missing degrees of
     * freedom (both variances zero) keeps {@code t}, which is then already capped or zero.
     */
    public static double zFromT(double t, double degreesOfFreedom) {
        if (t == 0 || Double.isNaN(degreesOfFreedom) || Double.isInfinite(degreesOfFreedom)) {
            return cap(t);
        }
        double p = regularizedIncompleteBeta(degreesOfFreedom / (degreesOfFreedom + t * t), degreesOfFreedom / 2, 0.5);
        if (p <= 0) {
            return Math.copySign(Z_CAP, t);
        }
        return cap(Math.copySign(-normalQuantile(p / 2), t));
    }

    /** The standard normal quantile (Acklam's approximation, relative error below 1.2e-9). */
    public static double normalQuantile(double p) {
        if (p <= 0) {
            return Double.NEGATIVE_INFINITY;
        }
        if (p >= 1) {
            return Double.POSITIVE_INFINITY;
        }
        double low = 0.02425;
        if (p < low) {
            double q = Math.sqrt(-2 * Math.log(p));
            return tail(q);
        }
        if (p > 1 - low) {
            double q = Math.sqrt(-2 * Math.log(1 - p));
            return -tail(q);
        }
        double q = p - 0.5;
        double r = q * q;
        return (((((-3.969683028665376e+01 * r + 2.209460984245205e+02) * r - 2.759285104469687e+02) * r
                + 1.383577518672690e+02) * r - 3.066479806614716e+01) * r + 2.506628277459239e+00) * q
                / (((((-5.447609879822406e+01 * r + 1.615858368580409e+02) * r - 1.556989798598866e+02) * r
                + 6.680131188771972e+01) * r - 1.328068155288572e+01) * r + 1);
    }

    private static double tail(double q) {
        return (((((-7.784894002430293e-03 * q - 3.223964580411365e-01) * q - 2.400758277161838e+00) * q
                - 2.549732539343734e+00) * q + 4.374664141464968e+00) * q + 2.938163982698783e+00)
                / ((((7.784695709041462e-03 * q + 3.224671290700398e-01) * q + 2.445134137142996e+00) * q
                + 3.754408661907416e+00) * q + 1);
    }

    /** I_x(a, b), the regularized incomplete beta function (continued fraction, Lentz's method). */
    static double regularizedIncompleteBeta(double x, double a, double b) {
        if (x <= 0) {
            return 0;
        }
        if (x >= 1) {
            return 1;
        }
        double front = Math.exp(lnGamma(a + b) - lnGamma(a) - lnGamma(b) + a * Math.log(x) + b * Math.log(1 - x));
        if (x < (a + 1) / (a + b + 2)) {
            return front * betaContinuedFraction(x, a, b) / a;
        }
        return 1 - front * betaContinuedFraction(1 - x, b, a) / b;
    }

    private static double betaContinuedFraction(double x, double a, double b) {
        double tiny = 1e-300;
        double c = 1;
        double d = 1 - (a + b) * x / (a + 1);
        d = 1 / (Math.abs(d) < tiny ? tiny : d);
        double h = d;
        for (int m = 1; m <= 300; m++) {
            int m2 = 2 * m;
            double even = m * (b - m) * x / ((a - 1 + m2) * (a + m2));
            d = 1 + even * d;
            d = 1 / (Math.abs(d) < tiny ? tiny : d);
            c = 1 + even / c;
            c = Math.abs(c) < tiny ? tiny : c;
            h *= d * c;
            double odd = -(a + m) * (a + b + m) * x / ((a + m2) * (a + 1 + m2));
            d = 1 + odd * d;
            d = 1 / (Math.abs(d) < tiny ? tiny : d);
            c = 1 + odd / c;
            c = Math.abs(c) < tiny ? tiny : c;
            double step = d * c;
            h *= step;
            if (Math.abs(step - 1) < 1e-14) {
                break;
            }
        }
        return h;
    }

    /** ln Γ(x) (Lanczos, g = 7). */
    static double lnGamma(double x) {
        if (x < 0.5) {
            return Math.log(Math.PI / Math.abs(Math.sin(Math.PI * x))) - lnGamma(1 - x);
        }
        double shifted = x - 1;
        double sum = LANCZOS[0];
        for (int i = 1; i < LANCZOS.length; i++) {
            sum += LANCZOS[i] / (shifted + i);
        }
        double t = shifted + 7.5;
        return 0.5 * Math.log(2 * Math.PI) + (shifted + 0.5) * Math.log(t) - t + Math.log(sum);
    }

    /** {@code delta / standardError}: zero without a difference, the cap when the spread is zero. */
    private static double ratio(double delta, double standardError) {
        if (delta == 0) {
            return 0;
        }
        if (standardError == 0 || Double.isNaN(standardError)) {
            return Math.copySign(Z_CAP, delta);
        }
        return cap(delta / standardError);
    }

    /** {@code delta / standardError} uncapped, so a large t keeps its p value; infinite when the spread is zero. */
    private static double tValue(double delta, double standardError) {
        if (delta == 0) {
            return 0;
        }
        if (standardError == 0 || Double.isNaN(standardError)) {
            return Math.copySign(Double.POSITIVE_INFINITY, delta);
        }
        return delta / standardError;
    }

    private static double cap(double z) {
        return Math.max(-Z_CAP, Math.min(Z_CAP, z));
    }
}

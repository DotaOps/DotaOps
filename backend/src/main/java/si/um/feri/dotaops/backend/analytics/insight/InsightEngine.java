package si.um.feri.dotaops.backend.analytics.insight;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Runs the confidence method over the rules' candidates and builds the feed (docs/reference/insights.md). Pure and deterministic:
 * the same candidates give the same feed in the same order.
 */
public final class InsightEngine {

    public static final String RULE_SET = "insights-v1";
    /** At most this many insights of one rule, so one rule cannot fill the feed. */
    public static final int MAX_PER_RULE = 3;
    public static final int MAX_INSIGHTS = 10;
    public static final int MAX_WITHHELD = 20;

    /** Level, score, the metric's priority, |z| and the id: a total order, so the feed never depends on input order. */
    private static final Comparator<Ranked> SHOWN_ORDER = Comparator
            .comparing((Ranked ranked) -> ranked.insight().confidence().level())
            .thenComparing(ranked -> ranked.insight().confidence().score(), Comparator.reverseOrder())
            .thenComparingInt(Ranked::priority)
            .thenComparing(ranked -> ranked.insight().confidence().z().abs(), Comparator.reverseOrder())
            .thenComparing(ranked -> ranked.insight().id());
    private static final Comparator<InsightFeed.Withheld> WITHHELD_ORDER = Comparator
            .comparing((InsightFeed.Withheld withheld) -> withheld.rule().id())
            .thenComparing(InsightFeed.Withheld::reason)
            .thenComparing(InsightFeed.Withheld::id);

    private InsightEngine() {
    }

    /** What one rule produced on a scope. */
    public record RuleResult(List<InsightCandidate> candidates, List<InsightFeed.NotEvaluated> notEvaluated) {

        public static RuleResult notEvaluated(InsightFeed.NotEvaluated notEvaluated) {
            return new RuleResult(List.of(), List.of(notEvaluated));
        }
    }

    private record Ranked(InsightFeed.Insight insight, int priority) {
    }

    /** The result of the confidence method for one candidate: an insight, a withheld entry, or nothing. */
    public record Assessment(InsightFeed.Insight insight, InsightFeed.Withheld withheld) {

        static final Assessment DROPPED = new Assessment(null, null);
    }

    public static InsightFeed feed(
            OffsetDateTime asOf,
            InsightFeed.Scope scope,
            InsightFeed.Population population,
            List<RuleResult> results
    ) {
        return feed(asOf, scope, population, results, null);
    }

    static InsightFeed feed(
            OffsetDateTime asOf,
            InsightFeed.Scope scope,
            InsightFeed.Population population,
            List<RuleResult> results,
            PersonalInsightStats personalStats
    ) {
        List<Ranked> shown = new ArrayList<>();
        List<InsightFeed.Withheld> withheld = new ArrayList<>();
        List<InsightFeed.NotEvaluated> notEvaluated = new ArrayList<>();
        for (RuleResult result : results) {
            notEvaluated.addAll(result.notEvaluated());
            for (InsightCandidate candidate : result.candidates()) {
                Assessment assessment = assess(candidate);
                if (assessment.insight() != null) {
                    shown.add(new Ranked(assessment.insight(), candidate.measure().priority()));
                } else if (assessment.withheld() != null) {
                    withheld.add(assessment.withheld());
                }
            }
        }

        shown.sort(SHOWN_ORDER);
        Map<String, Integer> perRule = new HashMap<>();
        List<InsightFeed.Insight> insights = new ArrayList<>();
        for (Ranked ranked : shown) {
            InsightFeed.Insight insight = ranked.insight();
            int count = perRule.merge(insight.rule().id(), 1, Integer::sum);
            if (count <= MAX_PER_RULE && insights.size() < MAX_INSIGHTS) {
                insights.add(insight);
            }
        }
        withheld.sort(WITHHELD_ORDER);
        notEvaluated.sort(Comparator.comparing((InsightFeed.NotEvaluated entry) -> entry.rule().id()));

        return new InsightFeed(
                asOf,
                personalStats == null ? RULE_SET : "insights-v2",
                InsightConfidence.METHOD,
                scope,
                population,
                List.copyOf(insights),
                List.copyOf(withheld.subList(0, Math.min(MAX_WITHHELD, withheld.size()))),
                List.copyOf(notEvaluated),
                personalStats);
    }

    /**
     * The confidence method for one candidate, in order: a difference below the rule's threshold is no insight; then
     * the sample minimum, the coverage floor, the required |z| and the score each hold the comparison back.
     */
    public static Assessment assess(InsightCandidate candidate) {
        double delta = candidate.comparison().delta();
        if (Double.isNaN(delta) || Math.abs(delta) < candidate.threshold()) {
            return Assessment.DROPPED;
        }

        int sample = candidate.baselineGames() == null
                ? candidate.games()
                : Math.min(candidate.games(), candidate.baselineGames());
        double coverage = candidate.gamesInScope() == 0
                ? 0
                : (double) candidate.gamesWithValue() / candidate.gamesInScope();
        double absoluteZ = Math.abs(candidate.comparison().z());
        double requiredZ = InsightConfidence.requiredZ(candidate.comparisons());
        double sampleFactor = InsightConfidence.sampleFactor(sample, candidate.full());
        double stabilityFactor = InsightConfidence.stabilityFactor(absoluteZ, requiredZ);
        double score = sampleFactor * coverage * stabilityFactor;

        InsightFeed.WithheldReason reason = null;
        if (sample < candidate.minimum()) {
            reason = InsightFeed.WithheldReason.SAMPLE_TOO_SMALL;
        } else if (coverage < InsightConfidence.MINIMUM_COVERAGE) {
            reason = InsightFeed.WithheldReason.COVERAGE_TOO_LOW;
        } else if (absoluteZ < requiredZ) {
            reason = InsightFeed.WithheldReason.DIFFERENCE_NOT_STABLE;
        } else if (InsightConfidence.level(score) == null) {
            reason = InsightFeed.WithheldReason.LOW_CONFIDENCE;
        }

        InsightFeed.Sample sampleResponse = new InsightFeed.Sample(candidate.games(), candidate.baselineGames(),
                candidate.minimum(), candidate.full(), candidate.standaloneGames());
        InsightFeed.Coverage coverageResponse = new InsightFeed.Coverage(candidate.gamesWithValue(),
                candidate.gamesInScope(), round(coverage, 3));
        if (reason != null) {
            return new Assessment(null, new InsightFeed.Withheld(
                    candidate.id(),
                    candidate.rule(),
                    candidate.subject(),
                    candidate.measure().toMetric(),
                    reason,
                    sampleResponse,
                    coverageResponse,
                    round(absoluteZ, 2),
                    round(requiredZ, 2),
                    round(score, 3)));
        }

        InsightCandidate.Measure measure = candidate.measure();
        return new Assessment(new InsightFeed.Insight(
                candidate.id(),
                candidate.rule(),
                delta > 0 ? InsightFeed.Direction.HIGHER : InsightFeed.Direction.LOWER,
                candidate.statement(),
                candidate.subject(),
                measure.toMetric(),
                shown(candidate.comparison().subject(), measure),
                new InsightFeed.Baseline(
                        candidate.baselineLabel(),
                        shown(candidate.comparison().baseline(), measure),
                        candidate.baselineGames(),
                        candidate.baselineFrom(),
                        candidate.baselineTo()),
                shown(delta, measure),
                candidate.window(),
                sampleResponse,
                coverageResponse,
                new InsightFeed.Confidence(
                        InsightConfidence.level(score),
                        round(score, 3),
                        round(sampleFactor, 3),
                        round(coverage, 3),
                        round(stabilityFactor, 3),
                        round(candidate.comparison().z(), 2),
                        round(requiredZ, 2),
                        Math.max(1, candidate.comparisons()),
                        candidate.comparison().test()),
                candidate.link()), null);
    }

    private static BigDecimal shown(double value, InsightCandidate.Measure measure) {
        return round(value * measure.scale(), measure.decimals());
    }

    private static BigDecimal round(double value, int decimals) {
        return BigDecimal.valueOf(value).setScale(decimals, RoundingMode.HALF_UP);
    }
}

package si.um.feri.dotaops.backend.analytics.insight;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.insight.InsightCandidate.Measure;
import si.um.feri.dotaops.backend.analytics.insight.InsightEngine.Assessment;
import si.um.feri.dotaops.backend.analytics.insight.InsightEngine.RuleResult;
import si.um.feri.dotaops.backend.analytics.insight.InsightStatistics.Comparison;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

/** The confidence method {@code confidence-v1}: its thresholds, gates, caps and order. */
class InsightEngineTest {

    private static final InsightFeed.Rule RULE = new InsightFeed.Rule("test.rule", 1);
    private static final InsightFeed.Rule OTHER_RULE = new InsightFeed.Rule("test.other", 1);

    @Test
    void requiredZIsTheBonferroniBoundOfTheRule() {
        assertThat(InsightConfidence.requiredZ(1)).isCloseTo(1.645, within(0.001));
        assertThat(InsightConfidence.requiredZ(5)).isCloseTo(2.326, within(0.001));
        assertThat(InsightConfidence.requiredZ(10)).isCloseTo(2.576, within(0.001));
        assertThat(InsightConfidence.requiredZ(0)).isEqualTo(InsightConfidence.requiredZ(1));
    }

    @Test
    void factorsAndLevelsHaveTheirThresholds() {
        assertThat(InsightConfidence.sampleFactor(5, 15)).isCloseTo(1.0 / 3, within(1e-12));
        assertThat(InsightConfidence.sampleFactor(30, 15)).isEqualTo(1.0);
        assertThat(InsightConfidence.stabilityFactor(2.0, 2.0)).isEqualTo(0.5);
        assertThat(InsightConfidence.stabilityFactor(3.0, 2.0)).isEqualTo(1.0);
        assertThat(InsightConfidence.stabilityFactor(9.0, 2.0)).isEqualTo(1.0);
        assertThat(InsightConfidence.stabilityFactor(1.0, 2.0)).isZero();

        assertThat(InsightConfidence.level(0.75)).isEqualTo(InsightFeed.Level.HIGH);
        assertThat(InsightConfidence.level(0.7499)).isEqualTo(InsightFeed.Level.MEDIUM);
        assertThat(InsightConfidence.level(0.45)).isEqualTo(InsightFeed.Level.MEDIUM);
        assertThat(InsightConfidence.level(0.4499)).isNull();
    }

    @Test
    void aDifferenceBelowTheRuleThresholdIsNoInsightAndNotWithheld() {
        Assessment assessment = InsightEngine.assess(candidate("a", 0.10, 9.0, 15, 15, 30, 30, 1));

        assertThat(assessment.insight()).isNull();
        assertThat(assessment.withheld()).isNull();
    }

    @Test
    void eachGateHoldsTheComparisonBackWithoutAClaim() {
        assertThat(InsightEngine.assess(candidate("a", 0.5, 9.0, 4, 20, 24, 24, 1)).withheld().reason())
                .isEqualTo(InsightFeed.WithheldReason.SAMPLE_TOO_SMALL);
        assertThat(InsightEngine.assess(candidate("a", 0.5, 9.0, 15, 15, 60, 30, 1)).withheld().reason())
                .isEqualTo(InsightFeed.WithheldReason.COVERAGE_TOO_LOW);
        // k = 5: |z| 2.0 is under 2.33.
        assertThat(InsightEngine.assess(candidate("a", 0.5, 2.0, 15, 15, 30, 30, 5)).withheld().reason())
                .isEqualTo(InsightFeed.WithheldReason.DIFFERENCE_NOT_STABLE);
        // Stable but small: 5 of 15 games give a sample factor of 1/3.
        InsightFeed.Withheld lowConfidence = InsightEngine.assess(candidate("a", 0.5, 9.0, 5, 15, 20, 20, 1))
                .withheld();
        assertThat(lowConfidence.reason()).isEqualTo(InsightFeed.WithheldReason.LOW_CONFIDENCE);
        assertThat(lowConfidence.score()).isEqualByComparingTo("0.333");
        // A negative difference is held back the same way, and |z| hides its sign.
        InsightFeed.Withheld negative = InsightEngine.assess(candidate("a", -0.5, -2.0, 15, 15, 30, 30, 5))
                .withheld();
        assertThat(negative.z()).isEqualByComparingTo("2.00");
    }

    @Test
    void aComparisonThatPassesCarriesItsEvidence() {
        InsightFeed.Insight insight = InsightEngine.assess(candidate("a", -0.30, -4.0, 15, 15, 30, 30, 1)).insight();

        assertThat(insight.id()).isEqualTo("test.rule:winRate:a");
        assertThat(insight.direction()).isEqualTo(InsightFeed.Direction.LOWER);
        assertThat(insight.value()).isEqualByComparingTo("20.0");
        assertThat(insight.baseline().value()).isEqualByComparingTo("50.0");
        assertThat(insight.delta()).isEqualByComparingTo("-30.0");
        assertThat(insight.metric().unit()).isEqualTo("percent");
        assertThat(insight.sample().games()).isEqualTo(15);
        assertThat(insight.sample().baselineGames()).isEqualTo(15);
        assertThat(insight.sample().minimum()).isEqualTo(5);
        assertThat(insight.coverage().ratio()).isEqualByComparingTo("1.000");
        assertThat(insight.window()).isNotNull();
        assertThat(insight.confidence().level()).isEqualTo(InsightFeed.Level.HIGH);
        assertThat(insight.confidence().score()).isEqualByComparingTo("1.000");
        assertThat(insight.confidence().z()).isEqualByComparingTo("-4.00");
        assertThat(insight.confidence().requiredZ()).isEqualByComparingTo("1.64");
        assertThat(insight.confidence().comparisons()).isEqualTo(1);
        assertThat(insight.confidence().test()).isEqualTo("welch");
    }

    @Test
    void theFeedCapsEachRuleAndOrdersByConfidenceThenId() {
        List<InsightCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            candidates.add(candidate("s" + index, 0.5, 5.0 + index, 15, 15, 30, 30, 1));
        }
        candidates.add(candidate("weak", 0.5, 9.0, 9, 15, 30, 30, 1)); // sample factor 0.6: MEDIUM
        List<InsightCandidate> other = List.of(candidate("x", 0.5, 9.0, 15, 15, 30, 30, 1, OTHER_RULE));

        InsightFeed feed = InsightFixtures.feed(List.of(new RuleResult(candidates, List.of()),
                new RuleResult(other, List.of())));

        assertThat(feed.ruleSet()).isEqualTo(InsightEngine.RULE_SET);
        assertThat(feed.confidenceMethod()).isEqualTo(InsightConfidence.METHOD);
        assertThat(feed.insights()).filteredOn(insight -> insight.rule().equals(RULE))
                .hasSize(InsightEngine.MAX_PER_RULE);
        // All HIGH with score 1: the larger |z| first, then the id.
        assertThat(feed.insights()).extracting(InsightFeed.Insight::id)
                .containsExactly("test.other:winRate:x", "test.rule:winRate:s4", "test.rule:winRate:s3",
                        "test.rule:winRate:s2");
    }

    @Test
    void theSameCandidatesInAnyOrderGiveTheSameFeed() {
        List<InsightCandidate> candidates = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            candidates.add(candidate("c" + index, index % 2 == 0 ? 0.4 : -0.4, index % 3 == 0 ? 1.0 : 6.0,
                    5 + index, 15, 30, 30, 2));
        }
        InsightFeed first = InsightFixtures.feed(List.of(new RuleResult(candidates, List.of())));
        List<InsightCandidate> shuffled = new ArrayList<>(candidates);
        Collections.shuffle(shuffled, new Random(7));
        InsightFeed second = InsightFixtures.feed(List.of(new RuleResult(shuffled, List.of())));

        assertThat(second).isEqualTo(first);
        assertThat(first.withheld()).isNotEmpty();
    }

    private static InsightCandidate candidate(String key, double delta, double z, int games, int baselineGames,
            int gamesInScope, int gamesWithValue, int comparisons) {
        return candidate(key, delta, z, games, baselineGames, gamesInScope, gamesWithValue, comparisons, RULE);
    }

    private static InsightCandidate candidate(String key, double delta, double z, int games, int baselineGames,
            int gamesInScope, int gamesWithValue, int comparisons, InsightFeed.Rule rule) {
        return new InsightCandidate(
                rule,
                new InsightFeed.Subject(InsightFeed.SubjectType.SELF, null, "You", null, null),
                key,
                Measure.WIN_RATE,
                new Comparison("welch", 0.5 + delta, 0.5, delta, z),
                games,
                baselineGames,
                gamesInScope,
                gamesWithValue,
                null,
                5,
                15,
                0.15,
                comparisons,
                "You won some games.",
                new InsightFeed.Window(InsightFixtures.NOW.minusDays(3), InsightFixtures.NOW),
                "Before",
                null,
                null,
                new InsightFeed.Link(InsightFeed.LinkTarget.PERSONAL_OVERVIEW, null, null));
    }
}

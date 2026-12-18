package si.um.feri.dotaops.backend.analytics.insight;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.swagger.v3.oas.annotations.media.Schema;

/**
 * An insight feed (docs/reference/insights.md, 35. Implementiraj confidence-aware Insight Feed): the insights that passed the
 * confidence method, the comparisons that were held back and the rules that could not run. The same data and rule set
 * give the same feed; only {@code asOf} changes between reads.
 */
public record InsightFeed(
        OffsetDateTime asOf,
        String ruleSet,
        String confidenceMethod,
        Scope scope,
        Population population,
        List<Insight> insights,
        List<Withheld> withheld,
        List<NotEvaluated> notEvaluated,
        @JsonInclude(JsonInclude.Include.NON_NULL) PersonalInsightStats personalStats
) {

    public enum ScopeType {
        PERSONAL,
        TEAM,
        TOURNAMENT,
        MATCH
    }

    /**
     * What the feed covers. {@code access} is {@code self}, {@code member}, {@code organizer} or {@code public};
     * {@code linkage} is {@code profile-linked} (own games, standalone included) or {@code application-linked}.
     */
    @Schema(name = "InsightScope")
    public record Scope(
            ScopeType type,
            UUID id,
            String name,
            String slug,
            String access,
            String linkage,
            Filters filters
    ) {
    }

    @Schema(name = "InsightFilters")
    public record Filters(
            UUID teamId,
            UUID tournamentId,
            String stage,
            UUID groupId,
            UUID heroId,
            OffsetDateTime from,
            OffsetDateTime to
    ) {
    }

    /**
     * The games the rules read: {@code games} eligible ones, of them {@code standaloneGames} without application
     * context (personal feed only, else null), and {@code excludedGames} left out for an unknown outcome, a missing
     * time, missing player rows or no import.
     */
    @Schema(name = "InsightPopulation")
    public record Population(
            int games,
            Integer standaloneGames,
            int excludedGames,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt
    ) {
    }

    @Schema(name = "InsightRule")
    public record Rule(String id, int version) {
    }

    public enum Direction {
        HIGHER,
        LOWER
    }

    public enum SubjectType {
        SELF,
        TEAM,
        HERO,
        PLAYER,
        SIDE
    }

    @Schema(name = "InsightSubject")
    public record Subject(SubjectType type, UUID id, String name, String slug, String iconUrl) {
    }

    /** {@code unit} is {@code percent}, {@code ratio}, {@code per_minute} or {@code per_game}. */
    @Schema(name = "InsightMetric")
    public record Metric(String key, String label, String unit) {
    }

    /** What the subject is compared with, and over which games and time. */
    @Schema(name = "InsightBaseline")
    public record Baseline(String label, BigDecimal value, Integer games, OffsetDateTime from, OffsetDateTime to) {
    }

    /** The time of the subject's games: the first and the last one. */
    @Schema(name = "InsightWindow")
    public record Window(OffsetDateTime from, OffsetDateTime to) {
    }

    /**
     * {@code games} and {@code baselineGames} have a value for the metric; {@code minimum} is the smallest sample the
     * rule reads and {@code full} the sample at which the sample factor reaches 1.
     */
    @Schema(name = "InsightSample")
    public record Sample(int games, Integer baselineGames, int minimum, int full, Integer standaloneGames) {
    }

    /** How many of the games in the comparison have a value for the metric. */
    @Schema(name = "InsightCoverage")
    public record Coverage(int gamesWithValue, int gamesInScope, BigDecimal ratio) {
    }

    public enum Level {
        HIGH,
        MEDIUM
    }

    /** The confidence method's factors (docs/reference/insights.md); {@code score} is their product. */
    @Schema(name = "InsightConfidence")
    public record Confidence(
            Level level,
            BigDecimal score,
            BigDecimal sampleFactor,
            BigDecimal completenessFactor,
            BigDecimal stabilityFactor,
            BigDecimal z,
            BigDecimal requiredZ,
            int comparisons,
            String test
    ) {
    }

    public enum LinkTarget {
        PERSONAL_OVERVIEW,
        PERSONAL_HERO,
        TEAM_ANALYTICS,
        TOURNAMENT_ANALYTICS,
        HERO_PAGE,
        SERIES
    }

    /** The analytics view the insight comes from; {@code id} or {@code slug} picks the page or its selection. */
    @Schema(name = "InsightLink")
    public record Link(LinkTarget target, UUID id, String slug) {
    }

    /** One descriptive comparison that passed the confidence method. The statement never names a cause. */
    @Schema(name = "Insight")
    public record Insight(
            String id,
            Rule rule,
            Direction direction,
            String statement,
            Subject subject,
            Metric metric,
            BigDecimal value,
            Baseline baseline,
            BigDecimal delta,
            Window window,
            Sample sample,
            Coverage coverage,
            Confidence confidence,
            Link link
    ) {
    }

    public enum WithheldReason {
        SAMPLE_TOO_SMALL,
        COVERAGE_TOO_LOW,
        DIFFERENCE_NOT_STABLE,
        LOW_CONFIDENCE
    }

    /**
     * A comparison with a difference above the rule's threshold that did not pass the confidence method. It carries no
     * values and no direction, so it makes no claim; {@code z} is the absolute value.
     */
    @Schema(name = "InsightWithheld")
    public record Withheld(
            String id,
            Rule rule,
            Subject subject,
            Metric metric,
            WithheldReason reason,
            Sample sample,
            Coverage coverage,
            BigDecimal z,
            BigDecimal requiredZ,
            BigDecimal score
    ) {
    }

    public enum NotEvaluatedReason {
        NOT_ENOUGH_GAMES,
        NO_ELIGIBLE_SUBJECT
    }

    /** A rule that did not run on this scope, and what it would need. */
    @Schema(name = "InsightNotEvaluated")
    public record NotEvaluated(Rule rule, NotEvaluatedReason reason, String detail, int games, int minimum) {
    }
}

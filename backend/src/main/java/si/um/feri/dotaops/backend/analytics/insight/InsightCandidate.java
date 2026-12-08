package si.um.feri.dotaops.backend.analytics.insight;

import java.time.OffsetDateTime;

import si.um.feri.dotaops.backend.analytics.insight.InsightStatistics.Comparison;

/**
 * One comparison a rule makes, before the confidence method decides whether it is shown. Values are in the
 * comparison's own units (win rates as fractions); {@link Measure} scales and rounds them for the response.
 *
 * @param gamesInScope   the games of both sides of the comparison, the coverage denominator
 * @param gamesWithValue the games of both sides with a value for the metric
 * @param threshold      the smallest difference the rule reports, in the comparison's units
 * @param comparisons    how many comparisons the rule made on this scope (the Bonferroni k)
 */
public record InsightCandidate(
        InsightFeed.Rule rule,
        InsightFeed.Subject subject,
        String subjectKey,
        Measure measure,
        Comparison comparison,
        int games,
        Integer baselineGames,
        int gamesInScope,
        int gamesWithValue,
        Integer standaloneGames,
        int minimum,
        int full,
        double threshold,
        int comparisons,
        String statement,
        InsightFeed.Window window,
        String baselineLabel,
        OffsetDateTime baselineFrom,
        OffsetDateTime baselineTo,
        InsightFeed.Link link
) {

    public String id() {
        return rule.id() + ":" + measure.key() + ":" + subjectKey;
    }

    /** The same comparison with a larger coverage denominator: games in scope that neither side could use. */
    public InsightCandidate withGamesInScope(int gamesInScope) {
        return new InsightCandidate(rule, subject, subjectKey, measure, comparison, games, baselineGames, gamesInScope,
                gamesWithValue, standaloneGames, minimum, full, threshold, comparisons, statement, window,
                baselineLabel, baselineFrom, baselineTo, link);
    }

    /**
     * A metric and how its values are shown: multiplied by {@code scale} and rounded to {@code decimals}. Between
     * insights of the same confidence the lower {@code priority} comes first.
     */
    public record Measure(String key, String label, String unit, double scale, int decimals, int priority) {

        public static final String PERCENT = "percent";
        public static final String RATIO = "ratio";
        public static final String PER_MINUTE = "per_minute";
        public static final String PER_GAME = "per_game";

        public static final Measure WIN_RATE = new Measure("winRate", "Win rate", PERCENT, 100, 1, 0);
        public static final Measure KDA = new Measure("kda", "KDA", RATIO, 1, 2, 1);
        public static final Measure TEAM_GPM = new Measure("teamGpm", "Team gold per minute", PER_MINUTE, 1, 0, 2);
        public static final Measure GPM = new Measure("gpm", "Gold per minute", PER_MINUTE, 1, 0, 3);
        public static final Measure XPM = new Measure("xpm", "Experience per minute", PER_MINUTE, 1, 0, 4);
        public static final Measure KILLS = new Measure("kills", "Kills per game", PER_GAME, 1, 2, 5);
        public static final Measure DEATHS = new Measure("deaths", "Deaths per game", PER_GAME, 1, 2, 6);

        public InsightFeed.Metric toMetric() {
            return new InsightFeed.Metric(key, label, unit);
        }

        /** The value as the statement and the response show it. */
        public String format(double value) {
            double shown = value * scale;
            if (decimals == 0) {
                return String.format(java.util.Locale.ROOT, "%,d", Math.round(shown));
            }
            return String.format(java.util.Locale.ROOT, "%." + decimals + "f", shown);
        }

        /** A win rate as a whole percentage, for statements. */
        public static String percent(double fraction) {
            return Math.round(fraction * 100) + "%";
        }
    }
}

package si.um.feri.dotaops.backend.analytics.insight;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;

import si.um.feri.dotaops.backend.analytics.insight.InsightCandidate.Measure;
import si.um.feri.dotaops.backend.analytics.insight.InsightStatistics.Comparison;

/** Shared pieces of the rule classes: group comparisons, time windows and the KDA. */
final class InsightRules {

    private InsightRules() {
    }

    /** The comparison of two groups of games, with what a statement needs. */
    record Groups(Comparison comparison, int games, int baselineGames, int wins, int baselineWins) {
    }

    /** Builds a statement from the comparison of two groups. */
    @FunctionalInterface
    interface Statement {
        String text(Groups groups);
    }

    /** Where a candidate's games and baseline sit, and how it links back. */
    record Frame(
            InsightFeed.Rule rule,
            InsightFeed.Subject subject,
            String subjectKey,
            int minimum,
            int full,
            int comparisons,
            Integer standaloneGames,
            InsightFeed.Window window,
            String baselineLabel,
            InsightFeed.Window baselineWindow,
            InsightFeed.Link link
    ) {
    }

    /**
     * Compares {@code subjectGames} with {@code baselineGames} on one metric. {@code value} is null for a game without
     * the metric; for a win rate it is 1 for a win and 0 for a loss. Null when a side has fewer than two values.
     */
    static <T> InsightCandidate compare(
            Frame frame,
            Measure measure,
            double threshold,
            List<T> subjectGames,
            List<T> baselineGames,
            Function<T, Double> value,
            Statement statement
    ) {
        List<Double> subject = values(subjectGames, value);
        List<Double> baseline = values(baselineGames, value);
        if (subject.size() < 2 || baseline.size() < 2) {
            return null;
        }
        int wins = 0;
        int baselineWins = 0;
        Comparison comparison;
        if (Measure.PERCENT.equals(measure.unit())) {
            wins = (int) subject.stream().filter(v -> v == 1.0).count();
            baselineWins = (int) baseline.stream().filter(v -> v == 1.0).count();
            comparison = InsightStatistics.twoProportion(wins, subject.size(), baselineWins, baseline.size());
        } else {
            comparison = InsightStatistics.welch(subject, baseline);
        }
        Groups groups = new Groups(comparison, subject.size(), baseline.size(), wins, baselineWins);
        return new InsightCandidate(
                frame.rule(),
                frame.subject(),
                frame.subjectKey(),
                measure,
                comparison,
                subject.size(),
                baseline.size(),
                subjectGames.size() + baselineGames.size(),
                subject.size() + baseline.size(),
                frame.standaloneGames(),
                frame.minimum(),
                frame.full(),
                threshold,
                frame.comparisons(),
                statement.text(groups),
                frame.window(),
                frame.baselineLabel(),
                frame.baselineWindow() == null ? null : frame.baselineWindow().from(),
                frame.baselineWindow() == null ? null : frame.baselineWindow().to(),
                frame.link());
    }

    static <T> List<Double> values(List<T> games, Function<T, Double> value) {
        List<Double> values = new ArrayList<>();
        for (T game : games) {
            Double v = value.apply(game);
            if (v != null && !v.isNaN()) {
                values.add(v);
            }
        }
        return values;
    }

    static Double win(Boolean won) {
        return won == null ? null : won ? 1.0 : 0.0;
    }

    static Double number(Integer value) {
        return value == null ? null : value.doubleValue();
    }

    static double kda(int kills, int deaths, int assists) {
        return (kills + assists) / (double) Math.max(1, deaths);
    }

    /** The first and the last time of {@code games}; null when none has a time. */
    static <T> InsightFeed.Window window(List<T> games, Function<T, OffsetDateTime> playedAt) {
        List<OffsetDateTime> times = games.stream().map(playedAt).filter(Objects::nonNull)
                .sorted(Comparator.naturalOrder()).toList();
        if (times.isEmpty()) {
            return null;
        }
        return new InsightFeed.Window(times.get(0), times.get(times.size() - 1));
    }

    static String format(Measure measure, double value) {
        return measure.format(value);
    }

    static String percent(double fraction) {
        return Measure.percent(fraction);
    }

    static String games(int count) {
        return count == 1 ? "1 game" : count + " games";
    }
}

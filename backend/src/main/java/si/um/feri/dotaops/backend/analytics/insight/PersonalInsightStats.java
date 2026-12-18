package si.um.feri.dotaops.backend.analytics.insight;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.Comparator;
import java.util.List;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.media.Schema;

import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;

/** Counts and averages, separate from claims about differences. No confidence level is inferred here. */
public record PersonalInsightStats(
        int datedGames,
        List<Boolean> recentWins,
        Form recent,
        Form previous,
        int currentStreak,
        int longestWinStreak,
        int heroesPlayed,
        List<Hero> mostPlayed,
        List<HeroComparison> heroComparisons,
        Score shortGames,
        Score longGames,
        PersonalProgress progress
) {
    @Schema(name = "PersonalInsightScore")
    public record Score(int games, int wins) {
        static Score of(List<HeroGameFact> games) {
            return new Score(games.size(), (int) games.stream().filter(HeroGameFact::won).count());
        }
    }

    @Schema(name = "PersonalInsightHero")
    public record Hero(UUID id, String name, String iconUrl, Score record, PersonalProgress progress) {
    }

    /** Observations for every eligible hero, before the confidence and display limits on trend cards. */
    @Schema(name = "PersonalHeroComparison")
    public record HeroComparison(UUID id, String name, String iconUrl, int games, int otherGames,
            BigDecimal winRate, BigDecimal otherWinRate, BigDecimal avgKda, BigDecimal otherAvgKda) {
        static HeroComparison of(HeroGameFact hero, InsightCandidate wins, InsightCandidate kda) {
            return new HeroComparison(hero.heroId(), hero.heroName(), hero.heroIconUrl(),
                    wins.games(), wins.baselineGames(),
                    InsightEngine.shown(wins.comparison().subject(), wins.measure()),
                    InsightEngine.shown(wins.comparison().baseline(), wins.measure()),
                    InsightEngine.shown(kda.comparison().subject(), kda.measure()),
                    InsightEngine.shown(kda.comparison().baseline(), kda.measure()));
        }
    }

    @Schema(name = "PersonalInsightForm")
    public record Form(Score record, BigDecimal avgKda, BigDecimal avgDeaths, BigDecimal avgGpm, BigDecimal avgXpm) {
        static Form of(List<HeroGameFact> games) {
            return new Form(Score.of(games),
                    average(games, game -> InsightRules.kda(game.kills(), game.deaths(), game.assists())),
                    average(games, HeroGameFact::deaths), average(games, HeroGameFact::goldPerMinute),
                    average(games, HeroGameFact::experiencePerMinute));
        }

        private static BigDecimal average(List<HeroGameFact> games, Function<HeroGameFact, Number> value) {
            var average = games.stream().map(value).filter(Objects::nonNull).mapToDouble(Number::doubleValue).average();
            return average.isEmpty() ? null : BigDecimal.valueOf(average.getAsDouble()).setScale(2, RoundingMode.HALF_UP);
        }
    }

    /** Input has known outcomes, newest first. Only the time-based facts require a known start time. */
    static PersonalInsightStats from(List<HeroGameFact> games, List<HeroComparison> comparisons) {
        var dated = games.stream().filter(game -> game.playedAt() != null).toList();
        int window = Math.min(PersonalInsightRules.FORM_WINDOW, dated.size() / 2);
        boolean comparable = window >= PersonalInsightRules.MINIMUM;
        var recent = comparable ? dated.subList(0, window) : dated;
        var heroes = games.stream().filter(game -> game.heroId() != null)
                .collect(Collectors.groupingBy(HeroGameFact::heroId));
        var mostPlayed = heroes.values().stream()
                .sorted(Comparator.comparingInt(List<HeroGameFact>::size).reversed()
                        .thenComparing(rows -> rows.getFirst().heroId()))
                .limit(3).map(PersonalInsightStats::heroStats).toList();

        return new PersonalInsightStats(dated.size(), recent.stream().map(HeroGameFact::won).toList(),
                recent.isEmpty() ? null : Form.of(recent),
                comparable ? Form.of(dated.subList(window, 2 * window)) : null,
                (int) dated.stream().takeWhile(game -> game.won().equals(dated.getFirst().won())).count(),
                longestRun(dated), heroes.size(), mostPlayed, comparisons,
                Score.of(games.stream().filter(PersonalInsightRules::shortGame).toList()),
                Score.of(games.stream().filter(PersonalInsightRules::longGame).toList()),
                PersonalProgress.from(dated));
    }

    private static Hero heroStats(List<HeroGameFact> rows) {
        var hero = rows.getFirst();
        return new Hero(hero.heroId(), hero.heroName(), hero.heroIconUrl(), Score.of(rows), PersonalProgress.from(rows));
    }

    private static int longestRun(List<HeroGameFact> dated) {
        int longest = 0;
        int run = 0;
        for (HeroGameFact game : dated) {
            run = game.won() ? run + 1 : 0;
            longest = Math.max(longest, run);
        }
        return longest;
    }
}

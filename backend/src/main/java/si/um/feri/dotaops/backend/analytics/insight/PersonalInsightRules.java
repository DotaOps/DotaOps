package si.um.feri.dotaops.backend.analytics.insight;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;
import si.um.feri.dotaops.backend.analytics.insight.InsightCandidate.Measure;
import si.um.feri.dotaops.backend.analytics.insight.InsightEngine.RuleResult;
import si.um.feri.dotaops.backend.analytics.insight.InsightRules.Frame;
import si.um.feri.dotaops.backend.analytics.insight.InsightRules.Statement;

/**
 * The personal rules (docs/reference/insights.md): the player's own games, standalone ones included, with a known outcome and in
 * the time range, the same population as Hero Analytics V2.
 */
public final class PersonalInsightRules {

    public static final InsightFeed.Rule RECENT_FORM = new InsightFeed.Rule("personal.recent-form", 1);
    public static final InsightFeed.Rule HERO_VS_REST = new InsightFeed.Rule("personal.hero-vs-rest", 1);
    public static final InsightFeed.Rule DURATION_SPLIT = new InsightFeed.Rule("personal.duration-split", 1);

    static final int FORM_WINDOW = 15;
    static final int MINIMUM = 5;
    static final int FULL = 15;

    private static final Comparator<HeroGameFact> NEWEST_FIRST = Comparator
            .comparing(HeroGameFact::playedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(HeroGameFact::gameKey, Comparator.nullsLast(Comparator.reverseOrder()));
    private static final InsightFeed.Subject SELF = new InsightFeed.Subject(InsightFeed.SubjectType.SELF, null, "You",
            null, null);

    private PersonalInsightRules() {
    }

    /** The games the rules read, and how many were left out. */
    public record Population(List<HeroGameFact> games, int excluded) {
    }

    /** Known outcome and, with a time filter, a time inside it; newest first. */
    public static Population population(List<HeroGameFact> facts, AnalyticsFilters filters) {
        boolean timeFiltered = filters.from() != null || filters.to() != null;
        List<HeroGameFact> games = new ArrayList<>();
        int excluded = 0;
        for (HeroGameFact fact : facts) {
            if (timeFiltered && !inRange(fact.playedAt(), filters)) {
                continue;
            }
            if (fact.won() == null) {
                excluded++;
                continue;
            }
            games.add(fact);
        }
        games.sort(NEWEST_FIRST);
        return new Population(List.copyOf(games), excluded);
    }

    /** Both the record and the confidence checks read the same filtered, newest-first population. */
    public static InsightFeed feed(OffsetDateTime asOf, InsightFeed.Scope scope, InsightFeed.Population population,
            List<HeroGameFact> games) {
        var heroes = heroVsRest(games);
        var results = List.of(recentForm(games), heroes.rule(), durationSplit(games));
        return InsightEngine.feed(asOf, scope, population, results,
                PersonalInsightStats.from(games, heroes.comparisons()));
    }

    private record HeroAnalysis(RuleResult rule, List<PersonalInsightStats.HeroComparison> comparisons) {
    }

    /** Same boundary and effect threshold as the team rule, counting only games of known length. */
    static RuleResult durationSplit(List<HeroGameFact> games) {
        List<HeroGameFact> longer = games.stream().filter(PersonalInsightRules::longGame).toList();
        List<HeroGameFact> shorter = games.stream().filter(PersonalInsightRules::shortGame).toList();
        int sample = Math.min(longer.size(), shorter.size());
        if (sample < MINIMUM) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(DURATION_SPLIT,
                    InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES,
                    "Game length needs " + MINIMUM + " shorter games and " + MINIMUM
                            + " games lasting at least 40 minutes.", sample, MINIMUM));
        }
        Frame frame = new Frame(DURATION_SPLIT, SELF, "self", MINIMUM, FULL, 1,
                (int) games.stream().filter(HeroGameFact::standalone).count(),
                InsightRules.window(longer, HeroGameFact::playedAt), "Your games under 40 minutes",
                InsightRules.window(shorter, HeroGameFact::playedAt),
                new InsightFeed.Link(InsightFeed.LinkTarget.PERSONAL_OVERVIEW, null, null));
        InsightCandidate candidate = InsightRules.compare(frame, Measure.WIN_RATE, 0.15, longer, shorter,
                game -> InsightRules.win(game.won()),
                groups -> "You won " + groups.wins() + " of " + groups.games() + " games lasting at least 40 minutes ("
                        + InsightRules.percent(groups.comparison().subject()) + "), compared with "
                        + InsightRules.percent(groups.comparison().baseline()) + " of your "
                        + groups.baselineGames() + " shorter games.");
        return new RuleResult(candidate == null ? List.of() : List.of(candidate.withGamesInScope(games.size())),
                List.of());
    }

    static boolean longGame(HeroGameFact game) {
        return game.durationSeconds() != null && game.durationSeconds() >= TeamInsightRules.LONG_GAME_SECONDS;
    }

    static boolean shortGame(HeroGameFact game) {
        return game.durationSeconds() != null && game.durationSeconds() > 0
                && game.durationSeconds() < TeamInsightRules.LONG_GAME_SECONDS;
    }

    /** The last games against the same number of games before them. */
    static RuleResult recentForm(List<HeroGameFact> population) {
        List<HeroGameFact> timed = population.stream().filter(game -> game.playedAt() != null)
                .sorted(NEWEST_FIRST).toList();
        int window = Math.min(FORM_WINDOW, timed.size() / 2);
        if (window < MINIMUM) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(RECENT_FORM,
                    InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES,
                    "Recent form compares your last games with the games before them and needs at least "
                            + 2 * MINIMUM + " games with a known time.",
                    timed.size(), 2 * MINIMUM));
        }
        List<HeroGameFact> recent = timed.subList(0, window);
        List<HeroGameFact> previous = timed.subList(window, 2 * window);
        List<HeroGameFact> both = timed.subList(0, 2 * window);
        Frame frame = new Frame(RECENT_FORM, SELF, "self", MINIMUM, FULL, 5,
                (int) both.stream().filter(HeroGameFact::standalone).count(),
                InsightRules.window(recent, HeroGameFact::playedAt),
                "Your " + window + " games before them",
                InsightRules.window(previous, HeroGameFact::playedAt),
                new InsightFeed.Link(InsightFeed.LinkTarget.PERSONAL_OVERVIEW, null, null));

        List<InsightCandidate> candidates = new ArrayList<>();
        add(candidates, InsightRules.compare(frame, Measure.WIN_RATE, 0.15, recent, previous,
                game -> InsightRules.win(game.won()),
                groups -> "You won " + groups.wins() + " of your last " + groups.games() + " games ("
                        + InsightRules.percent(groups.comparison().subject()) + "), compared with "
                        + InsightRules.percent(groups.comparison().baseline()) + " in the "
                        + InsightRules.games(groups.baselineGames()) + " before them."));
        add(candidates, average(frame, Measure.KDA, 0.5, recent, previous,
                game -> InsightRules.kda(game.kills(), game.deaths(), game.assists()), "Your average KDA"));
        add(candidates, average(frame, Measure.GPM, 40, recent, previous,
                game -> InsightRules.number(game.goldPerMinute()), "Your average gold per minute"));
        add(candidates, average(frame, Measure.XPM, 40, recent, previous,
                game -> InsightRules.number(game.experiencePerMinute()), "Your average experience per minute"));
        add(candidates, average(frame, Measure.DEATHS, 1.0, recent, previous,
                game -> (double) game.deaths(), "Your average deaths per game"));
        return new RuleResult(candidates, List.of());
    }

    private static InsightCandidate average(
            Frame frame,
            Measure measure,
            double threshold,
            List<HeroGameFact> recent,
            List<HeroGameFact> previous,
            Function<HeroGameFact, Double> value,
            String subjectText
    ) {
        Statement statement = groups -> subjectText + " over your last " + InsightRules.games(groups.games())
                + " is " + measure.format(groups.comparison().subject()) + ", compared with "
                + measure.format(groups.comparison().baseline()) + " in the "
                + InsightRules.games(groups.baselineGames()) + " before them.";
        return InsightRules.compare(frame, measure, threshold, recent, previous, value, statement);
    }

    /** Each hero with enough games against the player's games on other heroes. */
    private static HeroAnalysis heroVsRest(List<HeroGameFact> population) {
        Map<UUID, List<HeroGameFact>> byHero = new LinkedHashMap<>();
        for (HeroGameFact game : population) {
            if (game.heroId() != null) {
                byHero.computeIfAbsent(game.heroId(), ignored -> new ArrayList<>()).add(game);
            }
        }
        int known = byHero.values().stream().mapToInt(List::size).sum();
        List<List<HeroGameFact>> eligible = byHero.values().stream()
                .filter(games -> games.size() >= MINIMUM && known - games.size() >= MINIMUM)
                .sorted(Comparator.comparing(games -> games.get(0).heroId()))
                .toList();
        if (eligible.isEmpty()) {
            int most = byHero.values().stream().mapToInt(List::size).max().orElse(0);
            var skipped = RuleResult.notEvaluated(new InsightFeed.NotEvaluated(HERO_VS_REST,
                    InsightFeed.NotEvaluatedReason.NO_ELIGIBLE_SUBJECT,
                    "Hero comparisons need a hero with at least " + MINIMUM + " games and " + MINIMUM
                            + " games on other heroes.",
                    most, MINIMUM));
            return new HeroAnalysis(skipped, List.of());
        }

        int comparisons = 2 * eligible.size();
        List<PersonalInsightStats.HeroComparison> records = new ArrayList<>();
        List<InsightCandidate> candidates = new ArrayList<>();
        for (List<HeroGameFact> heroGames : eligible) {
            HeroGameFact hero = heroGames.get(0);
            List<HeroGameFact> rest = population.stream()
                    .filter(game -> game.heroId() != null && !game.heroId().equals(hero.heroId()))
                    .toList();
            String name = hero.heroName() == null ? "this hero" : hero.heroName();
            Frame frame = new Frame(HERO_VS_REST,
                    new InsightFeed.Subject(InsightFeed.SubjectType.HERO, hero.heroId(), hero.heroName(),
                            hero.heroSlug(), hero.heroIconUrl()),
                    hero.heroId().toString(), MINIMUM, FULL, comparisons,
                    (int) heroGames.stream().filter(HeroGameFact::standalone).count()
                            + (int) rest.stream().filter(HeroGameFact::standalone).count(),
                    InsightRules.window(heroGames, HeroGameFact::playedAt),
                    "Your games on other heroes",
                    InsightRules.window(rest, HeroGameFact::playedAt),
                    new InsightFeed.Link(InsightFeed.LinkTarget.PERSONAL_HERO, hero.heroId(), hero.heroSlug()));
            var winRate = InsightRules.compare(frame, Measure.WIN_RATE, 0.15, heroGames, rest,
                    game -> InsightRules.win(game.won()),
                    groups -> "You won " + groups.wins() + " of " + InsightRules.games(groups.games()) + " on "
                            + name + " (" + InsightRules.percent(groups.comparison().subject())
                            + "), compared with " + InsightRules.percent(groups.comparison().baseline())
                            + " in your " + InsightRules.games(groups.baselineGames()) + " on other heroes.");
            var kda = InsightRules.compare(frame, Measure.KDA, 1.0, heroGames, rest,
                    game -> InsightRules.kda(game.kills(), game.deaths(), game.assists()),
                    groups -> "Your average KDA on " + name + " is "
                            + Measure.KDA.format(groups.comparison().subject()) + " over "
                            + InsightRules.games(groups.games()) + ", compared with "
                            + Measure.KDA.format(groups.comparison().baseline()) + " in your "
                            + InsightRules.games(groups.baselineGames()) + " on other heroes.");
            add(candidates, winRate);
            add(candidates, kda);
            if (winRate != null && kda != null) {
                records.add(PersonalInsightStats.HeroComparison.of(hero, winRate, kda));
            }
        }
        records.sort(Comparator.comparingInt(PersonalInsightStats.HeroComparison::games).reversed());
        return new HeroAnalysis(new RuleResult(candidates, List.of()), List.copyOf(records));
    }

    private static void add(List<InsightCandidate> candidates, InsightCandidate candidate) {
        if (candidate != null) {
            candidates.add(candidate);
        }
    }

    private static boolean inRange(OffsetDateTime playedAt, AnalyticsFilters filters) {
        return playedAt != null
                && (filters.from() == null || !playedAt.isBefore(filters.from()))
                && (filters.to() == null || playedAt.isBefore(filters.to()));
    }
}

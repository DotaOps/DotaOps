package si.um.feri.dotaops.backend.analytics.insight;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;

import static org.assertj.core.api.Assertions.assertThat;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.personalGame;

class PersonalInsightRulesTest {

    private static final UUID HERO = new UUID(7, 1);
    private static final AnalyticsFilters NO_FILTERS = new AnalyticsFilters(null, null, null, null, 10);

    @Test
    void showsTheActualRecordEvenWhenNoComparisonPasses() {
        List<HeroGameFact> games = new ArrayList<>();
        for (int i = 0; i < 253; i++) {
            games.add(personalGame(i + 1, i % 2 == 0, 5, 2, 3, i == 0 ? 500 : null, HERO, true));
        }
        var feed = PersonalInsightRules.feed(InsightFixtures.NOW, null, null, games);
        assertThat(feed.insights()).isEmpty();
        var stats = feed.personalStats();
        assertThat(stats.recent().record()).isEqualTo(new PersonalInsightStats.Score(15, 8));
        assertThat(stats.previous().record()).isEqualTo(new PersonalInsightStats.Score(15, 7));
        assertThat(stats.recent().avgKda()).isEqualByComparingTo("4");
        assertThat(stats.recent().avgGpm()).isEqualByComparingTo("500");
        assertThat(stats.previous().avgGpm()).isNull();
        assertThat(stats.currentStreak()).isEqualTo(1);
        assertThat(stats.longestWinStreak()).isEqualTo(1);
        assertThat(stats.mostPlayed().getFirst().record()).isEqualTo(new PersonalInsightStats.Score(253, 127));
        var groups = stats.progress().groups();
        assertThat(groups).hasSize(12);
        assertThat(groups.stream().mapToInt(PersonalProgress.Period::games).sum()).isEqualTo(253);
        assertThat(groups.stream().mapToInt(PersonalProgress.Period::wins).sum()).isEqualTo(127);
        assertThat(groups.getFirst().games()).isEqualTo(22);
        assertThat(groups.getFirst().from()).isEqualTo(InsightFixtures.NOW.minusHours(253));
        assertThat(groups.getLast().to()).isEqualTo(InsightFixtures.NOW.minusHours(1));
        assertThat(groups.getLast().gpm().games()).isEqualTo(1);
        assertThat(groups.getLast().gpm().value()).isEqualByComparingTo("500");
        assertThat(groups.getFirst().gpm().value()).isNull();
        assertThat(groups.getFirst().deathsPerTen().value()).isEqualByComparingTo("0.5");
        assertThat(groups.getFirst().lastHitsPerMinute().value()).isEqualByComparingTo("2.50");
        assertThat(groups.getFirst().takedownsPerTen().value()).isEqualByComparingTo("2");
    }

    @Test
    void progressRetainsInactiveGapsAndSeparatesHeroesAcrossTheYearBoundary() {
        var otherHero = new UUID(7, 2);
        var games = List.of(personalGame(1, true, 1, 0, 0, 530, HERO, true),
                personalGame(24 * 366, false, 1, 4, 1, 430, otherHero, true),
                personalGame(-1, false, 2, 0, 2, 200, HERO, true));
        var stats = feed(games).personalStats();
        assertThat(stats.progress().months()).extracting(PersonalProgress.Period::wins).containsExactly(0, 1);
        assertThat(stats.progress().groups()).singleElement().satisfies(group -> assertThat(group.games()).isEqualTo(2));
        assertThat(stats.mostPlayed().getFirst().record().games()).isEqualTo(2);
        assertThat(stats.mostPlayed().getFirst().progress().months()).singleElement().satisfies(month -> {
            assertThat(month.games()).isEqualTo(1);
            assertThat(month.gpm().value()).isEqualByComparingTo("530");
        });
        assertThat(PersonalProgress.from(List.of()).months()).isEmpty();
    }

    @Test
    void monthsAreBoundedButAllDatedGamesStayInTheGroups() {
        var games = java.util.stream.IntStream.range(0, 30)
                .mapToObj(i -> personalGame(1 + i * 32 * 24, true, 2, 0, 4, 400, HERO, true)).toList();
        var progress = PersonalProgress.from(games);
        assertThat(progress.months()).hasSize(24);
        assertThat(progress.months().getFirst().from()).isEqualTo(games.get(23).playedAt());
        assertThat(progress.groups()).hasSize(6).allMatch(period -> period.games() == 5);
    }

    @Test
    void aSmallOrUndatedSampleStillHasFactsWithoutInventingAComparison() {
        var games = List.of(personalGame(1, false, 1, 0, 2, null, HERO, true),
                personalGame(2, false, 3, 0, 1, null, HERO, true),
                personalGame(-1, true, 0, 1, 0, 500, HERO, true));
        var stats = feed(games).personalStats();
        assertThat(stats.recentWins()).containsExactly(false, false);
        assertThat(stats.currentStreak()).isEqualTo(2);
        assertThat(stats.longestWinStreak()).isZero();
        assertThat(stats.previous()).isNull();
        assertThat(stats.recent().avgGpm()).isNull();
        assertThat(stats.longGames()).isEqualTo(new PersonalInsightStats.Score(3, 1));
        assertThat(feed(List.of()).personalStats().recent()).isNull();
    }

    @Test
    void aClearChangeInRecentFormIsAnInsightWithItsEvidence() {
        List<HeroGameFact> games = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            boolean recent = index < 15;
            int wobble = index % 3;
            games.add(personalGame(index + 1, recent, recent ? 10 + wobble : 2 + wobble, recent ? 2 : 6,
                    recent ? 9 : 4, recent ? 640 + 10 * wobble : 420 + 10 * wobble, null, index % 10 == 0));
        }

        InsightFeed feed = feed(games);

        assertThat(feed.insights()).isNotEmpty()
                .hasSizeLessThanOrEqualTo(InsightEngine.MAX_PER_RULE)
                .allSatisfy(insight -> {
                    assertThat(insight.rule()).isEqualTo(PersonalInsightRules.RECENT_FORM);
                    assertThat(insight.subject().type()).isEqualTo(InsightFeed.SubjectType.SELF);
                    assertThat(insight.sample().games()).isEqualTo(15);
                    assertThat(insight.sample().baselineGames()).isEqualTo(15);
                    assertThat(insight.sample().standaloneGames()).isEqualTo(3);
                    assertThat(insight.window().from()).isEqualTo(InsightFixtures.NOW.minusHours(15));
                    assertThat(insight.window().to()).isEqualTo(InsightFixtures.NOW.minusHours(1));
                    assertThat(insight.baseline().from()).isEqualTo(InsightFixtures.NOW.minusHours(30));
                    assertThat(insight.confidence().level()).isEqualTo(InsightFeed.Level.HIGH);
                    assertThat(insight.link().target()).isEqualTo(InsightFeed.LinkTarget.PERSONAL_OVERVIEW);
                });
        assertThat(feed.insights()).anySatisfy(insight -> {
            assertThat(insight.metric().key()).isEqualTo("winRate");
            assertThat(insight.value()).isEqualByComparingTo("100.0");
            assertThat(insight.baseline().value()).isEqualByComparingTo("0.0");
            assertThat(insight.statement())
                    .isEqualTo("You won 15 of your last 15 games (100%), compared with 0% in the 15 games before them.");
        });
        InsightFixtures.assertDescriptive(feed);
    }

    @Test
    void tooFewGamesRunNoRuleAndSayWhy() {
        List<HeroGameFact> games = new ArrayList<>();
        for (int index = 0; index < 8; index++) {
            games.add(personalGame(index + 1, index < 4, 10, 1, 10, 700, HERO, false));
        }

        InsightFeed feed = feed(games);

        assertThat(feed.insights()).isEmpty();
        assertThat(feed.withheld()).isEmpty();
        assertThat(feed.notEvaluated()).extracting(entry -> entry.rule().id())
                .containsExactly("personal.duration-split", "personal.hero-vs-rest", "personal.recent-form");
        assertThat(feed.notEvaluated()).filteredOn(entry -> entry.rule().equals(PersonalInsightRules.RECENT_FORM))
                .singleElement()
                .satisfies(entry -> {
                    assertThat(entry.reason()).isEqualTo(InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES);
                    assertThat(entry.games()).isEqualTo(8);
                    assertThat(entry.minimum()).isEqualTo(10);
                });
        InsightFixtures.assertDescriptive(feed);
    }

    @Test
    void aLargeButUnstableDifferenceInASmallSampleIsWithheld() {
        // Ten games: 4 of the last 5 won, 1 of the 5 before. A 60-point swing, but |z| is about 1.9.
        List<HeroGameFact> games = new ArrayList<>();
        boolean[] won = {true, true, false, true, true, false, false, true, false, false};
        for (int index = 0; index < won.length; index++) {
            games.add(personalGame(index + 1, won[index], 5, 5, 5, 500, null, false));
        }

        InsightFeed feed = feed(games);

        assertThat(feed.insights()).isEmpty();
        assertThat(feed.withheld()).singleElement().satisfies(withheld -> {
            assertThat(withheld.metric().key()).isEqualTo("winRate");
            assertThat(withheld.reason()).isEqualTo(InsightFeed.WithheldReason.DIFFERENCE_NOT_STABLE);
            assertThat(withheld.sample().games()).isEqualTo(5);
        });
    }

    @Test
    void missingValuesLowerCoverageAndHoldTheMetricBack() {
        List<HeroGameFact> games = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            boolean recent = index < 15;
            // Gold per minute only in 6 games of each window: 12 of 30.
            Integer gpm = index % 15 < 6 ? (recent ? 700 + index : 400 + index) : null;
            games.add(personalGame(index + 1, index % 2 == 0, 5, 5, 5, gpm, null, false));
        }

        InsightFeed feed = feed(games);

        assertThat(feed.insights()).noneMatch(insight -> insight.metric().key().equals("gpm"));
        assertThat(feed.withheld()).filteredOn(withheld -> withheld.metric().key().equals("gpm"))
                .singleElement()
                .satisfies(withheld -> {
                    assertThat(withheld.reason()).isEqualTo(InsightFeed.WithheldReason.COVERAGE_TOO_LOW);
                    assertThat(withheld.coverage().gamesWithValue()).isEqualTo(12);
                    assertThat(withheld.coverage().gamesInScope()).isEqualTo(30);
                });
    }

    @Test
    void aHeroThatStandsOutIsComparedWithTheOtherHeroes() {
        List<HeroGameFact> games = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            games.add(personalGame(2 * index + 1, index != 5, 12, 2, 10, 600, HERO, false));
        }
        for (int index = 0; index < 30; index++) {
            games.add(personalGame(2 * index + 2, index % 3 == 0, 4, 6, 6, 450, new UUID(7, 100 + index % 10), false));
        }

        InsightFeed feed = feed(games);

        assertThat(feed.insights()).filteredOn(insight -> insight.rule().equals(PersonalInsightRules.HERO_VS_REST))
                .isNotEmpty()
                .allSatisfy(insight -> {
                    assertThat(insight.subject().type()).isEqualTo(InsightFeed.SubjectType.HERO);
                    assertThat(insight.subject().id()).isEqualTo(HERO);
                    assertThat(insight.link().target()).isEqualTo(InsightFeed.LinkTarget.PERSONAL_HERO);
                    assertThat(insight.link().id()).isEqualTo(HERO);
                    assertThat(insight.sample().games()).isEqualTo(12);
                    assertThat(insight.sample().baselineGames()).isEqualTo(30);
                    assertThat(insight.baseline().label()).isEqualTo("Your games on other heroes");
                    assertThat(insight.confidence().comparisons()).isEqualTo(2);
                })
                .anySatisfy(insight -> assertThat(insight.statement()).isEqualTo(
                        "You won 11 of 12 games on Hero 0001 (92%), compared with 33% in your 30 games on other heroes."));
        InsightFixtures.assertDescriptive(feed);
    }

    @Test
    void unknownOutcomesAndGamesOutsideTheTimeRangeAreLeftOut() {
        List<HeroGameFact> facts = new ArrayList<>();
        facts.add(personalGame(1, null, 5, 5, 5, 500, null, false));
        facts.add(personalGame(2, true, 5, 5, 5, 500, null, true));
        facts.add(personalGame(500, true, 5, 5, 5, 500, null, false));
        AnalyticsFilters lastWeek = new AnalyticsFilters(null, null, null, null,
                InsightFixtures.NOW.minusDays(7), InsightFixtures.NOW, 10);

        PersonalInsightRules.Population population = PersonalInsightRules.population(facts, lastWeek);

        assertThat(population.games()).singleElement().satisfies(game -> assertThat(game.standalone()).isTrue());
        assertThat(population.excluded()).isEqualTo(1);
    }

    @Test
    void showsTheActualHeroAndOtherHeroRecordsEvenWhenTheDifferenceIsUnstable() {
        List<HeroGameFact> games = new ArrayList<>();
        for (int i = 0; i < 5; i++) {
            games.add(personalGame(2 * i + 1, i < 3, 5, 2, 1, 400, HERO, true));
            games.add(personalGame(2 * i + 2, i < 2, 4, 2, 1, 450, new UUID(7, 2), true));
        }
        games.add(personalGame(11, true, 50, 0, 0, 500, null, true));
        var feed = feed(games);
        assertThat(feed.withheld()).anyMatch(item -> item.rule().equals(PersonalInsightRules.HERO_VS_REST));
        assertThat(feed.insights()).noneMatch(item -> item.rule().equals(PersonalInsightRules.HERO_VS_REST));
        var records = feed.personalStats().heroComparisons();
        assertThat(records).hasSize(2);
        var hero = records.getFirst();
        assertThat(hero.id()).isEqualTo(HERO);
        assertThat(hero.games()).isEqualTo(5);
        assertThat(hero.otherGames()).isEqualTo(5);
        assertThat(hero.winRate()).isEqualByComparingTo("60");
        assertThat(hero.otherWinRate()).isEqualByComparingTo("40");
        assertThat(hero.avgKda()).isEqualByComparingTo("3");
        assertThat(hero.otherAvgKda()).isEqualByComparingTo("2.50");
        assertThat(feed(games.subList(0, 9)).personalStats().heroComparisons()).isEmpty();
    }

    @Test
    void includesAllEligibleHeroesBeyondTheTrendAndWithheldLimits() {
        var games = java.util.stream.IntStream.range(0, 126)
                .mapToObj(i -> personalGame(i + 1, true, 1, 1, 1, 400, new UUID(7, i % 25), true)).toList();
        var stats = feed(games).personalStats();
        assertThat(stats.heroComparisons()).hasSize(25);
        assertThat(stats.heroComparisons().getFirst().games()).isEqualTo(6);
        assertThat(stats.mostPlayed()).hasSize(3);
    }

    @Test
    void theSameGamesInAnyOrderGiveTheSameFeed() {
        List<HeroGameFact> games = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            games.add(personalGame(index + 1, index % 3 != 0 || index < 12, 3 + index % 7, 1 + index % 4, 6,
                    index % 5 == 0 ? null : 400 + 7 * index, new UUID(7, index % 4), index % 6 == 0));
        }
        InsightFeed first = feed(games);
        List<HeroGameFact> shuffled = new ArrayList<>(games);
        Collections.shuffle(shuffled, new Random(11));

        assertThat(feed(shuffled)).isEqualTo(first);
    }

    private static InsightFeed feed(List<HeroGameFact> facts) {
        return PersonalInsightRules.feed(InsightFixtures.NOW, null, null,
                PersonalInsightRules.population(facts, NO_FILTERS).games());
    }
}

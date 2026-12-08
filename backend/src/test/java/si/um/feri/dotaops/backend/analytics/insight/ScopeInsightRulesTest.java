package si.um.feri.dotaops.backend.analytics.insight;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.domain.TeamPlayerFact;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesGameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesPlayerRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.GameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.PlayerRow;

import static org.assertj.core.api.Assertions.assertThat;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.hero;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.player;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.pick;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.series;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.seriesGame;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.seriesRow;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.team;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.teamGame;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.teamRow;
import static si.um.feri.dotaops.backend.analytics.insight.InsightFixtures.tournamentGame;

/** The team, tournament and match rules. */
class ScopeInsightRulesTest {

    private static final TeamRef ALPHA = team(1, "Alpha");
    private static final TeamRef BRAVO = team(2, "Bravo");
    private static final InsightFeed.Subject ALPHA_SUBJECT = new InsightFeed.Subject(InsightFeed.SubjectType.TEAM,
            ALPHA.id(), ALPHA.name(), ALPHA.slug(), null);
    private static final InsightFeed.Link TOURNAMENT_LINK = new InsightFeed.Link(
            InsightFeed.LinkTarget.TOURNAMENT_ANALYTICS, new UUID(3, 1), "cup");

    // --- team ------------------------------------------------------------------------------------------------------

    @Test
    void teamFormAndDurationSplitDescribeTheTeam() {
        List<TeamGameFact> games = new ArrayList<>();
        List<TeamPlayerFact> rows = new ArrayList<>();
        for (int index = 0; index < 30; index++) {
            boolean recent = index < 15;
            // Recent games won, with more kills; long games (every third) lost before.
            boolean won = recent || index % 2 == 0;
            TeamGameFact game = teamGame(index + 1, won, index % 3 == 0 ? 2700 : 1900, 10);
            games.add(game);
            for (int slot = 0; slot < 5; slot++) {
                rows.add(teamRow(game, slot, recent ? 6 + index % 2 : 3 + index % 2, recent ? 3 : 5));
            }
        }

        InsightFeed feed = InsightFixtures.feed(TeamInsightRules.evaluate(ALPHA_SUBJECT, games, rows));

        assertThat(feed.insights()).filteredOn(insight -> insight.rule().equals(TeamInsightRules.RECENT_FORM))
                .isNotEmpty()
                .allSatisfy(insight -> {
                    assertThat(insight.subject()).isEqualTo(ALPHA_SUBJECT);
                    assertThat(insight.link().target()).isEqualTo(InsightFeed.LinkTarget.TEAM_ANALYTICS);
                    assertThat(insight.sample().standaloneGames()).isNull();
                })
                .anySatisfy(insight -> assertThat(insight.statement()).isEqualTo(
                        "Alpha won 15 of its last 15 games (100%), compared with 47% in the 15 games before them."));
        InsightFixtures.assertDescriptive(feed);
    }

    @Test
    void teamDurationSplitNeedsBothKindsOfGamesAndCountsGamesWithoutADuration() {
        List<TeamGameFact> games = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            games.add(teamGame(index + 1, index < 2, 2700, 10));
        }
        for (int index = 12; index < 24; index++) {
            games.add(teamGame(index + 1, index != 12, 1800, 10));
        }
        games.add(teamGame(40, true, null, 10));

        InsightFeed feed = InsightFixtures.feed(TeamInsightRules.evaluate(ALPHA_SUBJECT, games, List.of()));

        assertThat(feed.insights()).filteredOn(insight -> insight.rule().equals(TeamInsightRules.DURATION_SPLIT))
                .singleElement()
                .satisfies(insight -> {
                    assertThat(insight.direction()).isEqualTo(InsightFeed.Direction.LOWER);
                    assertThat(insight.coverage().gamesWithValue()).isEqualTo(24);
                    assertThat(insight.coverage().gamesInScope()).isEqualTo(25);
                    assertThat(insight.statement()).isEqualTo("Alpha won 2 of 12 games that lasted 40 minutes or "
                            + "longer (17%), compared with 92% of its 12 shorter games.");
                });

        InsightFeed tooFew = InsightFixtures.feed(TeamInsightRules.evaluate(ALPHA_SUBJECT, games.subList(0, 8),
                List.of()));
        assertThat(tooFew.insights()).isEmpty();
        assertThat(tooFew.notEvaluated()).extracting(entry -> entry.rule().id())
                .containsExactly("team.duration-split", "team.recent-form");
        InsightFixtures.assertDescriptive(tooFew);
    }

    // --- tournament ------------------------------------------------------------------------------------------------

    @Test
    void sideBalanceAgainstAnEvenSplit() {
        List<GameRow> sample = new ArrayList<>();
        for (int index = 0; index < 40; index++) {
            sample.add(tournamentGame(index, index < 30 ? "RADIANT" : "DIRE", true));
        }

        InsightFeed feed = InsightFixtures.feed(TournamentInsightRules.evaluate(TOURNAMENT_LINK, sample, Map.of(), 40));

        assertThat(feed.insights()).singleElement().satisfies(insight -> {
            assertThat(insight.rule()).isEqualTo(TournamentInsightRules.SIDE_BALANCE);
            assertThat(insight.subject().name()).isEqualTo("Radiant");
            assertThat(insight.value()).isEqualByComparingTo("75.0");
            assertThat(insight.baseline().value()).isEqualByComparingTo("50.0");
            assertThat(insight.baseline().games()).isNull();
            assertThat(insight.confidence().level()).isEqualTo(InsightFeed.Level.HIGH);
            assertThat(insight.confidence().test()).isEqualTo("one-proportion");
            assertThat(insight.link()).isEqualTo(TOURNAMENT_LINK);
            assertThat(insight.statement())
                    .isEqualTo("Radiant won 30 of 40 imported games (75%), compared with an even 50%.");
        });
        InsightFixtures.assertDescriptive(feed);

        // The same games when only 40 of 100 played games are imported: too little of the tournament.
        InsightFeed partial = InsightFixtures.feed(TournamentInsightRules.evaluate(TOURNAMENT_LINK, sample, Map.of(),
                100));
        assertThat(partial.insights()).isEmpty();
        assertThat(partial.withheld()).singleElement().satisfies(withheld ->
                assertThat(withheld.reason()).isEqualTo(InsightFeed.WithheldReason.COVERAGE_TOO_LOW));

        InsightFeed small = InsightFixtures.feed(TournamentInsightRules.evaluate(TOURNAMENT_LINK, sample.subList(0, 9),
                Map.of(), 9));
        assertThat(small.notEvaluated()).filteredOn(entry -> entry.rule().equals(TournamentInsightRules.SIDE_BALANCE))
                .singleElement()
                .satisfies(entry -> assertThat(entry.reason())
                        .isEqualTo(InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES));
    }

    @Test
    void heroWinRatesOfHeroesPickedOftenEnough() {
        HeroRef often = hero(1);
        HeroRef rare = hero(2);
        List<GameRow> sample = new ArrayList<>();
        Map<UUID, List<PlayerRow>> rows = new HashMap<>();
        for (int index = 0; index < 20; index++) {
            GameRow game = tournamentGame(index, "RADIANT", true);
            sample.add(game);
            List<PlayerRow> picks = new ArrayList<>();
            if (index < 12) {
                picks.add(pick(game, often, true, true));
            }
            if (index < 3) {
                picks.add(pick(game, rare, false, false));
            }
            rows.put(game.id(), picks);
        }

        InsightFeed feed = InsightFixtures.feed(TournamentInsightRules.evaluate(TOURNAMENT_LINK, sample, rows, 20));

        assertThat(feed.insights()).filteredOn(insight -> insight.rule().equals(TournamentInsightRules.HERO_WIN_RATE))
                .singleElement()
                .satisfies(insight -> {
                    assertThat(insight.subject().id()).isEqualTo(often.id());
                    assertThat(insight.link().target()).isEqualTo(InsightFeed.LinkTarget.HERO_PAGE);
                    assertThat(insight.link().slug()).isEqualTo("hero-1");
                    assertThat(insight.confidence().comparisons()).isEqualTo(1);
                    assertThat(insight.statement()).isEqualTo(
                            "Hero 1 won 12 of the 12 imported games it was picked in (100%), compared with an even 50%.");
                });
        InsightFixtures.assertDescriptive(feed);
    }

    // --- match -----------------------------------------------------------------------------------------------------

    @Test
    void matchEconomyAndAStandoutPlayer() {
        PlayerRef star = player(1, "Star");
        List<SeriesGameRow> games = new ArrayList<>();
        Map<UUID, List<SeriesPlayerRow>> rows = new HashMap<>();
        int[] alphaGold = {640, 655, 630};
        double[] starKills = {14, 15, 14};
        for (int number = 1; number <= 3; number++) {
            SeriesGameRow game = seriesGame(number, ALPHA, BRAVO, 10);
            games.add(game);
            List<SeriesPlayerRow> gameRows = new ArrayList<>();
            for (int slot = 0; slot < 10; slot++) {
                boolean alpha = slot < 5;
                PlayerRef ref = slot == 0 ? star : slot == 9 ? null : player(slot + 1, "P" + slot);
                int kills = slot == 0 ? (int) starKills[number - 1] : 2 + slot % 2;
                gameRows.add(seriesRow(game, alpha ? ALPHA : BRAVO, alpha, slot, ref, kills, slot == 0 ? 1 : 4,
                        slot == 0 ? 12 : 5, alpha ? alphaGold[number - 1] : 450 + slot));
            }
            rows.put(game.id(), gameRows);
        }

        InsightFeed feed = InsightFixtures.feed(MatchInsightRules.evaluate(series(ALPHA, BRAVO, 3), games, rows, 3));

        assertThat(feed.insights()).anySatisfy(insight -> {
            assertThat(insight.rule()).isEqualTo(MatchInsightRules.ECONOMY_GAP);
            assertThat(insight.subject().id()).isEqualTo(ALPHA.id());
            assertThat(insight.confidence().test()).isEqualTo("paired-mean");
            assertThat(insight.link().target()).isEqualTo(InsightFeed.LinkTarget.SERIES);
            assertThat(insight.statement()).startsWith("Alpha's players earned 3,208 gold per minute combined");
        });
        assertThat(feed.insights()).anySatisfy(insight -> {
            assertThat(insight.rule()).isEqualTo(MatchInsightRules.PLAYER_STANDOUT);
            assertThat(insight.subject().id()).isEqualTo(star.profileId());
            assertThat(insight.direction()).isEqualTo(InsightFeed.Direction.HIGHER);
            assertThat(insight.sample().games()).isEqualTo(3);
            assertThat(insight.sample().baselineGames()).isEqualTo(27);
        });
        // The unlinked player in slot 9 is never a subject, and nobody is singled out for a low KDA.
        assertThat(feed.insights()).noneMatch(insight -> insight.subject().type() == InsightFeed.SubjectType.PLAYER
                && !star.profileId().equals(insight.subject().id()));
        assertThat(feed.withheld()).noneMatch(withheld -> withheld.subject().type() == InsightFeed.SubjectType.PLAYER
                && withheld.subject().id() == null);
        InsightFixtures.assertDescriptive(feed);

        InsightFeed twoGames = InsightFixtures.feed(MatchInsightRules.evaluate(series(ALPHA, BRAVO, 3),
                games.subList(0, 2), rows, 2));
        assertThat(twoGames.insights()).isEmpty();
        assertThat(twoGames.notEvaluated()).extracting(InsightFeed.NotEvaluated::reason)
                .containsOnly(InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES);
        InsightFixtures.assertDescriptive(twoGames);
    }

    @Test
    void aSeriesWithoutBothTeamsHasNoEconomyComparison() {
        InsightFeed feed = InsightFixtures.feed(MatchInsightRules.evaluate(series(ALPHA, null, 1), List.of(),
                Map.of(), 0));

        assertThat(feed.notEvaluated()).filteredOn(entry -> entry.rule().equals(MatchInsightRules.ECONOMY_GAP))
                .singleElement()
                .satisfies(entry -> assertThat(entry.reason())
                        .isEqualTo(InsightFeed.NotEvaluatedReason.NO_ELIGIBLE_SUBJECT));
    }
}

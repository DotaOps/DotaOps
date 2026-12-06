package si.um.feri.dotaops.backend.integration;

import java.util.List;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.PlayerMetrics;
import si.um.feri.dotaops.backend.analytics.domain.PlayerProgressPoint;
import si.um.feri.dotaops.backend.analytics.domain.TeamMetrics;
import si.um.feri.dotaops.backend.analytics.repository.AnalyticsRepository;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The analytics take a game's outcome from its winner, not from each player row's is_winner, and leave a game without
 * a winner out of games, wins and losses (V38 and AnalyticsRepository). Everything runs in a rolled-back transaction.
 */
@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class AnalyticsOutcomeIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private AnalyticsRepository analyticsRepository;

    @Test
    void outcomeComesFromTheGameWinnerAndGamesWithoutAWinnerAreLeftOut() {
        inRolledBackTransaction(() -> {
            Fixture fixture = insertFixture();
            AnalyticsFilters tournament = new AnalyticsFilters(fixture.tournamentId(), null, null, null, 10);

            // Game 1: A won, but B's row also says is_winner. Game 2: no winner, rows still carry flags.
            TeamMetrics teamA = team(analyticsRepository.findTeamMetrics(tournament), fixture.teamA());
            TeamMetrics teamB = team(analyticsRepository.findTeamMetrics(tournament), fixture.teamB());
            assertThat(List.of(teamA.gamesPlayed(), teamA.wins(), teamA.losses())).containsExactly(1, 1, 0);
            assertThat(List.of(teamB.gamesPlayed(), teamB.wins(), teamB.losses())).containsExactly(1, 0, 1);

            PlayerMetrics playerB = player(analyticsRepository.findPlayerMetrics(tournament), fixture.playerB());
            assertThat(List.of(playerB.gamesPlayed(), playerB.wins(), playerB.losses())).containsExactly(1, 0, 1);
            assertThat(playerB.kills()).isEqualTo(4); // game 2's kills are left out with the game

            TeamMetrics aggregateB = analyticsRepository
                    .findTeamAggregateMetrics(fixture.teamB(), tournament, true)
                    .orElseThrow();
            assertThat(List.of(aggregateB.gamesPlayed(), aggregateB.wins())).containsExactly(1, 0);

            // Listings keep the game without a winner, with an unknown result.
            List<PlayerProgressPoint> progress = analyticsRepository.findPlayerProgress(
                    fixture.playerB(), tournament, true);
            assertThat(progress).extracting(PlayerProgressPoint::matchGameId)
                    .containsExactlyInAnyOrder(fixture.decidedGame(), fixture.undecidedGame());
            assertThat(progress).filteredOn(point -> point.matchGameId().equals(fixture.decidedGame()))
                    .extracting(PlayerProgressPoint::won).containsExactly(false);
            assertThat(progress).filteredOn(point -> point.matchGameId().equals(fixture.undecidedGame()))
                    .extracting(PlayerProgressPoint::won).containsNull();
            return null;
        });
    }

    private Fixture insertFixture() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        UUID playerA = insertProfile("outcome-a-" + suffix);
        UUID playerB = insertProfile("outcome-b-" + suffix);
        UUID teamA = insertTeam("Outcome A " + suffix, "outcome-a-" + suffix);
        UUID teamB = insertTeam("Outcome B " + suffix, "outcome-b-" + suffix);
        UUID tournamentId = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '1 day', true, 8)
                returning id
                """,
                UUID.class,
                "outcome-" + suffix,
                "Outcome " + suffix);
        UUID matchId = jdbcTemplate.queryForObject(
                """
                insert into public.matches (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id)
                values (?, 'Final', 1, 'finished', 3, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamA,
                teamB);

        UUID decidedGame = insertGame(matchId, 1, teamA, teamB, teamA);
        UUID decidedImport = insertImport(matchId, decidedGame);
        insertPlayer(decidedImport, matchId, decidedGame, teamA, playerA, true, true, 7);
        insertPlayer(decidedImport, matchId, decidedGame, teamB, playerB, false, true, 4); // inconsistent flag: B lost

        UUID undecidedGame = insertGame(matchId, 2, teamA, teamB, null);
        UUID undecidedImport = insertImport(matchId, undecidedGame);
        insertPlayer(undecidedImport, matchId, undecidedGame, teamA, playerA, true, true, 9);
        insertPlayer(undecidedImport, matchId, undecidedGame, teamB, playerB, false, false, 6);

        // Team metrics count only games with all ten player rows (#170).
        completeLineups(tournamentId);

        return new Fixture(tournamentId, teamA, teamB, playerB, decidedGame, undecidedGame);
    }

    private UUID insertProfile(String nickname) {
        return jdbcTemplate.queryForObject(
                "insert into public.profiles (nickname) values (?) returning id", UUID.class, nickname);
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class, name, slug);
    }

    private UUID insertGame(UUID matchId, int number, UUID radiant, UUID dire, UUID winner) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, ?, ?::public.dotaops_match_status, ?, ?, ?, ?, 2000, now() - make_interval(hours => ?))
                returning id
                """,
                UUID.class,
                matchId,
                number,
                winner == null ? "scheduled" : "finished",
                randomDotaMatchId(),
                radiant,
                dire,
                winner,
                10 - number);
    }

    /** One import per game, carrying the game's Dota match id (a trigger enforces that). */
    private UUID insertImport(UUID matchId, UUID gameId) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id)
                select ?, mg.id, mg.dota_match_id from public.match_games mg where mg.id = ?
                returning id
                """,
                UUID.class,
                matchId,
                gameId);
    }

    private void insertPlayer(
            UUID importId,
            UUID matchId,
            UUID gameId,
            UUID teamId,
            UUID profileId,
            boolean radiant,
            boolean isWinner,
            int kills
    ) {
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_id, match_game_id, team_id, profile_id, player_slot, is_radiant, is_winner,
                   kills, deaths, assists)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, 2, 3)
                """,
                importId,
                matchId,
                gameId,
                teamId,
                profileId,
                radiant ? 0 : 128,
                radiant,
                isWinner,
                kills);
    }

    private static TeamMetrics team(List<TeamMetrics> metrics, UUID teamId) {
        return metrics.stream().filter(metric -> metric.teamId().equals(teamId)).findFirst().orElseThrow();
    }

    private static PlayerMetrics player(List<PlayerMetrics> metrics, UUID profileId) {
        return metrics.stream().filter(metric -> metric.profileId().equals(profileId)).findFirst().orElseThrow();
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private record Fixture(
            UUID tournamentId,
            UUID teamA,
            UUID teamB,
            UUID playerB,
            UUID decidedGame,
            UUID undecidedGame
    ) {
    }
}

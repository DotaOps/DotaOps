package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.hasSize;
import static org.hamcrest.Matchers.is;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Compare V2 (#167) on a real database, through the HTTP API with real authentication. Each test seeds its own data
 * inside a transaction that is rolled back, so nothing stays in the shared local database.
 *
 * <p>Fixture: a public tournament where team A beats team B 2-1 (plus one game without a winner), and a private
 * tournament where team A plays team C. Player 2 is A's teammate but also played one private game for team C and has
 * one standalone import; neither may reach a teammate comparison.
 */
@SpringBootTest(classes = si.um.feri.dotaops.backend.BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class AnalyticsComparisonIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void teamCompareKeepsEachTeamsHeroesAndDenominatorSeparate() {
        rolledBack(() -> {
            Fixture f = seed();
            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamA.toString())
                    .param("teamBId", f.teamB.toString())
                    .param("tournamentId", f.publicTournament.toString())
                    .header("Authorization", bearer(f.adminAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.scope.kind").value("ADMIN"))
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(3))
                    .andExpect(jsonPath("$.data.summary.sideA.unknownOutcomeGames").value(1))
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(3))
                    .andExpect(jsonPath("$.data.summary.status").value("INSUFFICIENT_DATA"))
                    .andExpect(jsonPath("$.data.teamAHeroes[*].teamId", everyItem(is(f.teamA.toString()))))
                    .andExpect(jsonPath("$.data.teamBHeroes[*].teamId", everyItem(is(f.teamB.toString()))))
                    .andExpect(jsonPath("$.data.teamAHeroes[*].teamGames", everyItem(is(3))))
                    .andExpect(jsonPath("$.data.teamBHeroes", hasSize(2)))
                    .andExpect(jsonPath("$.data.heroComparisons", hasSize(2)))
                    // Hero 1: A picked it in 3 of 3 games, B in 2 of 3. No merged A+B row of 5 games.
                    .andExpect(jsonPath("$.data.heroComparisons[?(@.heroId == '%s')].teamA.gamesPlayed"
                            .formatted(f.hero1)).value(3))
                    .andExpect(jsonPath("$.data.heroComparisons[?(@.heroId == '%s')].teamB.gamesPlayed"
                            .formatted(f.hero1)).value(2))
                    .andExpect(jsonPath("$.data.heroComparisons[?(@.heroId == '%s')].teamA.pickRate"
                            .formatted(f.hero1)).value(100.0))
                    .andExpect(jsonPath("$.data.heroComparisons[?(@.heroId == '%s')].teamB.pickRate"
                            .formatted(f.hero1)).value(66.67))
                    .andExpect(jsonPath("$.data.heroComparisons[?(@.heroId == '%s')].sufficientSample"
                            .formatted(f.hero1)).value(false))
                    .andExpect(jsonPath("$.data.teamAHeroes[*].gamesPlayed", not(hasItem(5))))
                    // Head-to-head only: g4 has no team B row.
                    .andExpect(jsonPath("$.data.recentMatches", hasSize(3)));
        });
    }

    @Test
    void teamCompareAppliesTheSameHeroAndTimeFiltersToBothTeams() {
        rolledBack(() -> {
            Fixture f = seed();
            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamA.toString())
                    .param("teamBId", f.teamB.toString())
                    .param("heroId", f.hero1.toString())
                    .header("Authorization", bearer(f.adminAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(4)) // g1-g3 and the private g5
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(2))
                    .andExpect(jsonPath("$.data.teamAHeroes[0].teamGames").value(4))
                    .andExpect(jsonPath("$.data.teamBHeroes[0].teamGames").value(2));

            // From 35 hours ago: only g3 (and the undecided g4) for both teams in the public tournament.
            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamA.toString())
                    .param("teamBId", f.teamB.toString())
                    .param("tournamentId", f.publicTournament.toString())
                    .param("from", Instant.now().minus(35, ChronoUnit.HOURS).toString())
                    .header("Authorization", bearer(f.adminAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(1))
                    .andExpect(jsonPath("$.data.summary.sideA.unknownOutcomeGames").value(1))
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(1))
                    .andExpect(jsonPath("$.data.filters.from").exists());
        });
    }

    @Test
    void teamCompareWithoutSharedGamesIsNotComparable() {
        rolledBack(() -> {
            Fixture f = seed();
            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamA.toString())
                    .param("teamBId", f.teamB.toString())
                    .param("tournamentId", f.privateTournament.toString())
                    .header("Authorization", bearer(f.adminAuth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.status").value("NOT_COMPARABLE"))
                    .andExpect(jsonPath("$.data.summary.sideB.state").value("EMPTY"))
                    .andExpect(jsonPath("$.data.teamBHeroes", hasSize(0)))
                    .andExpect(jsonPath("$.data.heroComparisons", hasSize(0)))
                    .andExpect(jsonPath("$.data.delta").doesNotExist());
        });
    }

    @Test
    void teamMemberGetsOnlyPublicGamesAndOutsidersAreDenied() {
        rolledBack(() -> {
            Fixture f = seed();
            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamA.toString())
                    .param("teamBId", f.teamB.toString())
                    .header("Authorization", bearer(f.player1Auth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.scope.kind").value("PUBLIC"))
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(3)); // private g5 left out

            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamA.toString())
                    .param("teamBId", f.teamB.toString())
                    .header("Authorization", bearer(f.outsiderAuth)))
                    .andExpect(status().isForbidden());

            perform(get("/api/analytics/compare/teams")
                    .param("teamAId", f.teamA.toString())
                    .param("teamBId", f.teamB.toString())
                    .param("profileId", f.player1.toString())
                    .header("Authorization", bearer(f.adminAuth)))
                    .andExpect(status().isBadRequest());
        });
    }

    @Test
    void teammateCompareSeesOnlyGamesForTheSharedTeam() {
        rolledBack(() -> {
            Fixture f = seed();
            perform(get("/api/analytics/compare/players")
                    .param("profileAId", f.player1.toString())
                    .param("profileBId", f.player2.toString())
                    .header("Authorization", bearer(f.player1Auth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.scope.kind").value("SHARED_TEAM"))
                    .andExpect(jsonPath("$.data.summary.scope.teamId").value(f.teamA.toString()))
                    // Player 2: g1-g3 and g5 for team A. The game for team C and the standalone import stay out.
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(4))
                    .andExpect(jsonPath("$.data.headlineComparison.profileB.gamesPlayed").value(4))
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(4))
                    .andExpect(jsonPath("$.data.summary.sideA.unknownOutcomeGames").value(1))
                    .andExpect(jsonPath("$.data.summary.status").value("INSUFFICIENT_DATA"))
                    .andExpect(jsonPath("$.data.profileBHeroDetails[*].heroId", everyItem(is(f.hero2.toString()))))
                    .andExpect(jsonPath("$.data.sharedHeroes").doesNotExist());
        });
    }

    @Test
    void playerCompareAuthorization() {
        rolledBack(() -> {
            Fixture f = seed();
            // Self against a non-teammate: public games only, so the private g5 is left out.
            perform(get("/api/analytics/compare/players")
                    .param("profileAId", f.player1.toString())
                    .param("profileBId", f.player3.toString())
                    .header("Authorization", bearer(f.player1Auth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.scope.kind").value("PUBLIC"))
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(3))
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(3));

            // Two other players who are not the actor's teammates: allowed, over public games only.
            perform(get("/api/analytics/compare/players")
                    .param("profileAId", f.player1.toString())
                    .param("profileBId", f.player2.toString())
                    .header("Authorization", bearer(f.player3Auth)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.summary.scope.kind").value("PUBLIC"))
                    .andExpect(jsonPath("$.data.summary.sideA.eligibleGames").value(3))
                    .andExpect(jsonPath("$.data.summary.sideB.eligibleGames").value(3));

            perform(get("/api/analytics/compare/players")
                    .param("profileAId", f.player1.toString())
                    .param("profileBId", f.player2.toString()))
                    .andExpect(status().isUnauthorized());
        });
    }

    private Fixture seed() {
        String suffix = uniqueSuffix();
        UUID adminAuth = UUID.randomUUID();
        upsertProfile(adminAuth, "admin");
        UUID player1Auth = UUID.randomUUID();
        UUID player1 = upsertProfile(player1Auth, "player");
        UUID player2 = upsertProfile(UUID.randomUUID(), "player");
        UUID player3Auth = UUID.randomUUID();
        UUID player3 = upsertProfile(player3Auth, "player");
        UUID outsiderAuth = UUID.randomUUID();
        upsertProfile(outsiderAuth, "player");

        UUID teamA = insertTeam("Compare A " + suffix, "compare-a-" + suffix);
        UUID teamB = insertTeam("Compare B " + suffix, "compare-b-" + suffix);
        UUID teamC = insertTeam("Compare C " + suffix, "compare-c-" + suffix);
        insertMember(teamA, player1);
        insertMember(teamA, player2);
        insertMember(teamB, player3);

        UUID hero1 = insertHero(suffix + "1");
        UUID hero2 = insertHero(suffix + "2");

        UUID publicTournament = insertTournament("compare-pub-" + suffix, true);
        UUID privateTournament = insertTournament("compare-priv-" + suffix, false);
        UUID publicMatch = insertMatch(publicTournament, teamA, teamB);
        UUID privateMatch = insertMatch(privateTournament, teamA, teamC);

        UUID g1 = insertGame(publicMatch, 1, teamA, teamB, teamA, 50);
        insertPlayer(g1, publicMatch, teamA, player1, hero1, true);
        insertPlayer(g1, publicMatch, teamA, player2, hero2, true);
        insertPlayer(g1, publicMatch, teamB, player3, hero1, false);
        UUID g2 = insertGame(publicMatch, 2, teamA, teamB, teamB, 40);
        insertPlayer(g2, publicMatch, teamA, player1, hero1, true);
        insertPlayer(g2, publicMatch, teamA, player2, hero2, true);
        insertPlayer(g2, publicMatch, teamB, player3, hero1, false);
        UUID g3 = insertGame(publicMatch, 3, teamA, teamB, teamA, 30);
        insertPlayer(g3, publicMatch, teamA, player1, hero1, true);
        insertPlayer(g3, publicMatch, teamA, player2, hero2, true);
        insertPlayer(g3, publicMatch, teamB, player3, hero2, false);
        UUID g4 = insertGame(publicMatch, 4, teamA, teamB, null, 20); // no winner: unknown outcome
        insertPlayer(g4, publicMatch, teamA, player1, hero1, true);

        UUID g5 = insertGame(privateMatch, 1, teamA, teamC, teamA, 10);
        insertPlayer(g5, privateMatch, teamA, player1, hero1, true);
        insertPlayer(g5, privateMatch, teamA, player2, hero2, true);
        UUID g6 = insertGame(privateMatch, 2, teamC, teamA, teamC, 5); // player 2 played this one for team C
        insertPlayer(g6, privateMatch, teamC, player2, hero1, true);

        UUID standalone = insertGame(null, 1, null, null, null, 3); // player 2's own import
        insertPlayer(standalone, null, null, player2, hero1, true);

        // Team metrics count only games with all ten player rows (#170).
        completeLineups(publicTournament);
        completeLineups(privateTournament);

        return new Fixture(adminAuth, player1Auth, player3Auth, outsiderAuth, player1, player2, player3,
                teamA, teamB, hero1, hero2, publicTournament, privateTournament);
    }

    private ResultActions perform(MockHttpServletRequestBuilder request) throws Exception {
        return mockMvc.perform(request);
    }

    /** Runs the body in a transaction that is always rolled back; the requests join it, so they see the seed. */
    private void rolledBack(ThrowingBody body) {
        inRolledBackTransaction(() -> {
            try {
                body.run();
            } catch (RuntimeException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return null;
        });
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run() throws Exception;
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class, name, slug);
    }

    private void insertMember(UUID teamId, UUID profileId) {
        jdbcTemplate.update("insert into public.team_members (team_id, profile_id) values (?, ?)", teamId, profileId);
    }

    private UUID insertHero(String suffix) {
        return jdbcTemplate.queryForObject(
                "insert into public.heroes (dota_hero_id, name, localized_name) values (?, ?, ?) returning id",
                UUID.class,
                ThreadLocalRandom.current().nextInt(100_000, 1_000_000_000),
                "npc_dota_hero_compare_" + suffix,
                "Compare Hero " + suffix);
    }

    private UUID insertTournament(String slug, boolean isPublic) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '3 days', ?, 8)
                returning id
                """,
                UUID.class,
                slug,
                slug,
                isPublic);
    }

    private UUID insertMatch(UUID tournamentId, UUID teamA, UUID teamB) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id)
                values (?, 'Final', 1, 'finished', 5, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamA,
                teamB);
    }

    private UUID insertGame(UUID matchId, int number, UUID radiant, UUID dire, UUID winner, int hoursAgo) {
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
                winner == null && matchId != null ? "scheduled" : "finished",
                Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L)),
                radiant,
                dire,
                winner,
                hoursAgo);
    }

    private void insertPlayer(UUID gameId, UUID matchId, UUID teamId, UUID profileId, UUID heroId, boolean radiant) {
        UUID importId = jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id, status)
                select ?, mg.id, mg.dota_match_id, 'ready' from public.match_games mg where mg.id = ?
                on conflict (dota_match_id) do update set status = excluded.status
                returning id
                """,
                UUID.class,
                matchId,
                gameId);
        int slot = jdbcTemplate.queryForObject(
                "select count(*)::integer from public.match_players where match_game_id = ?", Integer.class, gameId);
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                   is_winner, team_side, kills, deaths, assists, gold_per_min, xp_per_min)
                values (?, ?, ?, ?, ?, ?, ?, ?, true, ?, 5, 3, 7, 500, 600)
                """,
                importId,
                matchId,
                gameId,
                teamId,
                profileId,
                heroId,
                radiant ? slot : 128 + slot,
                radiant,
                radiant ? "RADIANT" : "DIRE");
    }

    private static String bearer(UUID authUserId) {
        try {
            return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    private record Fixture(
            UUID adminAuth,
            UUID player1Auth,
            UUID player3Auth,
            UUID outsiderAuth,
            UUID player1,
            UUID player2,
            UUID player3,
            UUID teamA,
            UUID teamB,
            UUID hero1,
            UUID hero2,
            UUID publicTournament,
            UUID privateTournament
    ) {
    }
}

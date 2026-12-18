package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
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

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The insight feeds (docs/reference/insights.md, 35. Implementiraj confidence-aware Insight Feed) on a real database: the personal
 * feed counts the player's standalone games, the team feed has the Team Analytics access rules and never sees a
 * standalone game, and the public feeds answer without a login and hide a tournament that is not public. Each test
 * runs in a rolled-back transaction that the requests join.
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
class InsightFeedIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    @Test
    void personalFeedCountsStandaloneGamesUnlessATournamentIsChosen() {
        rolledBack(() -> {
            Fixture fixture = seed(false);

            mockMvc.perform(get("/api/me/analytics/insights/v2").header("Authorization", bearer(fixture.memberAuth())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.ruleSet").value("insights-v2"))
                    .andExpect(jsonPath("$.data.confidenceMethod").value("confidence-v1"))
                    .andExpect(jsonPath("$.data.scope.type").value("PERSONAL"))
                    .andExpect(jsonPath("$.data.scope.access").value("self"))
                    .andExpect(jsonPath("$.data.scope.linkage").value("profile-linked"))
                    .andExpect(jsonPath("$.data.population.games").value(4))
                    .andExpect(jsonPath("$.data.population.standaloneGames").value(1))
                    .andExpect(jsonPath("$.data.notEvaluated[*].rule.id", hasItem("personal.recent-form")));
            mockMvc.perform(get("/api/me/analytics/insights/v2")
                            .param("tournamentId", fixture.tournament().toString())
                            .header("Authorization", bearer(fixture.memberAuth())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.filters.tournamentId").value(fixture.tournament().toString()))
                    .andExpect(jsonPath("$.data.population.games").value(3))
                    .andExpect(jsonPath("$.data.population.standaloneGames").value(0));
            mockMvc.perform(get("/api/me/analytics/insights/v2")).andExpect(status().isUnauthorized());
            mockMvc.perform(get("/api/me/analytics/insights/v2").header("Authorization", bearer(fixture.adminAuth())))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/me/analytics/history").header("Authorization", bearer(fixture.adminAuth())))
                    .andExpect(status().isForbidden());
        });
    }

    @Test
    void teamFeedHasTheTeamAnalyticsAccessRules() {
        rolledBack(() -> {
            Fixture fixture = seed(false);

            mockMvc.perform(get("/api/teams/{teamId}/insights", fixture.teamA())
                            .header("Authorization", bearer(fixture.memberAuth())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.type").value("TEAM"))
                    .andExpect(jsonPath("$.data.personalStats").doesNotExist())
                    .andExpect(jsonPath("$.data.ruleSet").value("insights-v1"))
                    .andExpect(jsonPath("$.data.scope.access").value("member"))
                    .andExpect(jsonPath("$.data.scope.linkage").value("application-linked"))
                    .andExpect(jsonPath("$.data.population.games").value(3))
                    .andExpect(jsonPath("$.data.population.standaloneGames").doesNotExist());
            mockMvc.perform(get("/api/teams/{teamId}/insights", fixture.teamA())
                            .header("Authorization", bearer(fixture.outsiderAuth())))
                    .andExpect(status().isForbidden());
            mockMvc.perform(get("/api/teams/{teamId}/insights", fixture.teamA())
                            .header("Authorization", bearer(fixture.adminAuth())))
                    .andExpect(status().isBadRequest());
            mockMvc.perform(get("/api/teams/{teamId}/insights", fixture.teamA())
                            .param("tournamentId", fixture.tournament().toString())
                            .header("Authorization", bearer(fixture.adminAuth())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.access").value("organizer"));
            mockMvc.perform(get("/api/teams/{teamId}/insights", fixture.teamA())).andExpect(status().isUnauthorized());
        });
    }

    @Test
    void publicFeedsAnswerWithoutALogin() {
        rolledBack(() -> {
            Fixture fixture = seed(true);

            mockMvc.perform(get("/api/public/tournaments/{tournamentId}/insights", fixture.tournament()))
                    .andExpect(status().isOk())
                    .andExpect(header().string("Cache-Control", containsString("max-age=60")))
                    .andExpect(jsonPath("$.data.scope.type").value("TOURNAMENT"))
                    .andExpect(jsonPath("$.data.scope.access").value("public"))
                    .andExpect(jsonPath("$.data.population.games").value(3))
                    .andExpect(jsonPath("$.data.notEvaluated[*].rule.id", hasItem("tournament.side-balance")));
            mockMvc.perform(get("/api/public/matches/{matchId}/insights", fixture.series()))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.scope.type").value("MATCH"))
                    .andExpect(jsonPath("$.data.scope.id").value(fixture.series().toString()))
                    .andExpect(jsonPath("$.data.population.games").value(3))
                    .andExpect(jsonPath("$.data.population.excludedGames").value(0));
        });
    }

    @Test
    void publicFeedsOfATournamentThatIsNotPublicAreNotFound() {
        rolledBack(() -> {
            Fixture fixture = seed(false);

            mockMvc.perform(get("/api/public/tournaments/{tournamentId}/insights", fixture.tournament()))
                    .andExpect(status().isNotFound());
            mockMvc.perform(get("/api/public/matches/{matchId}/insights", fixture.series()))
                    .andExpect(status().isNotFound());
        });
    }

    /**
     * Team A beats team B 2-1 in a best of three, three complete games; A's first player also has one standalone game.
     */
    private Fixture seed(boolean isPublic) {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        UUID memberAuth = UUID.randomUUID();
        UUID outsiderAuth = UUID.randomUUID();
        UUID adminAuth = UUID.randomUUID();
        UUID member = upsertProfile(memberAuth, "player");
        upsertProfile(outsiderAuth, "player");
        upsertProfile(adminAuth, "admin");
        List<UUID> aPlayers = new ArrayList<>(List.of(member));
        List<UUID> bPlayers = new ArrayList<>();
        for (int index = 0; index < 5; index++) {
            if (index > 0) {
                aPlayers.add(upsertProfile(UUID.randomUUID(), "player"));
            }
            bPlayers.add(upsertProfile(UUID.randomUUID(), "player"));
        }
        List<UUID> heroes = heroIds(10);
        UUID teamA = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class,
                "Insight A " + suffix, "insight-a-" + suffix);
        UUID teamB = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class,
                "Insight B " + suffix, "insight-b-" + suffix);
        jdbcTemplate.update(
                "insert into public.team_members (team_id, profile_id, is_active, joined_at) values (?, ?, true, now())",
                teamA, member);
        UUID tournament = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '3 days', ?, 8)
                returning id
                """,
                UUID.class, "insight-" + suffix, "Insight Cup " + suffix, isPublic);
        UUID series = jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id, winner_team_id,
                   score_a, score_b)
                values (?, 'Final', 1, 'finished', 3, ?, ?, ?, 2, 1)
                returning id
                """,
                UUID.class, tournament, teamA, teamB, teamA);
        UUID[] winners = {teamA, teamB, teamA};
        for (int number = 1; number <= 3; number++) {
            UUID winner = winners[number - 1];
            UUID game = jdbcTemplate.queryForObject(
                    """
                    insert into public.match_games
                      (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                       duration_seconds, started_at)
                    values (?, ?, 'finished', ?, ?, ?, ?, 2000, now() - make_interval(hours => ?))
                    returning id
                    """,
                    UUID.class, series, number, randomDotaMatchId(), teamA, teamB, winner, 10 - number);
            UUID importId = insertImport(series, game);
            for (int slot = 0; slot < 10; slot++) {
                boolean radiant = slot < 5;
                jdbcTemplate.update(
                        """
                        insert into public.match_players
                          (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot,
                           is_radiant, is_winner, kills, deaths, assists, gold_per_min, xp_per_min)
                        values (?, ?, ?, ?, ?, ?, ?, ?, ?, 5, 3, 7, 500, 450)
                        """,
                        importId, series, game, radiant ? teamA : teamB,
                        radiant ? aPlayers.get(slot) : bPlayers.get(slot - 5), heroes.get(slot),
                        radiant ? slot : 128 + slot - 5, radiant, (radiant ? teamA : teamB).equals(winner));
            }
        }

        // A standalone game of the member: personal only.
        UUID standalone = jdbcTemplate.queryForObject(
                """
                insert into public.match_games (game_number, status, dota_match_id, duration_seconds, started_at)
                values (1, 'finished', ?, 2000, now() - interval '1 hour')
                returning id
                """,
                UUID.class, randomDotaMatchId());
        UUID standaloneImport = insertImport(null, standalone);
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant, is_winner,
                   kills, deaths, assists)
                values (?, ?, ?, ?, ?, 0, true, true, 9, 1, 9)
                """,
                standaloneImport, standalone, teamA, member, heroes.get(0));

        return new Fixture(memberAuth, outsiderAuth, adminAuth, teamA, tournament, series);
    }

    private UUID insertImport(UUID series, UUID game) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id, status)
                select ?, mg.id, mg.dota_match_id, 'ready' from public.match_games mg where mg.id = ?
                returning id
                """,
                UUID.class, series, game);
    }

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

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run() throws Exception;
    }

    private record Fixture(UUID memberAuth, UUID outsiderAuth, UUID adminAuth, UUID teamA, UUID tournament,
            UUID series) {
    }
}

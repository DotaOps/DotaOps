package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The personal snapshot and recent form (#163, #164) on a real database: application-linked and standalone games in
 * one population, unknown outcomes and cancelled games left out, and only the actor's own data.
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
class PersonalAnalyticsIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    private UUID authUserId;
    private UUID profileId;
    private UUID tournamentId;

    @BeforeEach
    void seed() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        authUserId = UUID.randomUUID();
        profileId = upsertProfile(authUserId, "player");
        UUID otherProfile = upsertProfile(UUID.randomUUID(), "player");
        UUID teamA = insertTeam("Personal A " + suffix, "personal-a-" + suffix);
        UUID teamB = insertTeam("Personal B " + suffix, "personal-b-" + suffix);
        tournamentId = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '1 day', false, 8)
                returning id
                """,
                UUID.class,
                "personal-" + suffix,
                "Personal Cup " + suffix);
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

        // Game 1: won by the actor's team. Game 2: no winner yet. Game 3: cancelled.
        UUID won = insertGame(matchId, 1, "finished", teamA, teamB, teamA, 3);
        insertPlayer(won, matchId, teamA, profileId, true, true);
        insertPlayer(won, matchId, teamB, otherProfile, false, false);
        UUID undecided = insertGame(matchId, 2, "scheduled", teamA, teamB, null, 2);
        insertPlayer(undecided, matchId, teamA, profileId, true, true);
        UUID cancelled = insertGame(matchId, 3, "cancelled", teamA, teamB, teamA, 1);
        insertPlayer(cancelled, matchId, teamA, profileId, true, true);

        // A standalone game ("Import my recent matches"): no match, no team, lost on Dire.
        UUID standalone = insertGame(null, 1, "finished", null, null, null, 1);
        insertPlayer(standalone, null, null, profileId, false, false);

        // A queued import of the actor's that has no game yet.
        jdbcTemplate.update(
                "insert into public.match_imports (dota_match_id, requested_by) values (?, ?)",
                randomDotaMatchId(),
                profileId);
    }

    @Test
    void snapshotCountsLinkedAndStandaloneGamesInOnePopulation() throws Exception {
        mockMvc.perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(authUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.minimumSample").value(5))
                .andExpect(jsonPath("$.data.coverage.eligibleGames").value(2))
                .andExpect(jsonPath("$.data.coverage.applicationLinkedGames").value(1))
                .andExpect(jsonPath("$.data.coverage.standaloneGames").value(1))
                .andExpect(jsonPath("$.data.coverage.excluded.unknownOutcome").value(1))
                .andExpect(jsonPath("$.data.coverage.excluded.missingPlayedAt").value(0))
                .andExpect(jsonPath("$.data.coverage.imports.pending").value(1))
                .andExpect(jsonPath("$.data.summary.games").value(2))
                .andExpect(jsonPath("$.data.summary.wins").value(1))
                .andExpect(jsonPath("$.data.summary.losses").value(1))
                .andExpect(jsonPath("$.data.summary.winRate").value(50.0))
                .andExpect(jsonPath("$.data.summary.avgGpm").isEmpty())
                .andExpect(jsonPath("$.data.recentMatches.length()").value(2))
                .andExpect(jsonPath("$.data.recentMatches[0].context").value("standalone"))
                .andExpect(jsonPath("$.data.recentMatches[0].side").value("DIRE"))
                .andExpect(jsonPath("$.data.recentMatches[0].won").value(false))
                .andExpect(jsonPath("$.data.recentMatches[1].context").value("application"))
                .andExpect(jsonPath("$.data.recentMatches[1].tournamentName").exists());
    }

    @Test
    void tournamentFilterLeavesStandaloneGamesOut() throws Exception {
        mockMvc.perform(get("/api/me/analytics/snapshot")
                        .param("tournament_id", tournamentId.toString())
                        .header("Authorization", bearer(authUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.filters.tournamentId").value(tournamentId.toString()))
                .andExpect(jsonPath("$.data.coverage.eligibleGames").value(1))
                .andExpect(jsonPath("$.data.coverage.standaloneGames").value(0));
    }

    @Test
    void formSplitsTheSamePopulation() throws Exception {
        mockMvc.perform(get("/api/me/analytics/form").header("Authorization", bearer(authUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalGames").value(2))
                .andExpect(jsonPath("$.data.windows.length()").value(3))
                .andExpect(jsonPath("$.data.windows[0].current.results[0]").value("L"))
                .andExpect(jsonPath("$.data.windows[0].current.results[1]").value("W"))
                .andExpect(jsonPath("$.data.windows[0].complete").value(false))
                .andExpect(jsonPath("$.data.splits.side[0].key").value("RADIANT"))
                .andExpect(jsonPath("$.data.splits.side[0].games").value(1))
                .andExpect(jsonPath("$.data.splits.side[1].games").value(1))
                .andExpect(jsonPath("$.data.splits.context[0].key").value("application"))
                .andExpect(jsonPath("$.data.splits.context[0].games").value(1))
                .andExpect(jsonPath("$.data.splits.context[1].games").value(1))
                .andExpect(jsonPath("$.data.splits.context[1].insufficient").value(true));
    }

    @Test
    void onlyThePlayerThemselvesCanReadIt() throws Exception {
        mockMvc.perform(get("/api/me/analytics/snapshot")
                        .param("profileId", UUID.randomUUID().toString())
                        .header("Authorization", bearer(authUserId)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/me/analytics/form")
                        .param("profile_id", profileId.toString())
                        .header("Authorization", bearer(authUserId)))
                .andExpect(status().isOk());

        UUID organizer = UUID.randomUUID();
        upsertProfile(organizer, "organizer");
        mockMvc.perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(organizer)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/me/analytics/form")).andExpect(status().isUnauthorized());
    }

    @Test
    void anotherPlayerSeesNoneOfIt() throws Exception {
        UUID stranger = UUID.randomUUID();
        upsertProfile(stranger, "player");

        mockMvc.perform(get("/api/me/analytics/snapshot").header("Authorization", bearer(stranger)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("EMPTY"))
                .andExpect(jsonPath("$.data.coverage.imports.pending").value(0));
    }

    @Test
    void emptyTimeRangeIsABadRequest() throws Exception {
        String now = Instant.now().toString();
        mockMvc.perform(get("/api/me/analytics/form")
                        .param("from", now)
                        .param("to", now)
                        .header("Authorization", bearer(authUserId)))
                .andExpect(status().isBadRequest());
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class, name, slug);
    }

    /** A game played {@code hoursAgo} hours ago, with its import (a trigger requires the same Dota match id). */
    private UUID insertGame(UUID matchId, int number, String status, UUID radiant, UUID dire, UUID winner, int hoursAgo) {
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
                status,
                randomDotaMatchId(),
                radiant,
                dire,
                winner,
                hoursAgo);
    }

    private void insertPlayer(UUID gameId, UUID matchId, UUID teamId, UUID playerId, boolean radiant, boolean isWinner) {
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
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_id, match_game_id, team_id, profile_id, player_slot, is_radiant, is_winner,
                   team_side, kills, deaths, assists)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, 4, 2, 6)
                """,
                importId,
                matchId,
                gameId,
                teamId,
                playerId,
                radiant ? 0 : 128,
                radiant,
                isWinner,
                radiant ? "RADIANT" : "DIRE");
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}

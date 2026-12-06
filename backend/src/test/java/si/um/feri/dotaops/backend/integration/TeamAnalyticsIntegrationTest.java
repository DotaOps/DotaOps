package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.List;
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

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Team Analytics V1 (#169) on a real database. A player who moved from team T to team U keeps their T games in T's
 * history and does not bring them to U; standalone games never count; members read only their own team, admins a team
 * inside one tournament, and organizers nothing, not even in a tournament they manage (6 December 2026).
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
class TeamAnalyticsIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    private UUID memberAuth;
    private UUID movedAuth;
    private UUID outsiderAuth;
    private UUID organizerAuth;
    private UUID adminAuth;
    private UUID member;
    private UUID moved;
    private UUID teamT;
    private UUID teamU;
    private UUID heroOne;
    private UUID heroTwo;
    private UUID unusedHero;
    private UUID firstTournament;
    private UUID secondTournament;

    @BeforeEach
    void seed() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        memberAuth = UUID.randomUUID();
        movedAuth = UUID.randomUUID();
        outsiderAuth = UUID.randomUUID();
        organizerAuth = UUID.randomUUID();
        adminAuth = UUID.randomUUID();
        member = upsertProfile(memberAuth, "player");
        moved = upsertProfile(movedAuth, "player");
        upsertProfile(outsiderAuth, "player");
        UUID organizer = upsertProfile(organizerAuth, "organizer");
        upsertProfile(adminAuth, "admin");
        UUID opponentPlayer = upsertProfile(UUID.randomUUID(), "player");
        List<UUID> heroes = jdbcTemplate.queryForList(
                "select id from public.heroes order by dota_hero_id limit 3", UUID.class);
        heroOne = heroes.get(0);
        heroTwo = heroes.get(1);
        unusedHero = heroes.get(2);

        teamT = insertTeam("Team T " + suffix, "team-t-" + suffix);
        teamU = insertTeam("Team U " + suffix, "team-u-" + suffix);
        UUID teamO = insertTeam("Team O " + suffix, "team-o-" + suffix);
        // The member is on T now. The moved player left T for U after the first tournament.
        insertMembership(teamT, member, true);
        insertMembership(teamT, moved, false);
        insertMembership(teamU, moved, true);

        firstTournament = insertTournament("team-first-" + suffix, "First Cup " + suffix);
        secondTournament = insertTournament("team-second-" + suffix, "Second Cup " + suffix);
        jdbcTemplate.update(
                "insert into public.tournament_staff (tournament_id, profile_id, staff_role) values (?, ?, 'organizer')",
                firstTournament,
                organizer);

        // First tournament: T beats O 2-1. Games 30, 20 and 10 hours ago.
        UUID final1 = insertMatch(firstTournament, teamT, teamO, teamT, 2, 1);
        int[] hoursAgo = {30, 20, 10};
        UUID[] winners = {teamT, teamO, teamT};
        for (int index = 0; index < 3; index++) {
            UUID game = insertGame(final1, index + 1, teamT, teamO, winners[index], hoursAgo[index]);
            UUID importId = insertImport(final1, game);
            insertPlayer(importId, final1, game, teamT, member, heroOne, 0, winners[index] == teamT);
            insertPlayer(importId, final1, game, teamT, moved, heroTwo, 1, winners[index] == teamT);
            insertPlayer(importId, final1, game, teamO, opponentPlayer, unusedHero, 128, winners[index] == teamO);
        }

        // Second tournament: the moved player now plays for U and loses to O.
        UUID final2 = insertMatch(secondTournament, teamU, teamO, teamO, 0, 1);
        UUID game = insertGame(final2, 1, teamU, teamO, teamO, 5);
        UUID importId = insertImport(final2, game);
        insertPlayer(importId, final2, game, teamU, moved, heroTwo, 0, false);
        insertPlayer(importId, final2, game, teamO, opponentPlayer, unusedHero, 128, true);

        // A standalone game whose player row carries T's id: never a team fact.
        UUID standalone = insertGame(null, 1, null, null, null, 2);
        UUID standaloneImport = insertImport(null, standalone);
        insertPlayer(standaloneImport, null, standalone, teamT, member, heroOne, 0, true);

        // Team metrics count only games with all ten player rows (#170).
        completeLineups(firstTournament);
        completeLineups(secondTournament);
    }

    @Test
    void memberSeesTheTeamsHistoryWithFormerPlayersAndWithoutStandaloneGames() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT).header("Authorization", bearer(memberAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope.access").value("member"))
                .andExpect(jsonPath("$.data.state").value("INSUFFICIENT_DATA"))
                .andExpect(jsonPath("$.data.summary.games").value(3))
                .andExpect(jsonPath("$.data.summary.wins").value(2))
                .andExpect(jsonPath("$.data.summary.losses").value(1))
                .andExpect(jsonPath("$.data.summary.seriesPlayed").value(1))
                .andExpect(jsonPath("$.data.summary.seriesWon").value(1))
                .andExpect(jsonPath("$.data.form.results[0]").value("W"))
                .andExpect(jsonPath("$.data.form.results[1]").value("L"))
                .andExpect(jsonPath("$.data.series[0].result").value("WON"))
                .andExpect(jsonPath("$.data.series[0].scoreFor").value(2))
                .andExpect(jsonPath("$.data.series[0].scoreAgainst").value(1))
                .andExpect(jsonPath("$.data.series[0].opponentName").value(org.hamcrest.Matchers.startsWith("Team O")))
                .andExpect(jsonPath("$.data.players.length()").value(2))
                .andExpect(jsonPath("$.data.players[?(@.profileId == '" + moved + "')].currentMember").value(false))
                .andExpect(jsonPath("$.data.players[?(@.profileId == '" + moved + "')].games").value(3))
                .andExpect(jsonPath("$.data.players[?(@.profileId == '" + member + "')].currentMember").value(true))
                .andExpect(jsonPath("$.data.heroPool[*].games", containsInAnyOrder(3, 3)))
                .andExpect(jsonPath("$.data.tournaments.length()").value(1))
                .andExpect(jsonPath("$.data.tournaments[0].tournamentId").value(firstTournament.toString()));
    }

    @Test
    void aMovedPlayerSeesOnlyTheirNewTeamAndBringsNoHistoryToIt() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT).header("Authorization", bearer(movedAuth)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamU).header("Authorization", bearer(movedAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.games").value(1))
                .andExpect(jsonPath("$.data.summary.losses").value(1))
                .andExpect(jsonPath("$.data.players.length()").value(1))
                .andExpect(jsonPath("$.data.players[0].games").value(1))
                .andExpect(jsonPath("$.data.series[0].result").value("LOST"));
    }

    @Test
    void organizerIsRefusedEvenInsideATournamentTheyManage() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT)
                        .param("tournamentId", firstTournament.toString())
                        .header("Authorization", bearer(organizerAuth)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teamT)
                        .param("tournamentId", firstTournament.toString())
                        .header("Authorization", bearer(organizerAuth)))
                .andExpect(status().isForbidden());
    }

    @Test
    void adminSeesATeamOnlyInsideOneTournament() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT)
                        .param("tournamentId", firstTournament.toString())
                        .header("Authorization", bearer(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope.access").value("organizer"))
                .andExpect(jsonPath("$.data.scope.tournamentId").value(firstTournament.toString()))
                .andExpect(jsonPath("$.data.summary.games").value(3));
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT).header("Authorization", bearer(adminAuth)))
                .andExpect(status().isBadRequest());
    }

    @Test
    void outsidersAndSignedOutVisitorsAreRefused() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT).header("Authorization", bearer(outsiderAuth)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT)).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/teams/{teamId}/analytics", UUID.randomUUID())
                        .header("Authorization", bearer(memberAuth)))
                .andExpect(status().isNotFound());
    }

    @Test
    void heroAndTimeFiltersNarrowTheGamesAndReturnTheirScope() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT)
                        .param("heroId", heroOne.toString())
                        .header("Authorization", bearer(memberAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope.heroId").value(heroOne.toString()))
                .andExpect(jsonPath("$.data.summary.games").value(3));
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT)
                        .param("hero_id", unusedHero.toString())
                        .header("Authorization", bearer(memberAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("EMPTY"))
                .andExpect(jsonPath("$.data.summary.winRate").isEmpty())
                .andExpect(jsonPath("$.data.players.length()").value(0));
        mockMvc.perform(get("/api/teams/{teamId}/analytics", teamT)
                        .param("from", Instant.now().minusSeconds(25 * 3600).toString())
                        .header("Authorization", bearer(memberAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.summary.games").value(2))
                .andExpect(jsonPath("$.data.summary.wins").value(1));
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class, name, slug);
    }

    private void insertMembership(UUID teamId, UUID profileId, boolean active) {
        jdbcTemplate.update(
                """
                insert into public.team_members (team_id, profile_id, is_active, joined_at, left_at)
                values (?, ?, ?, now() - interval '60 days', case when ? then null else now() - interval '1 day' end)
                """,
                teamId,
                profileId,
                active,
                active);
    }

    private UUID insertTournament(String slug, String title) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '3 days', false, 8)
                returning id
                """,
                UUID.class,
                slug,
                title);
    }

    private UUID insertMatch(UUID tournamentId, UUID teamA, UUID teamB, UUID winner, int scoreA, int scoreB) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id, winner_team_id,
                   score_a, score_b)
                values (?, 'Final', 1, 'finished', 3, ?, ?, ?, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamA,
                teamB,
                winner,
                scoreA,
                scoreB);
    }

    private UUID insertGame(UUID matchId, int number, UUID radiant, UUID dire, UUID winner, int hoursAgo) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, ?, 'finished', ?, ?, ?, ?, 2000, now() - make_interval(hours => ?))
                returning id
                """,
                UUID.class,
                matchId,
                number,
                randomDotaMatchId(),
                radiant,
                dire,
                winner,
                hoursAgo);
    }

    private UUID insertImport(UUID matchId, UUID gameId) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_imports (match_id, match_game_id, dota_match_id, status)
                select ?, mg.id, mg.dota_match_id, 'ready' from public.match_games mg where mg.id = ?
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
            UUID heroId,
            int slot,
            boolean winner
    ) {
        jdbcTemplate.update(
                """
                insert into public.match_players
                  (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot, is_radiant,
                   is_winner, kills, deaths, assists, gold_per_min, xp_per_min)
                values (?, ?, ?, ?, ?, ?, ?, ?, ?, 5, 3, 9, 500, 600)
                """,
                importId,
                matchId,
                gameId,
                teamId,
                profileId,
                heroId,
                slot,
                slot < 128,
                winner);
    }

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}

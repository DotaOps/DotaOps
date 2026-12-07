package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.ArrayList;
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

import static org.hamcrest.Matchers.everyItem;
import static org.hamcrest.Matchers.in;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Benchmarks (#165) on a real database. Eight teams of five play a round robin of 20 complete games in one private
 * tournament; team {@code i}'s players have GPM {@code 400 + 10i} (teams 6 and 7 tie at 460) and {@code i} deaths per
 * game. A game with nine players carries an outlier that must never reach the cohort.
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
class BenchmarkIntegrationTest extends PostgresIntegrationTestSupport {

    private static final int TEAMS = 8;

    @Autowired
    private MockMvc mockMvc;

    private final List<UUID> teams = new ArrayList<>();
    private final List<List<UUID>> rosters = new ArrayList<>();
    private UUID tournament;
    private UUID memberAuth;
    private UUID outsiderAuth;
    private UUID organizerAuth;
    private UUID adminAuth;
    private UUID soloAuth;
    private List<UUID> heroes;

    @BeforeEach
    void seed() {
        String suffix = Long.toString(ThreadLocalRandom.current().nextLong(1_000_000L, 9_999_999L));
        heroes = heroIds(10);
        organizerAuth = UUID.randomUUID();
        adminAuth = UUID.randomUUID();
        outsiderAuth = UUID.randomUUID();
        soloAuth = UUID.randomUUID();
        UUID organizer = upsertProfile(organizerAuth, "organizer");
        upsertProfile(adminAuth, "admin");
        upsertProfile(outsiderAuth, "player");

        tournament = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (slug, title, status, format, starts_at, is_public, max_teams)
                values (?, ?, 'finished', 'single_elimination', now() - interval '3 days', false, 8)
                returning id
                """,
                UUID.class,
                "bench-" + suffix,
                "Bench Cup " + suffix);
        jdbcTemplate.update(
                "insert into public.tournament_staff (tournament_id, profile_id, staff_role) values (?, ?, 'organizer')",
                tournament,
                organizer);

        for (int team = 0; team < TEAMS; team++) {
            UUID teamId = jdbcTemplate.queryForObject(
                    "insert into public.teams (name, slug) values (?, ?) returning id",
                    UUID.class,
                    "Bench " + team + " " + suffix,
                    "bench-" + team + "-" + suffix);
            teams.add(teamId);
            List<UUID> roster = new ArrayList<>();
            for (int position = 1; position <= 5; position++) {
                UUID auth = UUID.randomUUID();
                if (team == 7 && position == 2) {
                    memberAuth = auth;
                }
                UUID profile = upsertProfile(auth, "player");
                roster.add(profile);
                jdbcTemplate.update(
                        "insert into public.team_members (team_id, profile_id, is_active) values (?, ?, true)",
                        teamId,
                        profile);
            }
            rosters.add(roster);
        }

        // Five rounds; every team plays once per round, so every player has five complete games.
        int hoursAgo = 100;
        for (int round = 0; round < 5; round++) {
            for (int pair = 0; pair < 4; pair++) {
                int teamA = 2 * pair;
                int teamB = (2 * pair + 1 + 2 * round) % TEAMS;
                UUID game = insertGame(teamA, teamB, hoursAgo--);
                insertSide(game, teamA, true, 400 + 10 * Math.min(teamA, 6));
                insertSide(game, teamB, false, 400 + 10 * Math.min(teamB, 6));
            }
        }
        // Nine players: not a complete game, so team 0's 9999 GPM never counts.
        UUID partial = insertGame(0, 1, 1);
        insertSide(partial, 0, true, 9999);
        insertSide(partial, 1, false, 400);
        jdbcTemplate.update("delete from public.match_players where id = (select id from public.match_players"
                + " where match_game_id = ? and team_id = ? limit 1)", partial, teams.get(1));
    }

    @Test
    void adminSeesTheTeamRankedAgainstTheSamePositionWithMidRankTies() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teams.get(0))
                        .param("tournamentId", tournament.toString())
                        .header("Authorization", bearer(adminAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope.access").value("organizer"))
                .andExpect(jsonPath("$.data.minimumCohort").value(8))
                .andExpect(jsonPath("$.data.players.length()").value(5))
                .andExpect(jsonPath("$.data.players[*].profileId", everyItem(in(ids(0)))))
                .andExpect(jsonPath("$.data.players[1].position").value(2))
                .andExpect(jsonPath("$.data.players[1].games").value(5))
                .andExpect(jsonPath("$.data.players[1].metrics[0].key").value("gold_per_min"))
                .andExpect(jsonPath("$.data.players[1].metrics[0].value").value(400.0))
                .andExpect(jsonPath("$.data.players[1].metrics[0].cohortSize").value(8))
                .andExpect(jsonPath("$.data.players[1].metrics[0].cohortMedian").value(435.0))
                .andExpect(jsonPath("$.data.players[1].metrics[0].percentile").value(6))
                .andExpect(jsonPath("$.data.players[1].metrics[3].key").value("deaths_per_min"))
                .andExpect(jsonPath("$.data.players[1].metrics[3].higherIsBetter").value(false))
                .andExpect(jsonPath("$.data.players[1].metrics[3].percentile").value(94))
                .andExpect(jsonPath("$.data.players[1].metrics[8].key").value("lane_efficiency_pct"))
                .andExpect(jsonPath("$.data.players[1].metrics[8].value").isEmpty())
                .andExpect(jsonPath("$.data.players[1].metrics[8].percentile").isEmpty())
                .andExpect(jsonPath("$.data.players[1].metrics[8].state").value("INSUFFICIENT_DATA"));
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teams.get(0)).header("Authorization", bearer(adminAuth)))
                .andExpect(status().isBadRequest());
        // Organizers get no analytics (6 December 2026), not even for a tournament they manage.
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teams.get(0))
                        .param("tournamentId", tournament.toString())
                        .header("Authorization", bearer(organizerAuth)))
                .andExpect(status().isForbidden());
    }

    @Test
    void memberSeesTheirTeamWithTiesSplitAndNothingAboutOtherPlayers() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teams.get(7))
                        .param("tournament_id", tournament.toString())
                        .header("Authorization", bearer(memberAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope.access").value("member"))
                .andExpect(jsonPath("$.data.players.length()").value(5))
                .andExpect(jsonPath("$.data.players[*].profileId", everyItem(in(ids(7)))))
                .andExpect(jsonPath("$.data.players[1].currentMember").value(true))
                // Teams 6 and 7 tie at 460: 6 below, 2 equal -> (6 + 1) / 8 -> 88.
                .andExpect(jsonPath("$.data.players[1].metrics[0].percentile").value(88))
                // Seven deaths per game is the most in the cohort -> (0 + 0.5) / 8 -> 6.
                .andExpect(jsonPath("$.data.players[1].metrics[3].percentile").value(6));
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teams.get(7)).header("Authorization", bearer(memberAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scope.tournamentId").isEmpty());
    }

    @Test
    void outsidersAndSignedOutVisitorsAreRefused() throws Exception {
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teams.get(7))
                        .param("tournamentId", tournament.toString())
                        .header("Authorization", bearer(outsiderAuth)))
                .andExpect(status().isForbidden());
        mockMvc.perform(get("/api/teams/{teamId}/benchmarks", teams.get(7))).andExpect(status().isUnauthorized());
    }

    @Test
    void personalBenchmarksTakeTheMedianOfTheOwnGamesAndArePlayerOnly() throws Exception {
        UUID solo = upsertProfile(soloAuth, "player");
        for (int index = 0; index < 7; index++) {
            UUID game = jdbcTemplate.queryForObject(
                    """
                    insert into public.match_games (game_number, status, dota_match_id, duration_seconds, started_at)
                    values (1, 'finished', ?, 2400, now() - make_interval(hours => ?))
                    returning id
                    """,
                    UUID.class,
                    randomDotaMatchId(),
                    10 + index);
            UUID importId = insertImport(null, game);
            // Six games with GPM percentiles 0.1 ... 0.6, one game without benchmarks.
            String benchmarks = index == 6 ? null
                    : "{\"gold_per_min\": {\"pct\": 0." + (index + 1) + ", \"raw\": " + (500 + index) + "}}";
            jdbcTemplate.update(
                    """
                    insert into public.match_players
                      (match_import_id, match_game_id, profile_id, hero_id, player_slot, is_radiant, is_winner,
                       kills, deaths, assists, gold_per_min, xp_per_min, benchmarks)
                    values (?, ?, ?, ?, 0, true, true, 5, 3, 9, 500, 600, coalesce(?::jsonb, '{}'::jsonb))
                    """,
                    importId,
                    game,
                    solo,
                    heroes.get(0),
                    benchmarks);
        }

        mockMvc.perform(get("/api/me/analytics/benchmarks").param("window", "10").header("Authorization", bearer(soloAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("OK"))
                .andExpect(jsonPath("$.data.gamesInWindow").value(6))
                .andExpect(jsonPath("$.data.gamesWithoutBenchmarks").value(1))
                .andExpect(jsonPath("$.data.metrics[0].key").value("gold_per_min"))
                .andExpect(jsonPath("$.data.metrics[0].games").value(6))
                .andExpect(jsonPath("$.data.metrics[0].percentile").value(35))
                .andExpect(jsonPath("$.data.metrics[0].medianValue").value(502.5))
                .andExpect(jsonPath("$.data.metrics[1].state").value("INSUFFICIENT_DATA"));
        mockMvc.perform(get("/api/me/analytics/benchmarks").param("tournamentId", tournament.toString())
                        .header("Authorization", bearer(soloAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("EMPTY"))
                .andExpect(jsonPath("$.data.gamesInWindow").value(0))
                .andExpect(jsonPath("$.data.gamesWithoutBenchmarks").value(0));
        mockMvc.perform(get("/api/me/analytics/benchmarks").param("from", "2020-01-01T00:00:00Z")
                        .param("to", "2020-01-02T00:00:00Z").header("Authorization", bearer(soloAuth)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.state").value("EMPTY"));
        mockMvc.perform(get("/api/me/analytics/benchmarks").param("window", "7").header("Authorization", bearer(soloAuth)))
                .andExpect(status().isBadRequest());
        mockMvc.perform(get("/api/me/analytics/benchmarks").header("Authorization", bearer(organizerAuth)))
                .andExpect(status().isForbidden());
    }

    private List<String> ids(int team) {
        return rosters.get(team).stream().map(UUID::toString).toList();
    }

    private UUID insertGame(int teamA, int teamB, int hoursAgo) {
        UUID match = jdbcTemplate.queryForObject(
                """
                insert into public.matches
                  (tournament_id, round_name, round_number, status, best_of, team_a_id, team_b_id, winner_team_id,
                   score_a, score_b)
                values (?, 'Groups', 1, 'finished', 1, ?, ?, ?, 1, 0)
                returning id
                """,
                UUID.class,
                tournament,
                teams.get(teamA),
                teams.get(teamB),
                teams.get(teamA));
        return jdbcTemplate.queryForObject(
                """
                insert into public.match_games
                  (match_id, game_number, status, dota_match_id, radiant_team_id, dire_team_id, winner_team_id,
                   duration_seconds, started_at)
                values (?, 1, 'finished', ?, ?, ?, ?, 3600, now() - make_interval(hours => ?))
                returning id
                """,
                UUID.class,
                match,
                randomDotaMatchId(),
                teams.get(teamA),
                teams.get(teamB),
                teams.get(teamA),
                hoursAgo);
    }

    /** Five player rows, positions 1–5, with team {@code team}'s GPM and {@code team} deaths each. */
    private void insertSide(UUID game, int team, boolean radiant, int gpm) {
        UUID match = jdbcTemplate.queryForObject("select match_id from public.match_games where id = ?", UUID.class, game);
        UUID importId = jdbcTemplate.queryForList(
                        "select id from public.match_imports where match_game_id = ?", UUID.class, game)
                .stream()
                .findFirst()
                .orElseGet(() -> insertImport(match, game));
        for (int position = 1; position <= 5; position++) {
            jdbcTemplate.update(
                    """
                    insert into public.match_players
                      (match_import_id, match_id, match_game_id, team_id, profile_id, hero_id, player_slot,
                       is_radiant, is_winner, kills, deaths, assists, gold_per_min, xp_per_min, position,
                       position_confidence)
                    values (?, ?, ?, ?, ?, ?, ?, ?, ?, 5, ?, 9, ?, 600, ?, 'high')
                    """,
                    importId,
                    match,
                    game,
                    teams.get(team),
                    rosters.get(team).get(position - 1),
                    heroes.get((radiant ? 0 : 5) + position - 1),
                    (radiant ? 0 : 128) + position - 1,
                    radiant,
                    radiant,
                    team,
                    gpm,
                    position);
        }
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

    private static String randomDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}

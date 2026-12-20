package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class TournamentBracketGenerationIntegrationTest extends PostgresIntegrationTestSupport {

    private static final UUID ORGANIZER_AUTH_USER_ID = UUID.fromString("bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbb2");

    @Autowired
    private MockMvc mockMvc;

    private UUID organizerProfileId;

    @BeforeEach
    void seedOrganizer() {
        organizerProfileId = upsertProfile(ORGANIZER_AUTH_USER_ID, "organizer");
    }

    @Test
    void organizerEndpointGeneratesSeededBracketAndIgnoresPendingRegistrations() throws Exception {
        String suffix = uniqueSuffix();
        String stageName = "Playoffs " + suffix;
        UUID tournamentId = insertTournament(suffix);
        UUID seedOneTeamId = insertTeam("Seed One " + suffix, "seed-one-" + suffix);
        UUID seedTwoTeamId = insertTeam("Seed Two " + suffix, "seed-two-" + suffix);
        UUID seedThreeTeamId = insertTeam("Seed Three " + suffix, "seed-three-" + suffix);
        UUID seedFourTeamId = insertTeam("Seed Four " + suffix, "seed-four-" + suffix);
        UUID pendingTeamId = insertTeam("Pending " + suffix, "pending-" + suffix);

        insertRegistration(tournamentId, seedOneTeamId, "approved", 1);
        insertRegistration(tournamentId, seedTwoTeamId, "approved", 2);
        insertRegistration(tournamentId, seedThreeTeamId, "approved", 3);
        insertRegistration(tournamentId, seedFourTeamId, "approved", 4);
        insertRegistration(tournamentId, pendingTeamId, "pending", 5);

        mockMvc.perform(post("/api/organizer/tournaments/" + tournamentId + "/bracket/generate")
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "stageName": "%s",
                                  "forceRegenerate": false
                                }
                                """.formatted(stageName)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.bracketSize").value(4))
                .andExpect(jsonPath("$.data.matches.length()").value(3));

        List<Map<String, Object>> slots = jdbcTemplate.queryForList(
                """
                select
                  m.round_number,
                  m.bracket_position,
                  m.round_name,
                  ms.slot::text as slot,
                  ms.source_type::text as source_type,
                  ms.team_id,
                  ms.seed_number,
                  ms.source_match_id
                from public.matches m
                join public.match_slots ms on ms.match_id = m.id
                where m.tournament_id = ?
                  and m.stage_name = ?
                order by m.round_number, m.bracket_position, ms.slot
                """,
                tournamentId,
                stageName);

        assertThat(slots).hasSize(6);
        assertSlot(slots.get(0), 1, 1, "Semifinal", "team_a", "seed", seedOneTeamId, 1, null);
        assertSlot(slots.get(1), 1, 1, "Semifinal", "team_b", "seed", seedFourTeamId, 4, null);
        assertSlot(slots.get(2), 1, 2, "Semifinal", "team_a", "seed", seedTwoTeamId, 2, null);
        assertSlot(slots.get(3), 1, 2, "Semifinal", "team_b", "seed", seedThreeTeamId, 3, null);
        assertThat(slots.get(4).get("source_type")).isEqualTo("winner");
        assertThat(slots.get(4).get("source_match_id")).isNotNull();
        assertThat(slots.get(5).get("source_type")).isEqualTo("winner");
        assertThat(slots.get(5).get("source_match_id")).isNotNull();

        List<UUID> assignedTeams = slots.stream()
                .map(row -> (UUID) row.get("team_id"))
                .filter(teamId -> teamId != null)
                .toList();
        assertThat(assignedTeams).doesNotContain(pendingTeamId);
    }

    @ParameterizedTest
    @CsvSource({"3,4,single_elimination", "5,8,single_elimination", "7,8,single_elimination", "5,8,best_of_three_playoff"})
    void oddTeamBracketsAdvanceByesAndPlayThroughTheFinal(int teams, int slots, String format) throws Exception {
        String suffix = uniqueSuffix();
        UUID tournament = insertTournament(suffix);
        prepareStart(tournament, format);
        List<UUID> order = new ArrayList<>();
        for (int seed = 1; seed <= teams; seed++) {
            UUID team = insertTeam("Seed " + seed + " " + suffix, "seed-" + seed + "-" + suffix);
            insertRegistration(tournament, team, "approved", seed);
            order.add(team);
        }
        String generate = "/api/organizer/tournaments/" + tournament + "/bracket/generate";
        mockMvc.perform(post(generate).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("teamOrder", List.of(order.getFirst(), order.getFirst())))))
                .andExpect(status().isConflict());
        for (boolean rebuild : new boolean[] {false, true}) {
            mockMvc.perform(post(generate).header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(json.writeValueAsString(Map.of("forceRegenerate", rebuild))))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.matches[0].teamAId").value(order.getFirst().toString()))
                    .andExpect(jsonPath("$.data.bracketSize").value(slots))
                    .andExpect(jsonPath("$.data.matches.length()").value(slots - 1));
            assertThat(jdbcTemplate.queryForObject("""
                    select count(*) from public.matches
                    where tournament_id = ? and round_number = 1 and status = 'finished' and winner_team_id is not null
                    """, Integer.class, tournament)).isEqualTo(slots - teams);
        }

        mockMvc.perform(get("/api/public/tournaments/" + tournament + "/bracket"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.bracketSize").value(slots));
        action(tournament, "start");
        List<UUID> playable = jdbcTemplate.queryForList("""
                select id from public.matches where tournament_id = ? and status <> 'finished'
                order by round_number, bracket_position
                """, UUID.class, tournament);
        assertThat(playable).hasSize(teams - 1);
        for (UUID id : playable) {
            var match = jdbcTemplate.queryForMap("select team_a_id, team_b_id from public.matches where id = ?", id);
            assertThat(match.get("team_a_id")).isNotNull().isNotEqualTo(match.get("team_b_id"));
            assertThat(match.get("team_b_id")).isNotNull();
            String path = "/api/organizer/matches/" + id;
            boolean isFinal = id.equals(playable.getLast());
            int bestOf = isFinal ? 3 : 1;
            mockMvc.perform(patch(path + "/format").header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"bestOf":%d}
                                    """.formatted(bestOf)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.bestOf").value(bestOf));
            mockMvc.perform(patch(path + "/result").header("Authorization", bearerToken())
                            .contentType(MediaType.APPLICATION_JSON)
                            .content("""
                                    {"scoreA":%d,"scoreB":0,"winnerTeamId":"%s"}
                                    """.formatted(isFinal ? 2 : 1, match.get("team_a_id"))))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("finished"));
        }
        mockMvc.perform(post(generate).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"forceRegenerate":true}
                                """))
                .andExpect(status().isConflict());
        action(tournament, "finish");
    }

    private final ObjectMapper json = new ObjectMapper();

    @Test
    void captainCanFixDuplicatePositionsBeforeStartWithoutChangingRegistrations() throws Exception {
        String suffix = uniqueSuffix();
        UUID tournament = insertTournament(suffix);
        prepareStart(tournament, "single_elimination");
        for (int i = 1; i <= 2; i++) {
            UUID team = insertTeam("Roster " + i + " " + suffix, "roster-" + i + "-" + suffix);
            insertRegistration(tournament, team, "approved", i);
        }
        var player = jdbcTemplate.queryForObject("""
                select mp.id from public.team_manual_players mp
                join public.tournament_registrations r on r.team_id = mp.team_id
                where r.tournament_id = ? and mp.member_role = 'hard_support' limit 1
                """, UUID.class, tournament);
        jdbcTemplate.update("update public.team_manual_players set member_role = 'support' where id = ?", player);
        mockMvc.perform(post("/api/organizer/tournaments/" + tournament + "/start")
                .header("Authorization", bearerToken())).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("Roster ")));
        jdbcTemplate.update("update public.team_manual_players set member_role = 'hard_support' where id = ?", player);
        action(tournament, "start");
    }

    private void prepareStart(UUID id, String format) {
        jdbcTemplate.update("""
                update public.tournaments set format = ?::public.dotaops_tournament_format,
                  registration_closes_at = now() - interval '2 hours', starts_at = now() - interval '1 hour'
                where id = ?
                """, format, id);
    }

    private void action(UUID id, String action) throws Exception {
        mockMvc.perform(post("/api/organizer/tournaments/" + id + "/" + action).header("Authorization", bearerToken()))
                .andExpect(status().isOk());
    }

    private JsonNode snapshot(String url) throws Exception {
        return json.readTree(mockMvc.perform(get(url).header("Authorization", bearerToken()))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString()).get("data");
    }

    private String plan(JsonNode stage, List<Map<String, Object>> groups, boolean generate, boolean replace) throws Exception {
        return json.writeValueAsString(Map.of("expectedRevision", stage.get("revision").asText(),
                "groups", groups, "generateMatches", generate, "replaceFixtures", replace));
    }

    private void play(UUID matchId) throws Exception {
        var match = jdbcTemplate.queryForMap("select team_a_id, team_b_id, best_of, round_name from public.matches where id = ?", matchId);
        boolean lowerWins = "2nd place".equals(match.get("round_name"));
        int wins = (int) match.get("best_of") / 2 + 1;
        assertThat(match.get("team_b_id")).isNotNull().isNotEqualTo(match.get("team_a_id"));
        mockMvc.perform(patch("/api/organizer/matches/" + matchId + "/result").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json.writeValueAsString(Map.of("scoreA", lowerWins ? 0 : wins,
                                "scoreB", lowerWins ? wins : 0, "winnerTeamId", match.get(lowerWins ? "team_b_id" : "team_a_id")))))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @CsvSource({"round_robin,5,1,10", "groups_playoff,5,2,4", "groups_playoff,7,3,5", "groups_playoff,8,2,10", "groups_playoff,13,2,20", "groups_playoff,19,2,32"})
    void groupScheduleThroughResultsAndDeletion(String format, int size, int count, int matches) throws Exception {
        String suffix = uniqueSuffix();
        UUID id = insertTournament(suffix);
        prepareStart(id, format);
        jdbcTemplate.update("update public.tournaments set max_teams = ? where id = ?", size, id);
        String url = "/api/organizer/tournaments/" + id;
        String stage = url + "/group-stage";
        String bracket = url + "/bracket/generate";
        List<UUID> teams = new ArrayList<>();
        for (int i = 1; i <= size; i++) {
            UUID team = insertTeam("Team " + i + " " + suffix, "team-" + i + "-" + suffix);
            teams.add(team);
            insertRegistration(id, team, "approved", i);
        }
        List<Map<String, Object>> groups = new ArrayList<>();
        for (int i = 0; i < count; i++) {
            groups.add(Map.of("name", "Pool " + i, "teamIds", teams.subList(i * size / count, (i + 1) * size / count)));
        }
        String draft = plan(snapshot(stage), groups, false, false);
        var invalid = new ArrayList<>(groups);
        invalid.set(0, Map.of("name", "Pool 0", "teamIds", List.of(teams.getFirst(), teams.getFirst())));
        mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                        .content(plan(snapshot(stage), invalid, true, false))).andExpect(status().isBadRequest());
        mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON).content(draft))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.matches").value(0));
        mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON).content(draft))
                .andExpect(status().isConflict());

        java.util.Collections.swap(teams, 0, size - 1);
        boolean partial = count == 2 && size == 5;
        if (partial) {
            // Recover an older tournament where the organizer generated and played just one pool.
            mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                            .content(plan(snapshot(stage), groups, false, false))).andExpect(status().isOk());
            String firstPool = snapshot(stage).get("groups").get(0).get("id").asText();
            mockMvc.perform(post("/api/organizer/tournament-groups/" + firstPool + "/matches")
                            .header("Authorization", bearerToken())).andExpect(status().isOk());
            UUID existing = jdbcTemplate.queryForObject("select id from public.matches where tournament_id = ?", UUID.class, id);
            action(id, "start");
            play(existing);
            mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                            .content(plan(snapshot(stage), groups, true, false)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.finished").value(1));
            assertThat(jdbcTemplate.queryForObject("select status::text from public.matches where id = ?", String.class, existing))
                    .isEqualTo("finished");
        } else for (boolean replace : List.of(false, true)) {
            mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                            .content(plan(snapshot(stage), groups, true, replace)))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.matches").value(matches))
                    .andExpect(jsonPath("$.data.teams.length()").value(size));
        }
        if (!partial) {
            var match = jdbcTemplate.queryForMap("""
                    select id, team_a_id from public.matches where tournament_id = ? and team_a_id is not null
                      and team_b_id is not null limit 1
                    """, id);
            String path = "/api/organizer/matches/" + match.get("id");
            mockMvc.perform(post(path + "/cancel").header("Authorization", bearerToken())).andExpect(status().isConflict());
            mockMvc.perform(post(path + "/start").header("Authorization", bearerToken())).andExpect(status().isConflict());
            mockMvc.perform(patch(path + "/format").header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON).content("{\"bestOf\":1}")).andExpect(status().isConflict());
            mockMvc.perform(patch(path + "/result").header("Authorization", bearerToken())
                    .contentType(MediaType.APPLICATION_JSON).content(json.writeValueAsString(Map.of(
                            "scoreA", 2, "scoreB", 0, "winnerTeamId", match.get("team_a_id")))))
                    .andExpect(status().isConflict());
            action(id, "start");
        }
        mockMvc.perform(post(bracket).header("Authorization", bearerToken())).andExpect(status().isConflict());
        List<UUID> fixtures = jdbcTemplate.queryForList("""
                select id from public.matches where tournament_id = ? and status <> 'finished' order by round_number
                """, UUID.class, id);
        assertThat(fixtures).hasSize(matches - (partial ? 1 : 0));
        String decider = "/api/organizer/matches/" + fixtures.getLast();
        if (count > 1) {
            mockMvc.perform(post(decider + "/cancel").header("Authorization", bearerToken())).andExpect(status().isConflict());
        }
        for (UUID fixture : fixtures.subList(0, fixtures.size() - 1)) play(fixture);
        mockMvc.perform(post(decider + "/cancel").header("Authorization", bearerToken())).andExpect(status().isOk());
        mockMvc.perform(post(count == 1 ? url + "/finish" : bracket).header("Authorization", bearerToken()))
                .andExpect(status().isConflict());
        mockMvc.perform(post(decider + "/restore").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isOk());
        play(fixtures.getLast());
        JsonNode completed = snapshot(stage);
        assertThat(completed.get("finished").asInt()).isEqualTo(matches);
        int standings = count == 1 ? size : 0;
        assertThat(completed.get("standings").size()).isEqualTo(standings);
        assertThat(completed.get("brackets").size()).isEqualTo(count == 1 ? 0 : count);
        var publicResults = mockMvc.perform(get("/api/public/tournaments/" + id + "/standings"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(standings))
                .andReturn().getResponse().getContentAsString();
        assertThat(json.readTree(publicResults).get("data")).isEqualTo(completed.get("standings"));
        mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                        .content(plan(completed, groups, true, true))).andExpect(status().isConflict());
        if (count > 1) {
            var group = completed.get("brackets").get(0);
            mockMvc.perform(get("/api/public/tournaments/" + id + "/groups"))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data[0].format").value("knockout"));
            mockMvc.perform(get("/api/public/tournaments/" + id + "/bracket")
                            .param("stageName", group.get("stageName").asText()))
                    .andExpect(status().isOk()).andExpect(jsonPath("$.data.rounds[0].matches[0].groupId").isNotEmpty());
            mockMvc.perform(post(url + "/finish").header("Authorization", bearerToken())).andExpect(status().isConflict());
            mockMvc.perform(post(bracket).header("Authorization", bearerToken())).andExpect(status().isOk());
            assertThat(jdbcTemplate.queryForObject("""
                    select count(*) from public.matches m
                    join public.tournament_group_teams a on a.team_id = m.team_a_id
                    join public.tournament_group_teams b on b.team_id = m.team_b_id and b.group_id = a.group_id
                    where m.tournament_id = ? and m.group_id is null and m.round_number = 1
                    """, Integer.class, id)).isZero();
            assertThat(jdbcTemplate.queryForObject("""
                    select count(*) from public.matches g where g.tournament_id = ?
                      and g.round_name in ('1st place','2nd place') and not exists (
                        select 1 from public.matches p join public.match_slots s on s.match_id = p.id
                        where p.tournament_id = g.tournament_id and p.group_id is null and s.team_id = g.winner_team_id)
                    """, Integer.class, id)).isZero();
            List<UUID> knockout = jdbcTemplate.queryForList("""
                    select id from public.matches where tournament_id = ? and group_id is null
                      and status <> 'finished' order by round_number, bracket_position
                    """, UUID.class, id);
            assertThat(knockout).hasSize(count * 2 - 1);
            for (UUID match : knockout) play(match);
        }
        action(id, "finish");
        action(id, "archive");
        UUID other = UUID.randomUUID();
        upsertProfile(other, "organizer");
        mockMvc.perform(delete(url).header("Authorization", "Bearer " + SupabaseJwtTestSupport.token(other, Instant.now())))
                .andExpect(status().isForbidden());
        mockMvc.perform(delete(url).header("Authorization", bearerToken())).andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.tournaments where id = ?", Integer.class, id)).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.matches where tournament_id = ?", Integer.class, id)).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.teams where id = ?", Integer.class, teams.getFirst())).isOne();
    }

    @ParameterizedTest
    @CsvSource({"single_elimination", "best_of_three_playoff", "round_robin", "groups_playoff"})
    void resetKeepsApplicationsAndAttendanceAndAllowsASecondRun(String format) throws Exception {
        String suffix = uniqueSuffix();
        UUID id = insertTournament(suffix);
        prepareStart(id, format);
        String url = "/api/organizer/tournaments/" + id;
        String stage = url + "/group-stage";
        String reset = url + "/reset";
        List<UUID> teams = new ArrayList<>();
        for (int i = 1; i <= 6; i++) {
            UUID team = insertTeam("Reset " + i + " " + suffix, "reset-" + i + "-" + suffix);
            insertRegistration(id, team, i == 6 ? "waitlisted" : "approved", i);
            if (i < 6) teams.add(team);
        }
        jdbcTemplate.update("""
                update public.tournaments set settings = coalesce(settings, '{}'::jsonb) || '{"checkInEnabled":true}'::jsonb
                where id = ?
                """, id);
        jdbcTemplate.update("""
                update public.tournament_registrations set checked_in_at = now()
                where tournament_id = ? and status = 'approved'
                """, id);
        String registrationQuery = "select * from public.tournament_registrations where tournament_id = ? order by id";
        var registrations = jdbcTemplate.queryForList(registrationQuery, id);

        List<Map<String, Object>> groups = switch (format) {
            case "groups_playoff" -> List.of(Map.of("name", "A", "teamIds", teams.subList(0, 2)),
                    Map.of("name", "B", "teamIds", teams.subList(2, 5)));
            case "round_robin" -> List.of(Map.of("name", "League", "teamIds", teams));
            default -> List.of();
        };
        action(id, "start");
        if (!groups.isEmpty()) {
            mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                            .content(plan(snapshot(stage), groups, true, false))).andExpect(status().isOk());
            if (format.equals("groups_playoff")) {
                for (UUID fixture : jdbcTemplate.queryForList(
                        "select id from public.matches where tournament_id = ? and status <> 'finished' order by round_number", UUID.class, id)) {
                    play(fixture);
                }
            }
        }
        if (!format.equals("round_robin")) {
            action(id, "bracket/generate");
            verifyBracketReset(id, url);
            assertThat(jdbcTemplate.queryForList(registrationQuery, id)).isEqualTo(registrations);
        }
        UUID match = jdbcTemplate.queryForObject("""
                select id from public.matches where tournament_id = ? and status <> 'finished'
                  and team_a_id is not null and team_b_id is not null order by round_number limit 1
                """, UUID.class, id);
        play(match);
        UUID game = jdbcTemplate.queryForObject("""
                insert into public.match_games (match_id, game_number, status) values (?, 1, 'scheduled') returning id
                """, UUID.class, match);
        UUID notification = jdbcTemplate.queryForObject("""
                insert into public.notification_outbox (recipient_profile_id, channel, title, message, payload)
                values (?, 'in_app', 'Match', 'Schedule', jsonb_build_object('tournamentId', ?::text, 'matchId', ?::text))
                returning id
                """, UUID.class, organizerProfileId, id, match);
        JsonNode before = snapshot(url);
        String body = json.writeValueAsString(Map.of("expectedUpdatedAt", before.get("updatedAt").asText()));
        UUID other = UUID.randomUUID();
        upsertProfile(other, "organizer");
        mockMvc.perform(post(reset).header("Authorization", "Bearer " + SupabaseJwtTestSupport.token(other, Instant.now()))
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mockMvc.perform(post(reset).header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isBadRequest());
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.matches where id = ?", Integer.class, match)).isOne();

        mockMvc.perform(post(reset).header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("published"))
                .andExpect(jsonPath("$.data.registrationsCount").value(5));
        assertThat(jdbcTemplate.queryForList(registrationQuery, id)).isEqualTo(registrations);
        JsonNode after = snapshot(url);
        for (String field : List.of("startsAt", "endsAt", "registrationClosesAt", "settings", "title", "format", "publicVisible")) {
            assertThat(after.get(field)).isEqualTo(before.get(field));
        }
        assertThat(snapshot(stage).get("groups").size()).isZero();
        assertThat(snapshot(stage).get("standings").size()).isZero();
        assertThat(snapshot(url + "/matches").size()).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.match_games where id = ?", Integer.class, game)).isZero();
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.notification_outbox where id = ?", Integer.class, notification)).isZero();
        mockMvc.perform(post(reset).header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isConflict());

        if (groups.isEmpty()) {
            action(id, "bracket/generate");
        } else {
            mockMvc.perform(post(stage).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON)
                            .content(plan(snapshot(stage), groups, true, false))).andExpect(status().isOk());
        }
        action(id, "start");
        mockMvc.perform(post(reset).header("Authorization", bearerToken()).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_STATE"));
        assertThat(snapshot(url + "/matches").size()).isPositive();
    }

    @ParameterizedTest
    @CsvSource({"draft", "published", "registration", "live", "finished", "archived"})
    void organizerCanDeleteAtAnyStage(String statusName) throws Exception {
        UUID id = insertTournament(uniqueSuffix());
        jdbcTemplate.update("update public.tournaments set status = ?::public.dotaops_tournament_status where id = ?", statusName, id);
        mockMvc.perform(delete("/api/organizer/tournaments/" + id).header("Authorization", bearerToken()))
                .andExpect(status().isNoContent());
        assertThat(jdbcTemplate.queryForObject("select count(*) from public.tournaments where id = ?", Integer.class, id)).isZero();
    }

    private void verifyBracketReset(UUID id, String url) throws Exception {
        String groupMatches = "select id, status, winner_team_id from public.matches "
                + "where tournament_id = ? and group_id is not null order by id";
        var groupResults = jdbcTemplate.queryForList(groupMatches, id);
        String draw = "select id from public.matches where tournament_id = ? and group_id is null";
        var ids = jdbcTemplate.queryForList(draw, UUID.class, id);
        assertThat(ids).isNotEmpty();
        String body = json.writeValueAsString(Map.of("expectedMatchIds", ids));
        mockMvc.perform(post(url + "/bracket/reset").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data").value(ids.size()));
        assertThat(jdbcTemplate.queryForList(draw, UUID.class, id)).isEmpty();
        assertThat(jdbcTemplate.queryForList(groupMatches, id)).isEqualTo(groupResults);
        action(id, "bracket/generate");
        mockMvc.perform(post(url + "/bracket/reset").header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_STATE"));
        assertThat(jdbcTemplate.queryForList(draw, UUID.class, id)).hasSize(ids.size());
    }

    private void assertSlot(
            Map<String, Object> row,
            int roundNumber,
            int bracketPosition,
            String roundName,
            String slot,
            String sourceType,
            UUID teamId,
            int seedNumber,
            UUID sourceMatchId
    ) {
        assertThat(row.get("round_number")).isEqualTo(roundNumber);
        assertThat(row.get("bracket_position")).isEqualTo(bracketPosition);
        assertThat(row.get("round_name")).isEqualTo(roundName);
        assertThat(row.get("slot")).isEqualTo(slot);
        assertThat(row.get("source_type")).isEqualTo(sourceType);
        assertThat(row.get("team_id")).isEqualTo(teamId);
        assertThat(row.get("seed_number")).isEqualTo(seedNumber);
        assertThat(row.get("source_match_id")).isEqualTo(sourceMatchId);
    }

    private UUID insertTournament(String suffix) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (
                  slug,
                  title,
                  status,
                  format,
                  organizer_profile_id,
                  starts_at,
                  registration_closes_at,
                  is_public,
                  max_teams
                )
                values (
                  ?,
                  ?,
                  'published'::public.dotaops_tournament_status,
                  'single_elimination'::public.dotaops_tournament_format,
                  ?,
                  now() + interval '14 days',
                  now() + interval '7 days',
                  true,
                  8
                )
                returning id
                """,
                UUID.class,
                "bracket-generation-" + suffix,
                "Bracket Generation " + suffix,
                organizerProfileId);
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                """
                insert into public.teams (name, slug)
                values (?, ?)
                returning id
                """,
                UUID.class,
                name,
                slug);
    }

    private UUID insertRegistration(UUID tournamentId, UUID teamId, String status, int seedNumber) {
        UUID registration = jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (tournament_id, team_id, status, seed_number)
                values (?, ?, ?::public.dotaops_registration_status, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamId,
                status,
                seedNumber);
        jdbcTemplate.update("""
                with players as (
                  insert into public.team_manual_players (team_id, display_name, member_role)
                  select ?, pos, pos::public.dotaops_team_member_role
                  from unnest(array['carry','mid','offlane','support','hard_support']) pos
                  returning id, display_name, member_role
                )
                insert into public.tournament_registration_members
                  (registration_id, manual_player_id, manual_display_name, member_role, is_starter)
                select ?, id, display_name, member_role, true from players
                """, teamId, registration);
        return registration;
    }

    private static String bearerToken() throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(ORGANIZER_AUTH_USER_ID, Instant.now());
    }
}

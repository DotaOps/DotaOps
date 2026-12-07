package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.RequestBuilder;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #151: of two conflicting match actions sent from the same version of a match, exactly one succeeds; the other
 * answers 409 and changes nothing. Sending the same result twice is not a conflict.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class MatchActionConcurrencyIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private UUID organizerAuthUserId;
    private UUID teamAId;
    private UUID teamBId;
    private UUID matchId;

    @BeforeEach
    void seedBestOfThree() {
        organizerAuthUserId = UUID.randomUUID();
        UUID organizerProfileId = upsertProfile(organizerAuthUserId, "organizer");
        String suffix = uniqueSuffix();
        UUID tournamentId = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (
                  slug, title, status, format, organizer_profile_id, starts_at, registration_closes_at, is_public,
                  max_teams
                )
                values (
                  ?, ?, 'published'::public.dotaops_tournament_status,
                  'single_elimination'::public.dotaops_tournament_format, ?, now() + interval '14 days',
                  now() + interval '7 days', true, 8
                )
                returning id
                """,
                UUID.class,
                "match-race-" + suffix,
                "Match Race " + suffix,
                organizerProfileId);
        teamAId = insertTeam("Race A " + suffix, "race-a-" + suffix);
        teamBId = insertTeam("Race B " + suffix, "race-b-" + suffix);
        matchId = jdbcTemplate.queryForObject(
                """
                insert into public.matches (
                  tournament_id, stage_name, round_name, round_number, bracket_position, status, best_of,
                  team_a_id, team_b_id
                )
                values (?, 'Playoffs', 'Final', 1, 1, 'scheduled'::public.dotaops_match_status, 3, ?, ?)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamAId,
                teamBId);
    }

    @RepeatedTest(5)
    void startAgainstCancelLetsExactlyOneThrough() throws Exception {
        String version = version();

        List<MockHttpServletResponse> responses = runAtOnce(List.of(
                action("start", version),
                action("cancel", version)));

        assertExactlyOneSucceeded(responses);
        String decided = statusFrom(winner(responses));
        assertThat(decided).isIn("live", "cancelled");
        assertThat(currentStatus()).isEqualTo(decided);
    }

    @RepeatedTest(5)
    void twoDifferentResultsKeepTheFirst() throws Exception {
        String version = version();

        List<MockHttpServletResponse> responses = runAtOnce(List.of(
                result(2, 1, teamAId, version),
                result(0, 2, teamBId, version)));

        assertExactlyOneSucceeded(responses);
        Map<String, Object> row = matchRow();
        String winnerTeam = objectMapper.readTree(winner(responses).getContentAsString())
                .path("data").path("winnerTeamId").asText();
        assertThat(row.get("winner_team_id").toString()).isEqualTo(winnerTeam);
        assertThat(row.get("status")).isEqualTo("finished");
        assertThat(advancementLogs()).isZero();
    }

    @RepeatedTest(5)
    void aRescheduleAgainstAResultLetsExactlyOneThrough() throws Exception {
        String version = version();

        List<MockHttpServletResponse> responses = runAtOnce(List.of(
                patch("/api/organizer/matches/" + matchId + "/schedule")
                        .header("Authorization", bearer())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"scheduledAt": "2030-01-01T18:00:00Z", "expectedUpdatedAt": "%s"}
                                """.formatted(version)),
                result(2, 0, teamAId, version)));

        assertExactlyOneSucceeded(responses);
        String decided = statusFrom(winner(responses));
        assertThat(currentStatus()).isEqualTo(decided);
        if (decided.equals("finished")) {
            assertThat(matchRow().get("scheduled_at")).isNull();
        } else {
            assertThat(matchRow().get("winner_team_id")).isNull();
        }
    }

    @RepeatedTest(3)
    void theSameResultTwiceAtOnceIsNotAConflict() throws Exception {
        String version = version();

        List<MockHttpServletResponse> responses = runAtOnce(List.of(
                result(2, 1, teamAId, version),
                result(2, 1, teamAId, version)));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactly(200, 200);
        assertThat(currentStatus()).isEqualTo("finished");
    }

    @Test
    void aCorrectionFromAnOlderVersionIsStaleAndFromTheCurrentOneApplies() throws Exception {
        String before = version();
        mockMvc.perform(result(2, 1, teamAId, before)).andExpect(status().isOk());

        mockMvc.perform(result(2, 0, teamAId, before))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_STATE"));
        assertThat(matchRow().get("score_b")).isEqualTo(1);

        mockMvc.perform(result(2, 0, teamAId, version()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.scoreB").value(0));
    }

    private void assertExactlyOneSucceeded(List<MockHttpServletResponse> responses) throws Exception {
        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 409);
        MockHttpServletResponse loser = responses.get(0).getStatus() == 409 ? responses.get(0) : responses.get(1);
        assertThat(objectMapper.readTree(loser.getContentAsString()).path("code").asText())
                .isIn("STALE_STATE", "CONFLICT");
    }

    private static MockHttpServletResponse winner(List<MockHttpServletResponse> responses) {
        return responses.get(0).getStatus() == 200 ? responses.get(0) : responses.get(1);
    }

    private String statusFrom(MockHttpServletResponse response) throws Exception {
        return objectMapper.readTree(response.getContentAsString()).path("data").path("status").asText();
    }

    private List<MockHttpServletResponse> runAtOnce(List<RequestBuilder> requests) throws Exception {
        CyclicBarrier start = new CyclicBarrier(requests.size());
        ExecutorService executor = Executors.newFixedThreadPool(requests.size());
        try {
            List<Future<MockHttpServletResponse>> futures = new ArrayList<>();
            for (RequestBuilder request : requests) {
                Callable<MockHttpServletResponse> call = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(request).andReturn().getResponse();
                };
                futures.add(executor.submit(call));
            }
            List<MockHttpServletResponse> responses = new ArrayList<>();
            for (Future<MockHttpServletResponse> future : futures) {
                responses.add(future.get(30, TimeUnit.SECONDS));
            }
            return responses;
        } finally {
            executor.shutdownNow();
        }
    }

    private RequestBuilder action(String action, String version) throws Exception {
        return post("/api/organizer/matches/" + matchId + "/" + action)
                .header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"expectedUpdatedAt": "%s"}
                        """.formatted(version));
    }

    private RequestBuilder result(int scoreA, int scoreB, UUID winnerTeamId, String version) throws Exception {
        return patch("/api/organizer/matches/" + matchId + "/result")
                .header("Authorization", bearer())
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"scoreA": %d, "scoreB": %d, "winnerTeamId": "%s", "expectedUpdatedAt": "%s"}
                        """.formatted(scoreA, scoreB, winnerTeamId, version));
    }

    /** The match's {@code updatedAt} as the API shows it, which is what the organizer page sends back. */
    private String version() {
        return jdbcTemplate.queryForObject(
                "select updated_at from public.matches where id = ?", OffsetDateTime.class, matchId).toString();
    }

    private String currentStatus() {
        return matchRow().get("status").toString();
    }

    private Map<String, Object> matchRow() {
        return jdbcTemplate.queryForMap(
                "select status::text as status, score_a, score_b, winner_team_id, scheduled_at from public.matches where id = ?",
                matchId);
    }

    private int advancementLogs() {
        return jdbcTemplate.queryForObject(
                "select count(*) from public.match_advancement_audit_logs where source_match_id = ?",
                Integer.class,
                matchId);
    }

    private UUID insertTeam(String name, String slug) {
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id", UUID.class, name, slug);
    }

    private String bearer() throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(organizerAuthUserId, Instant.now());
    }
}

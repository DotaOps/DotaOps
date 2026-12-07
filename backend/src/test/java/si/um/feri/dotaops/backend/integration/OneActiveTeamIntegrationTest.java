package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Callable;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.RepeatedTest;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.common.error.ActiveTeamConflictException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** #153: a profile is an active member of at most one team, in the services and in the database (V46). */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class OneActiveTeamIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private UUID firstCaptainAuthUserId;
    private UUID secondCaptainAuthUserId;
    private UUID playerAuthUserId;
    private UUID playerProfileId;
    private UUID firstTeamId;
    private UUID secondTeamId;

    @BeforeEach
    void seedTwoTeamsAndAPlayer() throws Exception {
        firstCaptainAuthUserId = UUID.randomUUID();
        secondCaptainAuthUserId = UUID.randomUUID();
        playerAuthUserId = UUID.randomUUID();
        upsertProfile(firstCaptainAuthUserId, "player");
        upsertProfile(secondCaptainAuthUserId, "player");
        playerProfileId = upsertProfile(playerAuthUserId, "player");

        firstTeamId = createTeam(firstCaptainAuthUserId);
        secondTeamId = createTeam(secondCaptainAuthUserId);
    }

    @Test
    void acceptingASecondTeamsInvitationIsAConflict() throws Exception {
        UUID firstInvitation = invite(firstTeamId, firstCaptainAuthUserId);
        UUID secondInvitation = invite(secondTeamId, secondCaptainAuthUserId);

        mockMvc.perform(accept(firstInvitation)).andExpect(status().isOk());
        mockMvc.perform(accept(secondInvitation))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_TEAM_CONFLICT"));

        assertThat(activeTeams()).containsExactly(firstTeamId);
    }

    @Test
    void creatingATeamWhileInAnotherIsAConflict() throws Exception {
        mockMvc.perform(accept(invite(firstTeamId, firstCaptainAuthUserId))).andExpect(status().isOk());

        String suffix = uniqueSuffix();
        mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearer(playerAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Second Team %s", "slug": "second-team-%s", "region": "EU"}
                                """.formatted(suffix, suffix)))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("ACTIVE_TEAM_CONFLICT"));

        assertThat(activeTeams()).containsExactly(firstTeamId);
    }

    /** Both invitations are accepted at the same moment. Exactly one wins; the other gets 409 and changes nothing. */
    @RepeatedTest(5)
    void twoInvitationsAcceptedAtOnceLeaveOneActiveTeam() throws Exception {
        UUID firstInvitation = invite(firstTeamId, firstCaptainAuthUserId);
        UUID secondInvitation = invite(secondTeamId, secondCaptainAuthUserId);

        CyclicBarrier start = new CyclicBarrier(2);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        try {
            List<Future<MockHttpServletResponse>> responses = new ArrayList<>();
            for (UUID invitation : List.of(firstInvitation, secondInvitation)) {
                Callable<MockHttpServletResponse> call = () -> {
                    start.await(10, TimeUnit.SECONDS);
                    return mockMvc.perform(accept(invitation)).andReturn().getResponse();
                };
                responses.add(executor.submit(call));
            }

            List<Integer> statuses = new ArrayList<>();
            for (Future<MockHttpServletResponse> response : responses) {
                MockHttpServletResponse result = response.get(30, TimeUnit.SECONDS);
                statuses.add(result.getStatus());
                if (result.getStatus() == 409) {
                    assertThat(objectMapper.readTree(result.getContentAsString()).path("code").asText())
                            .isEqualTo("ACTIVE_TEAM_CONFLICT");
                }
            }
            assertThat(statuses).containsExactlyInAnyOrder(200, 409);
        } finally {
            executor.shutdownNow();
        }

        assertThat(activeTeams()).hasSize(1);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.team_invitations where invitee_profile_id = ? and status = 'accepted'",
                Integer.class,
                playerProfileId)).isEqualTo(1);
    }

    /** A write that skips the services is still refused by the index. */
    @Test
    void theDatabaseRefusesASecondActiveMembership() throws Exception {
        mockMvc.perform(accept(invite(firstTeamId, firstCaptainAuthUserId))).andExpect(status().isOk());

        assertThatThrownBy(() -> jdbcTemplate.update(
                "insert into public.team_members (team_id, profile_id) values (?, ?)",
                secondTeamId,
                playerProfileId))
                .isInstanceOf(DataIntegrityViolationException.class)
                .hasMessageContaining(ActiveTeamConflictException.INDEX_NAME);
    }

    /** History stays: after leaving, the player can join another team, and both rows remain. */
    @Test
    void leavingFreesThePlayerForAnotherTeam() throws Exception {
        mockMvc.perform(accept(invite(firstTeamId, firstCaptainAuthUserId))).andExpect(status().isOk());
        mockMvc.perform(post("/api/me/team/leave").header("Authorization", bearer(playerAuthUserId)))
                .andExpect(status().is2xxSuccessful());

        mockMvc.perform(accept(invite(secondTeamId, secondCaptainAuthUserId))).andExpect(status().isOk());

        assertThat(activeTeams()).containsExactly(secondTeamId);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.team_members where profile_id = ?",
                Integer.class,
                playerProfileId)).isEqualTo(2);
    }

    private List<UUID> activeTeams() {
        return jdbcTemplate.queryForList(
                "select team_id from public.team_members where profile_id = ? and is_active",
                UUID.class,
                playerProfileId);
    }

    private UUID createTeam(UUID captainAuthUserId) throws Exception {
        String suffix = uniqueSuffix();
        return dataId(mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearer(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "One Team %s", "slug": "one-team-%s", "region": "EU"}
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());
    }

    private UUID invite(UUID teamId, UUID captainAuthUserId) throws Exception {
        return dataId(mockMvc.perform(post("/api/teams/" + teamId + "/invitations")
                        .header("Authorization", bearer(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"inviteeProfileId": "%s", "proposedRole": "support"}
                                """.formatted(playerProfileId)))
                .andExpect(status().isCreated())
                .andReturn()
                .getResponse());
    }

    private org.springframework.test.web.servlet.RequestBuilder accept(UUID invitationId) throws Exception {
        return post("/api/team-invitations/" + invitationId + "/accept").header("Authorization", bearer(playerAuthUserId));
    }

    private UUID dataId(MockHttpServletResponse response) throws Exception {
        JsonNode body = objectMapper.readTree(response.getContentAsString());
        return UUID.fromString(body.path("data").path("id").asText());
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}

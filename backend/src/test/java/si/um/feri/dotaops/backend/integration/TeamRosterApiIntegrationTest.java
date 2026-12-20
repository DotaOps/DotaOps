package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.hamcrest.Matchers.hasItem;
import static org.assertj.core.api.Assertions.assertThat;

@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class TeamRosterApiIntegrationTest extends PostgresIntegrationTestSupport {

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();


    private UUID captainAuthUserId;
    private UUID captainProfileId;
    private UUID inviteeAuthUserId;
    private UUID inviteeProfileId;

    @BeforeEach
    void seedProfiles() {
        captainAuthUserId = UUID.randomUUID();
        inviteeAuthUserId = UUID.randomUUID();

        captainProfileId = upsertProfile(captainAuthUserId, "player");
        inviteeProfileId = upsertProfile(inviteeAuthUserId, "player");
    }

    @Test
    void rosterInvitationAndSoftDeactivateFlowWorksThroughRestApi() throws Exception {
        String suffix = uniqueSuffix();

        UUID teamId = extractDataId(mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Roster Smoke %s",
                                  "slug": "roster-smoke-%s",
                                  "region": "EU"
                                }
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn());

        mockMvc.perform(get("/api/me/team")
                        .header("Authorization", bearerToken(captainAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.team.id").value(teamId.toString()))
                .andExpect(jsonPath("$.data.captain").value(true))
                .andExpect(jsonPath("$.data.canManageRoster").value(true))
                .andExpect(jsonPath("$.data.canTransferOwnership").value(false))
                .andExpect(jsonPath("$.data.canLeaveTeam").value(false))
                .andExpect(jsonPath("$.data.canDisbandTeam").value(true))
                .andExpect(jsonPath("$.data.participantsCount").value(1))
                .andExpect(jsonPath("$.data.slotsFilled").value(1))
                .andExpect(jsonPath("$.data.slotsRemaining").value(4));

        UUID initialInvitationId = createInvitation(teamId, "mid");
        acceptInvitation(initialInvitationId);
        UUID memberId = activeMembershipId(teamId, inviteeProfileId);

        mockMvc.perform(get("/api/teams/" + teamId + "/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].profileId").value(hasItem(captainProfileId.toString())))
                .andExpect(jsonPath("$.data[*].profileId").value(hasItem(inviteeProfileId.toString())))
                .andExpect(jsonPath("$.data[*].role").value(hasItem("mid")))
                .andExpect(jsonPath("$.data[*].active").value(hasItem(true)));

        mockMvc.perform(delete("/api/teams/" + teamId + "/members/" + memberId)
                        .header("Authorization", bearerToken(captainAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.active").value(false))
                .andExpect(jsonPath("$.data.leftAt").exists());

        UUID invitationId = extractDataId(mockMvc.perform(post("/api/teams/" + teamId + "/invitations")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "inviteeProfileId": "%s",
                                  "proposedRole": "support"
                                }
                                """.formatted(inviteeProfileId)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andReturn());

        mockMvc.perform(post("/api/teams/" + teamId + "/invitations")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "inviteeProfileId": "%s",
                                  "proposedRole": "support"
                                }
                                """.formatted(inviteeProfileId)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("BAD_REQUEST"));

        mockMvc.perform(get("/api/me/team-invitations")
                        .param("status", "pending")
                        .header("Authorization", bearerToken(inviteeAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[0].id").value(invitationId.toString()));

        mockMvc.perform(post("/api/team-invitations/" + invitationId + "/accept")
                        .header("Authorization", bearerToken(inviteeAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("accepted"));

        mockMvc.perform(get("/api/teams/" + teamId + "/members"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data[*].profileId").value(hasItem(inviteeProfileId.toString())))
                .andExpect(jsonPath("$.data[*].role").value(hasItem("support")))
                .andExpect(jsonPath("$.data[*].active").value(hasItem(true)));
    }

    @Test
    void memberCanReadPrivateRosterProfileLeaveTeamAndCreateAuditHistory() throws Exception {
        String suffix = uniqueSuffix();
        UUID teamId = extractDataId(mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Leave Smoke %s",
                                  "slug": "leave-smoke-%s",
                                  "region": "EU"
                                }
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn());
        UUID invitationId = createInvitation(teamId, "mid");
        acceptInvitation(invitationId);
        UUID memberId = activeMembershipId(teamId, inviteeProfileId);

        mockMvc.perform(get("/api/teams/" + teamId + "/members/" + inviteeProfileId + "/profile")
                        .header("Authorization", bearerToken(inviteeAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.profileId").value(inviteeProfileId.toString()))
                .andExpect(jsonPath("$.data.role").value("mid"))
                .andExpect(jsonPath("$.data.stats.gamesPlayed").value(0))
                .andExpect(jsonPath("$.data.mostPlayedHeroes").isArray())
                .andExpect(jsonPath("$.data.recentMatches").isArray());

        mockMvc.perform(post("/api/me/team/leave")
                        .header("Authorization", bearerToken(inviteeAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.team").doesNotExist())
                .andExpect(jsonPath("$.data.canCreateTeam").value(true))
                .andExpect(jsonPath("$.data.canLeaveTeam").value(false));

        Boolean membershipInactive = jdbcTemplate.queryForObject(
                "select not is_active and left_at is not null from public.team_members where id = ?",
                Boolean.class,
                memberId);
        UUID auditActor = jdbcTemplate.queryForObject(
                """
                select actor_profile_id
                from public.audit_log
                where table_name = 'public.team_members'
                  and record_id = ?
                  and action = 'update'::public.dotaops_audit_action
                order by created_at desc, id desc
                limit 1
                """,
                UUID.class,
                memberId);

        assertThat(membershipInactive).isTrue();
        assertThat(auditActor).isEqualTo(inviteeProfileId);
    }

    /**
     * 39. Team management UI: the captain adds, edits and removes a player without an account, and an ordinary member
     * is refused every captain operation through the API, with nothing changed.
     */
    @Test
    void captainManagesManualPlayersAndAMemberIsRefusedEveryCaptainOperation() throws Exception {
        String suffix = uniqueSuffix();
        UUID teamId = extractDataId(mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "name": "Captain Gate %s", "slug": "captain-gate-%s", "region": "EU" }
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn());
        acceptInvitation(createInvitation(teamId, "mid"));
        UUID captainMemberId = activeMembershipId(teamId, captainProfileId);
        UUID outsiderAuthUserId = UUID.randomUUID();
        UUID outsiderProfileId = upsertProfile(outsiderAuthUserId, "player");
        UUID joinRequestId = extractDataId(mockMvc.perform(post("/api/teams/" + teamId + "/join-requests")
                        .header("Authorization", bearerToken(outsiderAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{}"))
                .andExpect(status().isCreated())
                .andReturn());

        UUID manualPlayerId = extractDataId(mockMvc.perform(post("/api/teams/" + teamId + "/manual-players")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                { "displayName": "Ana Novak", "nickname": "Ana", "note": "Subs on weekends", "role": "mid" }
                                """))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.displayName").value("Ana Novak"))
                .andExpect(jsonPath("$.data.role").value("mid"))
                .andReturn());
        mockMvc.perform(patch("/api/teams/" + teamId + "/manual-players/" + manualPlayerId)
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{ \"nickname\": null, \"note\": \"Plays support\", \"role\": \"hard_support\" }"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.nickname").doesNotExist())
                .andExpect(jsonPath("$.data.note").value("Plays support"))
                .andExpect(jsonPath("$.data.role").value("hard_support"));

        mockMvc.perform(get("/api/me/team")
                        .header("Authorization", bearerToken(inviteeAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canManageTeam").value(false))
                .andExpect(jsonPath("$.data.canManageRoster").value(false))
                .andExpect(jsonPath("$.data.canInvitePlayers").value(false))
                .andExpect(jsonPath("$.data.canDisbandTeam").value(false));

        String captainRoleBefore = jdbcTemplate.queryForObject(
                "select member_role::text from public.team_members where id = ?", String.class, captainMemberId);
        String newRole = "support".equals(captainRoleBefore) ? "carry" : "support";
        String member = bearerToken(inviteeAuthUserId);
        String image = "{ \"fileName\": \"a.png\", \"contentType\": \"image/png\", \"fileSizeBytes\": 10 }";
        List<MockHttpServletRequestBuilder> captainOnly = List.of(
                patch("/api/teams/" + teamId).content("{ \"description\": \"hijacked\" }"),
                post("/api/teams/" + teamId + "/manual-players").content("{ \"displayName\": \"Intruder\" }"),
                patch("/api/teams/" + teamId + "/manual-players/" + manualPlayerId).content("{ \"note\": \"x\" }"),
                delete("/api/teams/" + teamId + "/manual-players/" + manualPlayerId),
                post("/api/teams/" + teamId + "/logo/upload-url").content(image),
                post("/api/teams/" + teamId + "/banner/upload-url").content(image),
                delete("/api/teams/" + teamId + "/logo"),
                post("/api/teams/" + teamId + "/invitations")
                        .content("{ \"inviteeProfileId\": \"%s\", \"proposedRole\": \"carry\" }".formatted(outsiderProfileId)),
                patch("/api/teams/" + teamId + "/members/" + captainMemberId).content("{ \"role\": \"%s\" }".formatted(newRole)),
                delete("/api/teams/" + teamId + "/members/" + captainMemberId),
                post("/api/team-join-requests/" + joinRequestId + "/accept"),
                post("/api/teams/" + teamId + "/transfer-ownership")
                        .content("{ \"newOwnerProfileId\": \"%s\" }".formatted(inviteeProfileId)),
                post("/api/teams/" + teamId + "/disband"));

        for (MockHttpServletRequestBuilder request : captainOnly) {
            assertRefused(request, member);
        }
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.team_invitations where team_id = ? and invitee_profile_id = ?",
                Integer.class, teamId, outsiderProfileId)).isZero();

        Map<String, Object> teamRow = jdbcTemplate.queryForMap(
                "select description, captain_profile_id, disbanded_at from public.teams where id = ?", teamId);
        assertThat(teamRow.get("description")).isNull();
        assertThat(teamRow.get("captain_profile_id")).isEqualTo(captainProfileId);
        assertThat(teamRow.get("disbanded_at")).isNull();
        assertThat(jdbcTemplate.queryForList(
                "select display_name from public.team_manual_players where team_id = ?", String.class, teamId))
                .containsExactly("Ana Novak");
        assertThat(jdbcTemplate.queryForObject(
                "select member_role::text from public.team_members where id = ? and is_active", String.class,
                captainMemberId)).isEqualTo(captainRoleBefore);
        assertThat(jdbcTemplate.queryForObject(
                "select status::text from public.team_join_requests where id = ?", String.class, joinRequestId))
                .isEqualTo("pending");

        mockMvc.perform(delete("/api/teams/" + teamId + "/manual-players/" + manualPlayerId)
                        .header("Authorization", bearerToken(captainAuthUserId)))
                .andExpect(status().isOk());
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.team_manual_players where team_id = ?", Integer.class, teamId)).isZero();
    }

    private void assertRefused(MockHttpServletRequestBuilder request, String authorization) throws Exception {
        MvcResult result = mockMvc.perform(request
                        .header("Authorization", authorization)
                        .contentType(MediaType.APPLICATION_JSON))
                .andReturn();
        assertThat(result.getResponse().getStatus())
                .as(result.getRequest().getMethod() + " " + result.getRequest().getRequestURI())
                .isEqualTo(403);
    }

    @Test
    void ownerCanSoftDisbandTeamWithoutDeletingTournamentHistory() throws Exception {
        String suffix = uniqueSuffix();
        UUID teamId = extractDataId(mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Disband Smoke %s",
                                  "slug": "disband-smoke-%s",
                                  "region": "EU"
                                }
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn());

        jdbcTemplate.update(
                """
                insert into public.team_invitations (team_id, inviter_profile_id, invitee_profile_id, proposed_role)
                values (?, ?, ?, 'support'::public.dotaops_team_member_role)
                """,
                teamId,
                captainProfileId,
                inviteeProfileId);
        jdbcTemplate.update(
                """
                insert into public.team_join_requests (team_id, requester_profile_id, message)
                values (?, ?, 'please add me')
                """,
                teamId,
                inviteeProfileId);

        mockMvc.perform(post("/api/teams/" + teamId + "/disband")
                        .header("Authorization", bearerToken(captainAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.teamId").value(teamId.toString()))
                .andExpect(jsonPath("$.data.status").value("disbanded"))
                .andExpect(jsonPath("$.data.disbandedAt").exists());

        Integer retainedTeams = jdbcTemplate.queryForObject(
                "select count(*) from public.teams where id = ? and disbanded_at is not null",
                Integer.class,
                teamId);
        Integer activeMembers = jdbcTemplate.queryForObject(
                "select count(*) from public.team_members where team_id = ? and is_active",
                Integer.class,
                teamId);
        String invitationStatus = jdbcTemplate.queryForObject(
                "select status::text from public.team_invitations where team_id = ?",
                String.class,
                teamId);
        String joinRequestStatus = jdbcTemplate.queryForObject(
                "select status::text from public.team_join_requests where team_id = ?",
                String.class,
                teamId);
        UUID auditActor = jdbcTemplate.queryForObject(
                """
                select actor_profile_id
                from public.audit_log
                where table_name = 'public.teams'
                  and record_id = ?
                  and action = 'update'::public.dotaops_audit_action
                order by created_at desc, id desc
                limit 1
                """,
                UUID.class,
                teamId);

        assertThat(retainedTeams).isOne();
        assertThat(activeMembers).isZero();
        assertThat(invitationStatus).isEqualTo("cancelled");
        assertThat(joinRequestStatus).isEqualTo("cancelled");
        assertThat(auditActor).isEqualTo(captainProfileId);

        mockMvc.perform(get("/api/teams/" + teamId))
                .andExpect(status().isNotFound());
    }

    @Test
    void ownerCanTransferOwnershipToActivePlayerMemberAndAuditIsRecorded() throws Exception {
        String suffix = uniqueSuffix();

        UUID teamId = extractDataId(mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "name": "Transfer Smoke %s",
                                  "slug": "transfer-smoke-%s",
                                  "region": "EU"
                                }
                                """.formatted(suffix, suffix)))
                .andExpect(status().isCreated())
                .andReturn());

        UUID invitationId = createInvitation(teamId, "mid");
        acceptInvitation(invitationId);

        mockMvc.perform(post("/api/teams/" + teamId + "/transfer-ownership")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "newOwnerProfileId": "%s"
                                }
                                """.formatted(inviteeProfileId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.team.captainProfileId").value(inviteeProfileId.toString()))
                .andExpect(jsonPath("$.data.isTeamOwner").value(false))
                .andExpect(jsonPath("$.data.canManageRoster").value(false))
                .andExpect(jsonPath("$.data.canInvitePlayers").value(false))
                .andExpect(jsonPath("$.data.canTransferOwnership").value(false))
                .andExpect(jsonPath("$.data.participantsCount").value(2));

        mockMvc.perform(get("/api/me/team")
                        .header("Authorization", bearerToken(inviteeAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.team.captainProfileId").value(inviteeProfileId.toString()))
                .andExpect(jsonPath("$.data.isTeamOwner").value(true))
                .andExpect(jsonPath("$.data.canManageRoster").value(true))
                .andExpect(jsonPath("$.data.canInvitePlayers").value(true))
                .andExpect(jsonPath("$.data.canTransferOwnership").value(true))
                .andExpect(jsonPath("$.data.members[*].profileId").value(hasItem(captainProfileId.toString())))
                .andExpect(jsonPath("$.data.members[*].profileId").value(hasItem(inviteeProfileId.toString())));

        Integer activeMembers = jdbcTemplate.queryForObject(
                "select count(*) from public.team_members where team_id = ? and is_active",
                Integer.class,
                teamId);
        assertThat(activeMembers).isEqualTo(2);

        Map<String, Object> auditRow = jdbcTemplate.queryForMap(
                """
                select actor_profile_id, previous_row::text as previous_row, new_row::text as new_row
                from public.audit_log
                where table_name = 'public.teams'
                  and record_id = ?
                  and action = 'update'::public.dotaops_audit_action
                order by created_at desc, id desc
                limit 1
                """,
                teamId);
        assertThat(auditRow.get("actor_profile_id")).isEqualTo(captainProfileId);
        assertThat(auditRow.get("previous_row").toString()).contains(captainProfileId.toString());
        assertThat(auditRow.get("new_row").toString()).contains(inviteeProfileId.toString());
    }

    private UUID extractDataId(org.springframework.test.web.servlet.MvcResult result) throws Exception {
        JsonNode response = objectMapper.readTree(result.getResponse().getContentAsString());

        return UUID.fromString(response.path("data").path("id").asText());
    }

    private UUID createInvitation(UUID teamId, String proposedRole) throws Exception {
        return extractDataId(mockMvc.perform(post("/api/teams/" + teamId + "/invitations")
                        .header("Authorization", bearerToken(captainAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {
                                  "inviteeProfileId": "%s",
                                  "proposedRole": "%s"
                                }
                                """.formatted(inviteeProfileId, proposedRole)))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andReturn());
    }

    private void acceptInvitation(UUID invitationId) throws Exception {
        mockMvc.perform(post("/api/team-invitations/" + invitationId + "/accept")
                        .header("Authorization", bearerToken(inviteeAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("accepted"));
    }

    private UUID activeMembershipId(UUID teamId, UUID profileId) {
        return jdbcTemplate.queryForObject(
                """
                select id
                from public.team_members
                where team_id = ?
                  and profile_id = ?
                  and is_active = true
                  and left_at is null
                """,
                UUID.class,
                teamId,
                profileId);
    }

    private static String bearerToken(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}

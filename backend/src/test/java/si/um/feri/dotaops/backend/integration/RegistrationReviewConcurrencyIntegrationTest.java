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
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #150: registration reviews for one tournament run one at a time, never approve more teams than {@code max_teams},
 * and a review made from a status that has since changed answers 409 without changing anything.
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
class RegistrationReviewConcurrencyIntegrationTest extends PostgresIntegrationTestSupport {

    private static final int MAX_TEAMS = 2;

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    private UUID organizerAuthUserId;
    private UUID secondOrganizerAuthUserId;
    private UUID tournamentId;

    @BeforeEach
    void seedTournamentWithOneFreePlace() {
        organizerAuthUserId = UUID.randomUUID();
        secondOrganizerAuthUserId = UUID.randomUUID();
        UUID organizerProfileId = upsertProfile(organizerAuthUserId, "organizer");
        UUID secondOrganizerProfileId = upsertProfile(secondOrganizerAuthUserId, "organizer");

        String suffix = uniqueSuffix();
        tournamentId = jdbcTemplate.queryForObject(
                """
                insert into public.tournaments (
                  slug, title, status, format, organizer_profile_id, starts_at, registration_closes_at, is_public,
                  max_teams
                )
                values (
                  ?, ?, 'published'::public.dotaops_tournament_status,
                  'single_elimination'::public.dotaops_tournament_format, ?, now() + interval '14 days',
                  now() + interval '7 days', true, ?
                )
                returning id
                """,
                UUID.class,
                "review-race-" + suffix,
                "Review Race " + suffix,
                organizerProfileId,
                MAX_TEAMS);
        jdbcTemplate.update(
                """
                insert into public.tournament_staff (tournament_id, profile_id, staff_role)
                values (?, ?, 'organizer'::public.dotaops_tournament_staff_role)
                """,
                tournamentId,
                secondOrganizerProfileId);

        // One place is taken already, so exactly one more approval fits.
        insertRegistration("approved");
    }

    /** Several pending teams are approved at the same moment for the last free place. Exactly one gets it. */
    @RepeatedTest(5)
    void concurrentApprovalsForTheLastPlaceLetExactlyOneThrough() throws Exception {
        List<UUID> pending = List.of(
                insertRegistration("pending"),
                insertRegistration("pending"),
                insertRegistration("pending"),
                insertRegistration("pending"));

        List<RequestBuilder> requests = new ArrayList<>();
        for (int index = 0; index < pending.size(); index++) {
            UUID reviewer = index % 2 == 0 ? organizerAuthUserId : secondOrganizerAuthUserId;
            requests.add(review(pending.get(index), "approve", "pending", reviewer));
        }

        List<MockHttpServletResponse> responses = runAtOnce(requests);

        assertThat(responses).extracting(MockHttpServletResponse::getStatus)
                .containsExactlyInAnyOrder(200, 409, 409, 409);
        for (MockHttpServletResponse response : responses) {
            if (response.getStatus() == 409) {
                assertThat(objectMapper.readTree(response.getContentAsString()).path("message").asText())
                        .isEqualTo("Tournament already has the maximum number of approved teams.");
            }
        }
        assertThat(approvedCount()).isEqualTo(MAX_TEAMS);
        assertThat(approvalNotifications(pending)).isOne();
    }

    /** Two organizers approve the same team at once: both see it approved, and the captain is told once. */
    @RepeatedTest(3)
    void theSameApprovalTwiceAtOnceApprovesOnceAndNotifiesOnce() throws Exception {
        UUID registration = insertRegistration("pending");

        List<MockHttpServletResponse> responses = runAtOnce(List.of(
                review(registration, "approve", "pending", organizerAuthUserId),
                review(registration, "approve", "pending", secondOrganizerAuthUserId)));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactly(200, 200);
        assertThat(statusOf(registration)).isEqualTo("approved");
        assertThat(approvalNotifications(List.of(registration))).isOne();
    }

    /** One organizer approves while another rejects, both from the pending list. The first wins; the second is stale. */
    @RepeatedTest(5)
    void anApproveAndARejectAtOnceKeepTheFirstDecision() throws Exception {
        UUID registration = insertRegistration("pending");

        List<MockHttpServletResponse> responses = runAtOnce(List.of(
                review(registration, "approve", "pending", organizerAuthUserId),
                review(registration, "reject", "pending", secondOrganizerAuthUserId)));

        assertThat(responses).extracting(MockHttpServletResponse::getStatus).containsExactlyInAnyOrder(200, 409);
        MockHttpServletResponse winner = responses.get(0).getStatus() == 200 ? responses.get(0) : responses.get(1);
        MockHttpServletResponse loser = winner == responses.get(0) ? responses.get(1) : responses.get(0);
        String decided = objectMapper.readTree(winner.getContentAsString()).path("data").path("status").asText();

        assertThat(objectMapper.readTree(loser.getContentAsString()).path("code").asText()).isEqualTo("STALE_STATE");
        assertThat(statusOf(registration)).isEqualTo(decided);
    }

    @Test
    void aReviewFromAStaleListChangesNothing() throws Exception {
        UUID registration = insertRegistration("pending");
        mockMvc.perform(review(registration, "approve", "pending", organizerAuthUserId)).andExpect(status().isOk());

        mockMvc.perform(review(registration, "waitlist", "pending", secondOrganizerAuthUserId))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value("STALE_STATE"));

        assertThat(statusOf(registration)).isEqualTo("approved");
    }

    @Test
    void aReviewWithoutAnExpectedStatusStillWorks() throws Exception {
        UUID registration = insertRegistration("pending");

        mockMvc.perform(post(reviewPath(registration, "reject")).header("Authorization", bearer(organizerAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("rejected"));
    }

    @Test
    void seventeenApplicationsForSixteenSlotsShowOnlyTheTwoApprovedTeams() throws Exception {
        jdbcTemplate.update("update public.tournaments set max_teams = 16 where id = ?", tournamentId);
        insertRegistration("approved"); // The fixture already includes one approved team.
        insertRegistration("waitlisted");
        for (int index = 0; index < 14; index++) {
            insertRegistration("pending");
        }
        assertOccupiedSlots(2);
    }

    @Test
    void onlyApprovalsFillSlotsAndWaitlistingReopensApplications() throws Exception {
        UUID captain = UUID.randomUUID();
        UUID team = createSoloTeam(captain);
        UUID anotherCaptain = UUID.randomUUID();
        UUID anotherTeam = createSoloTeam(anotherCaptain);
        insertRegistration("pending");
        insertRegistration("waitlisted");
        insertRegistration("rejected");
        UUID application = apply(team, captain, 1);
        assertOccupiedSlots(1);

        mockMvc.perform(review(application, "approve", "pending", organizerAuthUserId)).andExpect(status().isOk());
        assertOccupiedSlots(MAX_TEAMS);
        mockMvc.perform(application(anotherTeam, anotherCaptain)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.message").value("This tournament is full. All team slots are taken."));

        mockMvc.perform(review(application, "waitlist", "approved", organizerAuthUserId)).andExpect(status().isOk());
        assertOccupiedSlots(1);
        apply(anotherTeam, anotherCaptain, 1);
        mockMvc.perform(review(application, "approve", "waitlisted", organizerAuthUserId)).andExpect(status().isOk());
        assertOccupiedSlots(MAX_TEAMS);
    }

    private void assertOccupiedSlots(int expected) throws Exception {
        String slug = jdbcTemplate.queryForObject("select slug from public.tournaments where id = ?", String.class, tournamentId);
        mockMvc.perform(get("/api/public/tournaments").queryParam("search", slug))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items[0].teamCount").value(expected))
                .andExpect(jsonPath("$.data.items[0].registrationsCount").value(expected));
        mockMvc.perform(get("/api/public/tournaments/" + tournamentId))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registrationsCount").value(expected));
        mockMvc.perform(get("/api/organizer/tournaments/" + tournamentId).header("Authorization", bearer(organizerAuthUserId)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.registrationsCount").value(expected));
    }

    @Test
    void rejectionClosesEachAttemptAndOnlyTheCaptainCanReapplyOnce() throws Exception {
        UUID captain = UUID.randomUUID();
        UUID team = createSoloTeam(captain);
        UUID registration = apply(team, captain, 1);
        assertThat(unreadApplications(registration)).isOne();
        mockMvc.perform(review(registration, "reject", "pending", organizerAuthUserId)).andExpect(status().isOk());
        assertThat(unreadApplications(registration)).isZero();
        mockMvc.perform(review(registration, "approve", "rejected", organizerAuthUserId)).andExpect(status().isConflict());
        mockMvc.perform(review(registration, "waitlist", "rejected", organizerAuthUserId)).andExpect(status().isConflict());
        mockMvc.perform(application(team, secondOrganizerAuthUserId)).andExpect(status().isForbidden());

        assertThat(apply(team, captain, 2)).isEqualTo(registration);
        assertThat(unreadApplications(registration)).isOne();
        mockMvc.perform(post(reviewPath(registration, "approve")).header("Authorization", bearer(organizerAuthUserId))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"expectedStatus":"pending", "expectedAttempt":1}
                                """))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value("STALE_STATE"));
        mockMvc.perform(review(registration, "reject", "pending", organizerAuthUserId)).andExpect(status().isOk());
        mockMvc.perform(application(team, captain)).andExpect(status().isConflict());
        assertThat(statusOf(registration)).isEqualTo("rejected");
        assertThat(unreadApplications(registration)).isZero();
    }

    @Test
    void approvalResolvesOnlyItsOwnInboxRequestAndWaitlistedTeamsCanStillBeApproved() throws Exception {
        UUID first = UUID.randomUUID();
        UUID second = UUID.randomUUID();
        UUID a = apply(createSoloTeam(first), first, 1);
        UUID b = apply(createSoloTeam(second), second, 1);
        mockMvc.perform(review(a, "approve", "pending", organizerAuthUserId)).andExpect(status().isOk());
        assertThat(unreadApplications(a)).isZero();
        assertThat(unreadApplications(b)).isOne();
        mockMvc.perform(review(a, "waitlist", "approved", organizerAuthUserId)).andExpect(status().isOk());
        mockMvc.perform(review(a, "approve", "waitlisted", organizerAuthUserId)).andExpect(status().isOk());
        assertThat(statusOf(a)).isEqualTo("approved");
    }

    @Test
    void allPlayersNeedDistinctPositionsAndInvalidRequestsDoNotConsumeAnAttempt() throws Exception {
        UUID captain = UUID.randomUUID();
        UUID team = createSoloTeam(captain);
        jdbcTemplate.update("update public.tournaments set settings = jsonb_build_object('teamSize', 5) where id = ?",
                tournamentId);
        jdbcTemplate.update("""
                insert into public.team_manual_players(team_id, display_name, member_role)
                select ?, pos, pos::public.dotaops_team_member_role
                from unnest(array['carry','mid','offlane','roamer']) pos
                """, team);
        // The captain is support. Roamer plays the same position.
        mockMvc.perform(application(team, captain)).andExpect(status().isBadRequest());
        jdbcTemplate.update("update public.team_manual_players set member_role = null where team_id = ? and display_name = 'roamer'", team);
        mockMvc.perform(application(team, captain)).andExpect(status().isBadRequest());
        assertThat(jdbcTemplate.queryForObject("""
                select count(*) from public.tournament_registrations where tournament_id = ? and team_id = ?
                """, Integer.class, tournamentId, team)).isZero();
        jdbcTemplate.update("""
                update public.team_manual_players set member_role = 'hard_support'
                where team_id = ? and display_name = 'roamer'
                """, team);
        mockMvc.perform(application(team, captain)).andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.attempt").value(1))
                .andExpect(jsonPath("$.data.members.length()").value(5));
    }

    private UUID createSoloTeam(UUID captain) {
        UUID profile = upsertProfile(captain, "player");
        String suffix = uniqueSuffix();
        jdbcTemplate.update("update public.tournaments set settings = jsonb_build_object('teamSize', 1) where id = ?",
                tournamentId);
        UUID team = jdbcTemplate.queryForObject("""
                insert into public.teams (name, slug, captain_profile_id) values (?, ?, ?) returning id
                """, UUID.class, "Solo " + suffix, "solo-" + suffix, profile);
        jdbcTemplate.update("insert into public.team_members (team_id, profile_id) values (?, ?)", team, profile);
        return team;
    }

    private RequestBuilder application(UUID team, UUID actor) throws Exception {
        return post("/api/tournaments/" + tournamentId + "/registrations")
                .header("Authorization", bearer(actor))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"teamId":"%s"}
                        """.formatted(team));
    }

    private UUID apply(UUID team, UUID captain, int attempt) throws Exception {
        var result = mockMvc.perform(application(team, captain))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.attempt").value(attempt))
                .andExpect(jsonPath("$.data.status").value("pending"))
                .andExpect(jsonPath("$.data.members.length()").value(1))
                .andReturn();
        return UUID.fromString(objectMapper.readTree(result.getResponse().getContentAsString()).path("data").path("id").asText());
    }

    private int unreadApplications(UUID registration) {
        return jdbcTemplate.queryForObject("""
                select count(*) from public.notification_outbox
                where type = 'team_application_submitted' and channel = 'in_app'
                  and payload ->> 'registrationId' = ? and read_at is null
                """, Integer.class, registration.toString());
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

    private RequestBuilder review(UUID registrationId, String action, String expectedStatus, UUID reviewer)
            throws Exception {
        return post(reviewPath(registrationId, action))
                .header("Authorization", bearer(reviewer))
                .contentType(MediaType.APPLICATION_JSON)
                .content("""
                        {"expectedStatus": "%s"}
                        """.formatted(expectedStatus));
    }

    private String reviewPath(UUID registrationId, String action) {
        return "/api/organizer/tournaments/%s/registrations/%s/%s".formatted(tournamentId, registrationId, action);
    }

    private UUID insertRegistration(String status) {
        String suffix = uniqueSuffix();
        UUID captainProfileId = upsertProfile(UUID.randomUUID(), "player");
        UUID teamId = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id",
                UUID.class,
                "Review Team " + suffix,
                "review-team-" + suffix);
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (tournament_id, team_id, captain_profile_id, status)
                values (?, ?, ?, ?::public.dotaops_registration_status)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamId,
                captainProfileId,
                status);
    }

    private int approvedCount() {
        return jdbcTemplate.queryForObject(
                """
                select count(*) from public.tournament_registrations
                where tournament_id = ? and status = 'approved'::public.dotaops_registration_status
                """,
                Integer.class,
                tournamentId);
    }

    private String statusOf(UUID registrationId) {
        return jdbcTemplate.queryForObject(
                "select status::text from public.tournament_registrations where id = ?",
                String.class,
                registrationId);
    }

    private int approvalNotifications(List<UUID> registrationIds) {
        int count = 0;
        for (UUID registrationId : registrationIds) {
            count += jdbcTemplate.queryForObject(
                    """
                    select count(*) from public.notification_outbox
                    where type = 'team_application_approved' and payload ->> 'registrationId' = ?
                    """,
                    Integer.class,
                    registrationId.toString());
        }
        return count;
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}

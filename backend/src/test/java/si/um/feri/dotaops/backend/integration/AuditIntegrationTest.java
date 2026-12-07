package si.um.feri.dotaops.backend.integration;

import java.sql.Connection;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import javax.sql.DataSource;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.support.TransactionTemplate;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.common.audit.AuditActor;
import si.um.feri.dotaops.backend.common.audit.AuditContext;
import si.um.feri.dotaops.backend.common.audit.AuditingTransactionManager;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxProcessor;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxWorker;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #155 on Postgres: each audit row names the actor, role, origin and request of the change; background work is the
 * system actor; a rollback leaves no row; secrets are redacted; the actor never crosses to the next transaction on a
 * pooled connection; and the log is append-only.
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
class AuditIntegrationTest extends PostgresIntegrationTestSupport {

    /** Tables whose changes are audited; a table dropped from the audit fails here. */
    private static final List<String> AUDITED_TABLES = List.of(
            "profiles", "teams", "team_members", "team_invitations", "team_join_requests", "team_manual_players",
            "tournaments", "tournament_staff", "tournament_registrations", "tournament_registration_members",
            "tournament_groups", "tournament_group_teams", "matches", "match_slots", "match_games", "match_imports",
            "match_players", "heroes", "notification_outbox");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private NotificationOutboxProcessor notificationOutboxProcessor;

    @Test
    void aPlayerRequestIsAttributedToThePlayerAndTheRequest() throws Exception {
        UUID authUserId = UUID.randomUUID();
        UUID profileId = upsertProfile(authUserId, "player");
        String requestId = "audit-" + uniqueSuffix();

        mockMvc.perform(post("/api/teams")
                        .header("Authorization", bearer(authUserId))
                        .header("X-Request-Id", requestId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"name": "Audit Team %1$s", "slug": "audit-team-%1$s"}
                                """.formatted(uniqueSuffix())))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Request-Id", requestId));

        List<Map<String, Object>> rows = auditRows(requestId);
        assertThat(rows).extracting(row -> row.get("table_name")).contains("public.teams", "public.team_members");
        assertThat(rows).allSatisfy(row -> {
            assertThat(row.get("actor_auth_user_id")).isEqualTo(authUserId);
            assertThat(row.get("actor_profile_id")).isEqualTo(profileId);
            assertThat(row.get("actor_role")).isEqualTo("player");
            assertThat(row.get("actor_origin")).isEqualTo("api");
        });
    }

    @Test
    void organizerAndAdminReviewsAreAttributedToTheirRoles() throws Exception {
        UUID organizerAuthUserId = UUID.randomUUID();
        UUID organizerProfileId = upsertProfile(organizerAuthUserId, "organizer");
        UUID adminAuthUserId = UUID.randomUUID();
        UUID adminProfileId = upsertProfile(adminAuthUserId, "admin");
        UUID tournamentId = insertTournament(organizerProfileId);
        UUID firstRegistration = insertPendingRegistration(tournamentId);
        UUID secondRegistration = insertPendingRegistration(tournamentId);
        String organizerRequest = "audit-org-" + uniqueSuffix();
        String adminRequest = "audit-adm-" + uniqueSuffix();

        mockMvc.perform(post(approvePath(tournamentId, firstRegistration))
                        .header("Authorization", bearer(organizerAuthUserId))
                        .header("X-Request-Id", organizerRequest))
                .andExpect(status().isOk());
        mockMvc.perform(post(approvePath(tournamentId, secondRegistration))
                        .header("Authorization", bearer(adminAuthUserId))
                        .header("X-Request-Id", adminRequest))
                .andExpect(status().isOk());

        assertThat(auditRows(organizerRequest))
                .filteredOn(row -> firstRegistration.equals(row.get("record_id")))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.get("actor_profile_id")).isEqualTo(organizerProfileId);
                    assertThat(row.get("actor_role")).isEqualTo("organizer");
                });
        assertThat(auditRows(adminRequest))
                .filteredOn(row -> secondRegistration.equals(row.get("record_id")))
                .singleElement()
                .satisfies(row -> {
                    assertThat(row.get("actor_profile_id")).isEqualTo(adminProfileId);
                    assertThat(row.get("actor_role")).isEqualTo("admin");
                });
    }

    @Test
    void backgroundWorkIsTheSystemActor() {
        UUID recipient = upsertProfile(UUID.randomUUID(), "player");
        UUID notificationId = jdbcTemplate.queryForObject(
                """
                insert into public.notification_outbox (recipient_profile_id, channel, title, message)
                values (?, 'in_app'::public.dotaops_notification_channel, 'Audit', 'Background delivery')
                returning id
                """,
                UUID.class,
                recipient);

        new NotificationOutboxWorker(notificationOutboxProcessor).poll();

        Map<String, Object> delivered = jdbcTemplate.queryForMap(
                """
                select actor_profile_id, actor_role, actor_origin, actor_label
                from public.audit_log
                where record_id = ? and action = 'update'
                order by created_at desc
                limit 1
                """,
                notificationId);
        assertThat(delivered.get("actor_profile_id")).isNull();
        assertThat(delivered.get("actor_role")).isEqualTo("system");
        assertThat(delivered.get("actor_origin")).isEqualTo("worker");
        assertThat(delivered.get("actor_label")).isEqualTo("notification-outbox-worker");
    }

    @Test
    void aRolledBackChangeLeavesNoAuditRow() {
        UUID teamId = UUID.randomUUID();

        inRolledBackTransaction(() -> jdbcTemplate.update(
                "insert into public.teams (id, name, slug) values (?, ?, ?)",
                teamId,
                "Rolled Back " + uniqueSuffix(),
                "rolled-back-" + uniqueSuffix()));

        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.audit_log where record_id = ?", Integer.class, teamId)).isZero();
    }

    @Test
    void secretsAndRawPayloadsAreRedacted() {
        UUID captain = upsertProfile(UUID.randomUUID(), "player");
        String suffix = uniqueSuffix();
        UUID teamId = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, captain_profile_id) values (?, ?, ?) returning id",
                UUID.class,
                "Redaction " + suffix,
                "redaction-" + suffix,
                captain);
        UUID invitationId = jdbcTemplate.queryForObject(
                """
                insert into public.team_invitations (team_id, inviter_profile_id, invitee_email, token_hash, expires_at)
                values (?, ?, ?, 'secret-hash', now() + interval '7 days')
                returning id
                """,
                UUID.class,
                teamId,
                captain,
                "invitee-" + suffix + "@example.test");

        Map<String, Object> row = jdbcTemplate.queryForMap(
                """
                select new_row->>'token_hash' as token_hash, new_row->>'invitee_email' as invitee_email,
                       new_row->>'team_id' as team_id
                from public.audit_log
                where record_id = ? and action = 'insert'
                """,
                invitationId);
        assertThat(row.get("token_hash")).isEqualTo("[redacted]");
        assertThat(row.get("invitee_email")).isEqualTo("[redacted]");
        assertThat(row.get("team_id")).isEqualTo(teamId.toString());
    }

    /** Every audited column whose name looks like a secret, a contact or a raw payload is redacted. */
    @Test
    void everySensitiveLookingAuditedColumnIsRedacted() {
        List<String> unredacted = jdbcTemplate.queryForList(
                """
                select c.table_name || '.' || c.column_name
                from information_schema.columns c
                where c.table_schema = 'public'
                  and c.table_name = any (?)
                  and c.column_name ~ '(token|email|secret|password|payload|raw|hash|metadata)'
                  and private.audit_snapshot(jsonb_build_object(c.column_name, 'value'))->>c.column_name
                      <> '[redacted]'
                order by 1
                """,
                String.class,
                (Object) AUDITED_TABLES.toArray(String[]::new));

        assertThat(unredacted).isEmpty();
    }

    @Test
    void everyAgreedTableIsAudited() {
        List<String> audited = jdbcTemplate.queryForList(
                """
                select distinct event_object_table
                from information_schema.triggers
                where event_object_schema = 'public' and action_statement ilike '%write_audit_log%'
                """,
                String.class);

        assertThat(audited).containsAll(AUDITED_TABLES);
    }

    /** Two transactions on one physical connection: the second never sees the first one's actor. */
    @Test
    void theActorDoesNotCrossToTheNextTransactionOnTheSameConnection() throws Exception {
        UUID actorProfile = upsertProfile(UUID.randomUUID(), "organizer");
        try (Connection connection = dataSource.getConnection()) {
            SingleConnectionDataSource single = new SingleConnectionDataSource(connection, true);
            JdbcTemplate sameConnection = new JdbcTemplate(single);
            TransactionTemplate transactions = new TransactionTemplate(new AuditingTransactionManager(single));
            UUID first = UUID.randomUUID();
            UUID second = UUID.randomUUID();

            AuditContext.runAs(new AuditActor(null, actorProfile, "organizer", "api", null), () ->
                    transactions.execute(status -> sameConnection.update(
                            "insert into public.teams (id, name, slug) values (?, ?, ?)",
                            first, "Pool First " + uniqueSuffix(), "pool-first-" + uniqueSuffix())));
            String leftOver = sameConnection.queryForObject(
                    "select current_setting('request.dotaops.profile_id', true)", String.class);
            transactions.execute(status -> sameConnection.update(
                    "insert into public.teams (id, name, slug) values (?, ?, ?)",
                    second, "Pool Second " + uniqueSuffix(), "pool-second-" + uniqueSuffix()));

            assertThat(leftOver).as("nothing outlives the transaction").isNullOrEmpty();
            assertThat(actorOf(first)).isEqualTo(actorProfile);
            assertThat(actorOf(second)).isNull();
        }
    }

    @Test
    void theAuditLogIsAppendOnly() {
        UUID recordId = UUID.randomUUID();
        jdbcTemplate.update(
                """
                insert into public.audit_log (table_name, record_id, action, new_row)
                values ('public.teams', ?, 'insert'::public.dotaops_audit_action, '{}'::jsonb)
                """,
                recordId);

        assertThatThrownBy(() -> jdbcTemplate.update(
                "update public.audit_log set table_name = 'public.forged' where record_id = ?", recordId))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> jdbcTemplate.update("delete from public.audit_log where record_id = ?", recordId))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> asServiceRole(() -> jdbcTemplate.update(
                "delete from public.audit_log where record_id = ?", recordId)))
                .isInstanceOf(DataAccessException.class);
        Integer cleaned = inRolledBackTransaction(() -> {
            jdbcTemplate.queryForObject("select set_config('dotaops.audit_maintenance', 'on', true)", String.class);
            return jdbcTemplate.update("delete from public.audit_log where record_id = ?", recordId);
        });

        assertThat(cleaned).as("a deliberate cleanup may delete").isOne();
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.audit_log where record_id = ?", Integer.class, recordId)).isOne();
    }

    private List<Map<String, Object>> auditRows(String correlationId) {
        return jdbcTemplate.queryForList(
                """
                select table_name, record_id, actor_auth_user_id, actor_profile_id, actor_role, actor_origin
                from public.audit_log
                where correlation_id = ?
                """,
                correlationId);
    }

    private UUID actorOf(UUID recordId) {
        return jdbcTemplate.queryForObject(
                "select actor_profile_id from public.audit_log where record_id = ? and action = 'insert'",
                UUID.class,
                recordId);
    }

    private UUID insertTournament(UUID organizerProfileId) {
        String suffix = uniqueSuffix();
        return jdbcTemplate.queryForObject(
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
                "audit-" + suffix,
                "Audit " + suffix,
                organizerProfileId);
    }

    private UUID insertPendingRegistration(UUID tournamentId) {
        String suffix = uniqueSuffix();
        UUID teamId = jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug) values (?, ?) returning id",
                UUID.class,
                "Audit Reg " + suffix,
                "audit-reg-" + suffix);
        return jdbcTemplate.queryForObject(
                """
                insert into public.tournament_registrations (tournament_id, team_id, status)
                values (?, ?, 'pending'::public.dotaops_registration_status)
                returning id
                """,
                UUID.class,
                tournamentId,
                teamId);
    }

    private static String approvePath(UUID tournamentId, UUID registrationId) {
        return "/api/organizer/tournaments/%s/registrations/%s/approve".formatted(tournamentId, registrationId);
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }
}

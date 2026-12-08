package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;
import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.common.audit.AuditContext;
import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.ClaimedNotification;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxProcessor;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxWorker;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxWriter;
import si.um.feri.dotaops.backend.opendota.domain.ClaimedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.MatchImportProcessor;
import si.um.feri.dotaops.backend.opendota.service.MatchImportWorker;
import si.um.feri.dotaops.backend.opendota.service.MatchPayloadSource;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.hasItem;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 44. Razširi backend security, concurrency in recovery teste: a worker that dies leaves nothing stuck. Each test runs
 * the real worker entry points ({@link MatchImportWorker#poll()}, {@link NotificationOutboxWorker#poll()}) in their own
 * transactions, so the claims, leases and audit actor are the ones production uses. A crash is a claim that is never
 * finished, or an exception inside the job; the lease is ended by moving {@code lease_expires_at} into the past, never
 * by waiting.
 */
@SpringBootTest(classes = {BackendApplication.class, WorkerRecoveryIntegrationTest.ScriptConfig.class})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class WorkerRecoveryIntegrationTest extends PostgresIntegrationTestSupport {

    private static final Duration LEASE = Duration.ofMinutes(2);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchImportRepository imports;

    @Autowired
    private MatchImportProcessor importProcessor;

    @Autowired
    private MatchImportWorkerProperties importProperties;

    @Autowired
    private ScriptedPayloadSource payloads;

    @Autowired
    private NotificationOutboxWriter writer;

    @Autowired
    private NotificationOutboxRepository outbox;

    @Autowired
    private NotificationOutboxProcessor outboxProcessor;

    @Autowired
    private PlatformTransactionManager transactionManager;

    private UUID requesterProfileId;
    private UUID recipientAuthUserId;
    private UUID recipientProfileId;

    @BeforeEach
    void seed() {
        requesterProfileId = upsertProfile(UUID.randomUUID(), "player");
        recipientAuthUserId = UUID.randomUUID();
        recipientProfileId = upsertProfile(recipientAuthUserId, "player");
        // Rows other test classes queued would otherwise fill the claim batches these tests inspect.
        while (outboxProcessor.processQueued().processedCount() > 0) {
            // keep draining
        }
    }

    @Test
    void anImportLeftByAWorkerThatDiedAfterItsClaimIsFinishedByTheNextRun() {
        String dotaMatchId = numericDotaMatchId();
        UUID importId = queueFirst(dotaMatchId);
        ClaimedMatchImport dead = AuditContext.runAsSystem("match-import-worker",
                () -> imports.claimNext(LEASE, importProperties.maxAttempts()).orElseThrow());
        assertThat(dead.id()).isEqualTo(importId);

        poll();
        assertThat(statusOf(importId)).as("a live lease keeps the import with its worker").isEqualTo("processing");
        assertThat(attemptsOf(importId)).isOne();

        endLease(importId);
        payloads.serve(dotaMatchId, payload(dotaMatchId));
        poll();

        MatchImport finished = imports.findById(importId).orElseThrow();
        assertThat(finished.status()).isEqualTo(MatchImportStatus.READY);
        assertThat(attemptsOf(importId)).isEqualTo(2);
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.match_players where match_import_id = ?", Integer.class, importId))
                .isEqualTo(10);
        assertThat(imports.failClaim(importId, dead.claimToken(), OpenDotaErrorCode.PROVIDER_TIMEOUT, "Late."))
                .as("the dead worker's token can no longer change the import")
                .isEmpty();
        assertThat(statusOf(importId)).isEqualTo("ready");
        assertThat(actorsThatFinished(importId)).isNotEmpty().containsOnly("system/worker/match-import-worker");
    }

    @Test
    void aWorkerThatCrashesInsideTheJobSurvivesAndTheImportIsReclaimedWhenTheLeaseEnds() {
        String dotaMatchId = numericDotaMatchId();
        UUID importId = queueFirst(dotaMatchId);
        payloads.crash(dotaMatchId);

        poll();
        assertThat(statusOf(importId)).isEqualTo("processing");
        assertThat(imports.claimNext(LEASE, importProperties.maxAttempts()))
                .as("nobody takes the import while the crashed attempt's lease runs")
                .isEmpty();

        endLease(importId);
        payloads.serve(dotaMatchId, payload(dotaMatchId));
        poll();

        assertThat(statusOf(importId)).isEqualTo("ready");
        assertThat(attemptsOf(importId)).isEqualTo(2);
        assertThat(eventMessagesOf(importId)).contains("Processing started (attempt 1).", "Processing started (attempt 2).");
    }

    @Test
    void anImportThatKeepsCrashingItsWorkerFailsAtTheAttemptCapInsteadOfStayingStuck() {
        String dotaMatchId = numericDotaMatchId();
        UUID importId = queueFirst(dotaMatchId);
        payloads.crash(dotaMatchId);
        int cap = importProperties.maxAttempts();

        for (int attempt = 1; attempt <= cap; attempt++) {
            poll();
            assertThat(attemptsOf(importId)).isEqualTo(attempt);
            assertThat(statusOf(importId)).isEqualTo("processing");
            endLease(importId);
        }
        poll();

        MatchImport failed = imports.findById(importId).orElseThrow();
        assertThat(failed.status()).isEqualTo(MatchImportStatus.ERROR);
        assertThat(failed.errorCode()).isEqualTo(OpenDotaErrorCode.PROCESSING_ABANDONED);
        assertThat(attemptsOf(importId)).isEqualTo(cap);
        assertThat(imports.claimNext(LEASE, cap)).isEmpty();
    }

    @Test
    void aNotificationLeftByAWorkerThatDiedIsDeliveredOnceByTheNextRun() {
        UUID id = asBackend(() -> writer.enqueue(command("dead-worker"))).orElseThrow().id();
        ClaimedNotification dead = outbox.claimDue(50, LEASE).stream()
                .filter(claim -> claim.notification().id().equals(id))
                .findFirst()
                .orElseThrow();

        new NotificationOutboxWorker(outboxProcessor).poll();
        assertThat(outboxStatusOf(id)).as("a live lease keeps the row with its worker").isEqualTo("processing");

        jdbcTemplate.update(
                "update public.notification_outbox set lease_expires_at = now() - interval '1 second' where id = ?", id);
        new NotificationOutboxWorker(outboxProcessor).poll();

        assertThat(outboxStatusOf(id)).isEqualTo("delivered");
        assertThat(outbox.completeClaim(id, dead.claimToken())).as("the dead worker cannot finish it again").isFalse();
    }

    /** The outbox row commits and rolls back with the change it announces; only a committed one reaches the inbox. */
    @Test
    void aCommittedChangeIsDeliveredAndShownWhileARolledBackOneLeavesNothingToDeliver() throws Exception {
        String suffix = uniqueSuffix();
        UUID committedTeam = UUID.randomUUID();
        UUID rolledBackTeam = UUID.randomUUID();

        new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
            insertTeam(committedTeam, "Committed " + suffix);
            writer.enqueue(command("committed-" + suffix));
        });
        try {
            new TransactionTemplate(transactionManager).executeWithoutResult(status -> {
                insertTeam(rolledBackTeam, "Rolled back " + suffix);
                writer.enqueue(command("rolled-back-" + suffix));
                throw new IllegalStateException("The change failed after the notification was queued.");
            });
        } catch (IllegalStateException expected) {
            // the transaction rolled back
        }

        new NotificationOutboxWorker(outboxProcessor).poll();

        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from public.teams where id in (?, ?)", Integer.class, committedTeam, rolledBackTeam))
                .isOne();
        assertThat(jdbcTemplate.queryForList(
                "select status::text from public.notification_outbox where recipient_profile_id = ?",
                String.class,
                recipientProfileId)).containsExactly("delivered");
        mockMvc.perform(get("/api/me/notifications/inbox").param("size", "10")
                        .header("Authorization", "Bearer " + SupabaseJwtTestSupport.token(recipientAuthUserId, Instant.now())))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items.length()").value(1))
                .andExpect(jsonPath("$.data.items[*].title").value(hasItem("Recovery committed-" + suffix)))
                .andExpect(jsonPath("$.data.items[*].title").value(not(hasItem("Recovery rolled-back-" + suffix))));
    }

    /** Queues an import ahead of every other due one and parks the rest, so the worker's next claim is this one. */
    private UUID queueFirst(String dotaMatchId) {
        UUID importId = imports.createQueued(dotaMatchId, requesterProfileId).id();
        jdbcTemplate.update(
                """
                update public.match_imports
                set next_attempt_at = now() + interval '1 day',
                    lease_expires_at = case when status = 'processing' then now() + interval '1 day' end
                where id <> ?
                  and status in ('queued', 'processing')
                """,
                importId);
        jdbcTemplate.update(
                "update public.match_imports set next_attempt_at = now() - interval '1 day' where id = ?", importId);
        return importId;
    }

    /** One run of the import worker, as the scheduler starts it, claiming one import at a time. */
    private void poll() {
        MatchImportWorkerProperties oneAtATime = new MatchImportWorkerProperties(
                true,
                importProperties.pollInterval(),
                1,
                importProperties.lease(),
                importProperties.maxAttempts(),
                importProperties.retryBackoff(),
                importProperties.maxRetryBackoff(),
                importProperties.minRequestInterval());
        new MatchImportWorker(importProcessor, oneAtATime).poll();
    }

    private void endLease(UUID importId) {
        jdbcTemplate.update(
                "update public.match_imports set lease_expires_at = now() - interval '1 second' where id = ?", importId);
    }

    private String statusOf(UUID importId) {
        return jdbcTemplate.queryForObject(
                "select status::text from public.match_imports where id = ?", String.class, importId);
    }

    private int attemptsOf(UUID importId) {
        return jdbcTemplate.queryForObject(
                "select attempt_count from public.match_imports where id = ?", Integer.class, importId);
    }

    private List<String> eventMessagesOf(UUID importId) {
        return jdbcTemplate.queryForList(
                "select message from public.match_import_events where match_import_id = ? order by created_at, id",
                String.class,
                importId);
    }

    /** Role, origin and label of the audit rows that moved the import to ready. */
    private List<String> actorsThatFinished(UUID importId) {
        return jdbcTemplate.queryForList(
                """
                select concat_ws('/', actor_role, actor_origin, actor_label)
                from public.audit_log
                where table_name = 'public.match_imports'
                  and record_id = ?
                  and action = 'update'
                  and new_row ->> 'status' = 'ready'
                """,
                String.class,
                importId);
    }

    private String outboxStatusOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "select status::text from public.notification_outbox where id = ?", String.class, id);
    }

    private void insertTeam(UUID id, String name) {
        jdbcTemplate.update(
                "insert into public.teams (id, name, slug) values (?, ?, ?)",
                id,
                name,
                "recovery-" + id.toString().substring(0, 8));
    }

    private CreateNotificationCommand command(String eventKey) {
        return new CreateNotificationCommand(
                recipientProfileId,
                NotificationType.SYSTEM,
                NotificationChannel.IN_APP,
                "Recovery " + eventKey,
                "Worker recovery integration test.",
                Map.of("event", eventKey),
                null,
                "test:recovery:" + eventKey);
    }

    private static String numericDotaMatchId() {
        return Long.toString(ThreadLocalRandom.current().nextLong(8_000_000_000L, 9_000_000_000_000L));
    }

    private static String payload(String dotaMatchId) {
        StringBuilder players = new StringBuilder();
        for (int slot = 0; slot < 10; slot++) {
            int playerSlot = slot < 5 ? slot : 128 + slot - 5;
            if (slot > 0) {
                players.append(',');
            }
            players.append("""
                    {"account_id": %d, "player_slot": %d, "hero_id": %d, "kills": 3, "deaths": 2, "assists": 5}
                    """.formatted(ThreadLocalRandom.current().nextLong(1_000_000L, 4_000_000_000L), playerSlot, slot + 1));
        }
        return """
                {"match_id": %s, "duration": 2100, "start_time": 1780000000, "radiant_win": true, "players": [%s]}
                """.formatted(dotaMatchId, players);
    }

    @TestConfiguration
    static class ScriptConfig {

        @Bean
        @Primary
        ScriptedPayloadSource scriptedPayloadSource(OpenDotaClient openDotaClient) {
            return new ScriptedPayloadSource(openDotaClient);
        }
    }

    /** Serves canned JSON through the real parser, or dies the way a crashing worker would. */
    static class ScriptedPayloadSource implements MatchPayloadSource {

        private final OpenDotaClient openDotaClient;
        private final Map<String, String> bodies = new ConcurrentHashMap<>();

        ScriptedPayloadSource(OpenDotaClient openDotaClient) {
            this.openDotaClient = openDotaClient;
        }

        void serve(String dotaMatchId, String body) {
            bodies.put(dotaMatchId, body);
        }

        void crash(String dotaMatchId) {
            bodies.remove(dotaMatchId);
        }

        @Override
        public FetchedMatchPayload fetch(long dotaMatchId) {
            String body = bodies.get(Long.toString(dotaMatchId));
            if (body == null) {
                throw new IllegalStateException("The worker died while fetching match " + dotaMatchId + ".");
            }
            var match = openDotaClient.parseMatch(dotaMatchId, body);
            return new FetchedMatchPayload(match, PayloadProvenance.live(match));
        }
    }
}

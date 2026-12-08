package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ThreadLocalRandom;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.MDC;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.common.audit.AuditContext;
import si.um.feri.dotaops.backend.common.observability.CorrelationContext;
import si.um.feri.dotaops.backend.common.observability.QueueMetrics;
import si.um.feri.dotaops.backend.config.MainObservabilitySettings;
import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.config.properties.ObservabilityProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxProcessor;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxWorker;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxWriter;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.MatchImportProcessor;
import si.um.feri.dotaops.backend.opendota.service.MatchImportWorker;
import si.um.feri.dotaops.backend.opendota.service.MatchPayloadSource;
import si.um.feri.dotaops.backend.opendota.service.OpenDotaClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * 46. Uvedi observability, health, metrics in SLO (#184), against Postgres: a request id follows queued work into the
 * worker's log context and audit rows, a job without a request gets its own run id, and the queue gauges the alerts
 * read show stuck, waiting and failed work.
 */
@SpringBootTest(classes = {BackendApplication.class, ObservabilityIntegrationTest.ScriptConfig.class})
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@ContextConfiguration(initializers = MainObservabilitySettings.class)
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.observability.metrics-scrape-token=" + ObservabilityIntegrationTest.SCRAPE_TOKEN,
        "dotaops.observability.queue-snapshot-ttl=0s",
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class ObservabilityIntegrationTest extends PostgresIntegrationTestSupport {

    static final String SCRAPE_TOKEN = "integration-scrape-token-0123456789";

    private static final Pattern OUTBOX_RUN_ID = Pattern.compile("notification-outbox-worker-[0-9a-f]{8}");
    private static final Pattern IMPORT_RUN_ID = Pattern.compile("match-import-worker-[0-9a-f]{8}");

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private MatchImportRepository imports;

    @Autowired
    private MatchImportProcessor importProcessor;

    @Autowired
    private MatchImportWorkerProperties importProperties;

    @Autowired
    private RecordingPayloadSource payloads;

    @Autowired
    private NotificationOutboxWriter writer;

    @Autowired
    private NotificationOutboxProcessor outboxProcessor;

    @Test
    void aRequestIdFollowsTheImportIntoTheWorkerAndItsAuditRows() throws Exception {
        UUID adminAuthUserId = UUID.randomUUID();
        upsertProfile(adminAuthUserId, "admin");
        String requestId = "it-request-" + uniqueSuffix();
        String dotaMatchId = numericDotaMatchId();

        mockMvc.perform(post("/api/match-imports")
                        .header("Authorization", "Bearer " + SupabaseJwtTestSupport.token(adminAuthUserId, Instant.now()))
                        .header("X-Request-Id", requestId)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"dotaMatchId\":\"" + dotaMatchId + "\"}"))
                .andExpect(status().isCreated())
                .andExpect(header().string("X-Request-Id", requestId));

        UUID importId = jdbcTemplate.queryForObject(
                "select id from public.match_imports where dota_match_id = ?", UUID.class, dotaMatchId);
        assertThat(jdbcTemplate.queryForObject(
                "select correlation_id from public.match_imports where id = ?", String.class, importId))
                .isEqualTo(requestId);

        parkEveryOtherImport(importId);
        payloads.serve(dotaMatchId, payload(dotaMatchId));
        pollImportWorker();

        assertThat(jdbcTemplate.queryForObject(
                "select status::text from public.match_imports where id = ?", String.class, importId))
                .isEqualTo("ready");
        assertThat(payloads.contextOf(dotaMatchId))
                .as("the worker logs under the request id while it processes the import")
                .containsEntry(AuditContext.CORRELATION_ID, requestId)
                .containsEntry("importId", importId.toString())
                .containsEntry(CorrelationContext.JOB, "match-import-worker");
        assertThat(auditCorrelationIds("public.match_imports", importId, "insert"))
                .as("the request's own audit row")
                .containsExactly(requestId);
        assertThat(auditCorrelationIds("public.match_imports", importId, "match-import-worker", "processing"))
                .as("the claim belongs to the worker run, which claims for no single request")
                .singleElement()
                .satisfies(correlationId -> assertThat(correlationId).matches(IMPORT_RUN_ID));
        assertThat(auditCorrelationIds("public.match_imports", importId, "match-import-worker", "ready"))
                .as("the work on the import carries the request id of the request that queued it")
                .containsExactly(requestId);
    }

    @Test
    void aNotificationQueuedInARequestIsDeliveredUnderThatRequestsId() {
        UUID recipient = upsertProfile(UUID.randomUUID(), "player");
        String requestId = "it-notify-" + uniqueSuffix();
        UUID id = CorrelationContext.runWith(requestId, Map.of(),
                () -> asBackend(() -> writer.enqueue(command(recipient, "request-" + requestId))).orElseThrow().id());

        drainOutbox();

        assertThat(outboxStatusOf(id)).isEqualTo("delivered");
        assertThat(jdbcTemplate.queryForObject(
                "select correlation_id from public.notification_outbox where id = ?", String.class, id))
                .isEqualTo(requestId);
        assertThat(auditCorrelationIds("public.notification_outbox", id, "notification-outbox-worker", "delivered"))
                .containsExactly(requestId);
    }

    @Test
    void workQueuedWithoutARequestIsDeliveredUnderTheJobsOwnRunId() {
        UUID recipient = upsertProfile(UUID.randomUUID(), "player");
        MDC.remove(AuditContext.CORRELATION_ID);
        UUID id = asBackend(() -> writer.enqueue(command(recipient, "background-" + uniqueSuffix()))).orElseThrow().id();
        assertThat(jdbcTemplate.queryForObject(
                "select correlation_id from public.notification_outbox where id = ?", String.class, id))
                .isNull();

        drainOutbox();

        assertThat(outboxStatusOf(id)).isEqualTo("delivered");
        assertThat(auditCorrelationIds("public.notification_outbox", id, "notification-outbox-worker", "delivered"))
                .singleElement()
                .satisfies(correlationId -> assertThat(correlationId).matches(OUTBOX_RUN_ID));
    }

    @Test
    void theQueueGaugesShowStuckWaitingAndFailedWork() throws Exception {
        QueueMetrics metrics = new QueueMetrics(jdbcTemplate, new ObservabilityProperties("", Duration.ZERO));
        UUID requester = upsertProfile(UUID.randomUUID(), "player");
        UUID recipient = upsertProfile(UUID.randomUUID(), "player");
        Map<String, Double> before = gauges(metrics);

        UUID stuckImport = imports.createQueued(numericDotaMatchId(), requester).id();
        UUID waitingImport = imports.createQueued(numericDotaMatchId(), requester).id();
        UUID failedImport = imports.createQueued(numericDotaMatchId(), requester).id();
        UUID stuckNotification = asBackend(() -> writer.enqueue(command(recipient, "stuck-" + uniqueSuffix())))
                .orElseThrow().id();
        try {
            jdbcTemplate.update(
                    """
                    update public.match_imports
                    set status = 'processing', attempt_count = 1, locked_at = now() - interval '20 minutes',
                        lease_expires_at = now() - interval '10 minutes'
                    where id = ?
                    """,
                    stuckImport);
            jdbcTemplate.update(
                    "update public.match_imports set next_attempt_at = now() - interval '2 hours' where id = ?",
                    waitingImport);
            jdbcTemplate.update(
                    """
                    update public.match_imports
                    set status = 'error', attempt_count = 1, error_code = 'RATE_LIMITED',
                        error_message = 'OpenDota rate limit.', completed_at = now()
                    where id = ?
                    """,
                    failedImport);
            jdbcTemplate.update(
                    """
                    update public.notification_outbox
                    set status = 'processing', lease_expires_at = now() - interval '10 minutes'
                    where id = ?
                    """,
                    stuckNotification);

            Map<String, Double> after = gauges(metrics);

            assertThat(after.get("imports.stuck")).isEqualTo(before.get("imports.stuck") + 1);
            assertThat(after.get("imports.oldestDue")).isGreaterThanOrEqualTo(7200);
            assertThat(after.get("imports.failed.RATE_LIMITED")).isEqualTo(before.get("imports.failed.RATE_LIMITED") + 1);
            assertThat(after.get("notifications.stuck")).isEqualTo(before.get("notifications.stuck") + 1);

            String scrape = mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + SCRAPE_TOKEN))
                    .andExpect(status().isOk())
                    .andReturn().getResponse().getContentAsString();
            assertThat(sample(scrape, "dotaops_imports_stuck")).isGreaterThanOrEqualTo(1);
            assertThat(sample(scrape, "dotaops_notifications_stuck")).isGreaterThanOrEqualTo(1);
            assertThat(sample(scrape, "dotaops_imports_oldest_due_age_seconds")).isGreaterThanOrEqualTo(7200);
            assertThat(scrape).contains("dotaops_imports_failed_recent{application=\"dotaops-backend\",error_code=\"RATE_LIMITED\"}");
        } finally {
            // Nothing of this test may be left for another test's worker run to claim.
            jdbcTemplate.update(
                    """
                    update public.match_imports
                    set status = 'error', error_code = coalesce(error_code, 'PROCESSING_ABANDONED'),
                        error_message = coalesce(error_message, 'Observability test row.'),
                        lease_expires_at = null, completed_at = coalesce(completed_at, now())
                    where id in (?, ?, ?)
                    """,
                    stuckImport, waitingImport, failedImport);
            jdbcTemplate.update(
                    "update public.notification_outbox set status = 'cancelled', lease_expires_at = null where id = ?",
                    stuckNotification);
        }
    }

    @Test
    void everyMetricTheAlertsAndTheDashboardReadIsExported() throws Exception {
        mockMvc.perform(get("/api/health")).andExpect(status().isOk());
        mockMvc.perform(post("/api/client-errors")
                        .with(request -> {
                            request.setRemoteAddr("198.51.100.40");
                            return request;
                        })
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"unhandledrejection\",\"message\":\"Contract check\"}"))
                .andExpect(status().isAccepted());
        String scrape = mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + SCRAPE_TOKEN))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        for (String metric : ObservabilityContract.METRICS) {
            assertThat(scrape).as(metric).containsPattern("(?m)^" + Pattern.quote(metric) + "[{ ]");
        }
        assertThat(scrape)
                .as("the latency SLO reads the 1 s bucket")
                .containsPattern("(?m)^http_server_requests_seconds_bucket\\{[^}]*le=\"1\\.0\"");
    }

    private void parkEveryOtherImport(UUID importId) {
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
                "update public.match_imports set next_attempt_at = now() - interval '1 minute' where id = ?", importId);
    }

    private void pollImportWorker() {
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

    private void drainOutbox() {
        NotificationOutboxWorker worker = new NotificationOutboxWorker(outboxProcessor);
        for (int run = 0; run < 20; run++) {
            worker.poll();
            Integer due = jdbcTemplate.queryForObject(
                    "select count(*) from public.notification_outbox where status = 'queued' and next_attempt_at <= now()",
                    Integer.class);
            if (due == null || due == 0) {
                return;
            }
        }
    }

    private List<String> auditCorrelationIds(String table, UUID recordId, String action) {
        return jdbcTemplate.queryForList(
                """
                select correlation_id from public.audit_log
                where table_name = ? and record_id = ? and action::text = ?
                order by created_at, id
                """,
                String.class,
                table, recordId, action);
    }

    /** The correlation ids of the audit rows in which {@code worker} moved the row to {@code status}. */
    private List<String> auditCorrelationIds(String table, UUID recordId, String worker, String status) {
        return jdbcTemplate.queryForList(
                """
                select correlation_id from public.audit_log
                where table_name = ? and record_id = ? and action = 'update' and actor_label = ?
                  and new_row ->> 'status' = ?
                order by created_at, id
                """,
                String.class,
                table, recordId, worker, status);
    }

    private String outboxStatusOf(UUID id) {
        return jdbcTemplate.queryForObject(
                "select status::text from public.notification_outbox where id = ?", String.class, id);
    }

    private static Map<String, Double> gauges(QueueMetrics metrics) {
        io.micrometer.core.instrument.simple.SimpleMeterRegistry registry =
                new io.micrometer.core.instrument.simple.SimpleMeterRegistry();
        metrics.bindTo(registry);
        Map<String, Double> values = new ConcurrentHashMap<>();
        values.put("imports.stuck", registry.get("dotaops.imports.stuck").gauge().value());
        values.put("imports.oldestDue", registry.get("dotaops.imports.oldest.due.age").gauge().value());
        values.put("imports.failed.RATE_LIMITED",
                registry.get("dotaops.imports.failed.recent").tag("error_code", "RATE_LIMITED").gauge().value());
        values.put("notifications.stuck", registry.get("dotaops.notifications.stuck").gauge().value());
        assertThat(values.values()).as("the snapshot was read").noneMatch(value -> value.isNaN());
        return values;
    }

    private static double sample(String scrape, String metric) {
        Matcher matcher = Pattern.compile("(?m)^" + Pattern.quote(metric) + "\\{[^}]*} ([0-9.eE+-]+)$").matcher(scrape);
        assertThat(matcher.find()).as(metric + " in the scrape").isTrue();
        return Double.parseDouble(matcher.group(1));
    }

    private static CreateNotificationCommand command(UUID recipient, String eventKey) {
        return new CreateNotificationCommand(
                recipient,
                NotificationType.SYSTEM,
                NotificationChannel.IN_APP,
                "Observability " + eventKey,
                "Observability integration test.",
                Map.of("event", eventKey),
                null,
                "test:observability:" + eventKey);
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
        RecordingPayloadSource recordingPayloadSource(OpenDotaClient openDotaClient) {
            return new RecordingPayloadSource(openDotaClient);
        }
    }

    /** Serves canned JSON through the real parser and remembers the log context the worker fetched it in. */
    static class RecordingPayloadSource implements MatchPayloadSource {

        private final OpenDotaClient openDotaClient;
        private final Map<String, String> bodies = new ConcurrentHashMap<>();
        private final Map<String, Map<String, String>> contexts = new ConcurrentHashMap<>();

        RecordingPayloadSource(OpenDotaClient openDotaClient) {
            this.openDotaClient = openDotaClient;
        }

        void serve(String dotaMatchId, String body) {
            bodies.put(dotaMatchId, body);
        }

        Map<String, String> contextOf(String dotaMatchId) {
            return contexts.getOrDefault(dotaMatchId, Map.of());
        }

        @Override
        public FetchedMatchPayload fetch(long dotaMatchId) {
            String key = Long.toString(dotaMatchId);
            Map<String, String> context = MDC.getCopyOfContextMap();
            contexts.put(key, context == null ? Map.of() : context);
            String body = bodies.get(key);
            if (body == null) {
                throw new IllegalStateException("No payload for match " + dotaMatchId + ".");
            }
            var match = openDotaClient.parseMatch(dotaMatchId, body);
            return new FetchedMatchPayload(match, PayloadProvenance.live(match));
        }
    }
}

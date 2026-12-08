package si.um.feri.dotaops.backend.common.observability;

import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import si.um.feri.dotaops.backend.common.audit.AuditContext;

import static org.assertj.core.api.Assertions.assertThat;

class CorrelationContextTest {

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void runWithSetsTheIdAndAttributesAndPutsBackThePreviousContext() {
        MDC.put(AuditContext.CORRELATION_ID, "request-1234");
        MDC.put("importId", "old");

        String seen = CorrelationContext.runWith("queued-request-5678", Map.of("importId", "new"),
                () -> MDC.get(AuditContext.CORRELATION_ID) + "|" + MDC.get("importId"));

        assertThat(seen).isEqualTo("queued-request-5678|new");
        assertThat(MDC.get(AuditContext.CORRELATION_ID)).isEqualTo("request-1234");
        assertThat(MDC.get("importId")).isEqualTo("old");
    }

    @Test
    void runWithKeepsTheCurrentIdWhenTheStoredOneIsMissingOrMalformed() {
        MDC.put(AuditContext.CORRELATION_ID, "worker-run-1234");

        assertThat(CorrelationContext.runWith(null, Map.of(), () -> MDC.get(AuditContext.CORRELATION_ID)))
                .isEqualTo("worker-run-1234");
        assertThat(CorrelationContext.runWith("bad id\nwith newline", Map.of(),
                () -> MDC.get(AuditContext.CORRELATION_ID)))
                .isEqualTo("worker-run-1234");
    }

    @Test
    void runWithRemovesKeysThatWereNotThereBefore() {
        CorrelationContext.runWith("queued-request-5678", Map.of("notificationId", "n-1"), () -> null);

        assertThat(MDC.get(AuditContext.CORRELATION_ID)).isNull();
        assertThat(MDC.get("notificationId")).isNull();
    }

    @Test
    void runWithRestoresTheContextWhenTheWorkThrows() {
        MDC.put(AuditContext.CORRELATION_ID, "request-1234");
        try {
            CorrelationContext.runWith("queued-request-5678", Map.of(), () -> {
                throw new IllegalStateException("boom");
            });
        } catch (IllegalStateException expected) {
            // the context must be back either way
        }
        assertThat(MDC.get(AuditContext.CORRELATION_ID)).isEqualTo("request-1234");
    }

    @Test
    void aJobOutsideARequestGetsItsOwnRunId() throws Exception {
        AtomicReference<String> runId = new AtomicReference<>();
        AtomicReference<String> job = new AtomicReference<>();
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> CorrelationContext.runJob("match-import-worker", () -> {
                runId.set(MDC.get(AuditContext.CORRELATION_ID));
                job.set(MDC.get(CorrelationContext.JOB));
                return null;
            })).get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }

        assertThat(runId.get()).matches("match-import-worker-[0-9a-f]{8}");
        assertThat(CorrelationContext.VALID_ID.matcher(runId.get()).matches()).isTrue();
        assertThat(job.get()).isEqualTo("match-import-worker");
    }

    @Test
    void aJobInsideARequestKeepsTheRequestId() {
        MDC.put(AuditContext.CORRELATION_ID, "request-1234");

        String seen = CorrelationContext.runJob("recent-match-import", () -> MDC.get(AuditContext.CORRELATION_ID));

        assertThat(seen).isEqualTo("request-1234");
        assertThat(MDC.get(CorrelationContext.JOB)).isNull();
    }

    @Test
    void runIdsAreSafeForAnyJobLabel() {
        assertThat(CorrelationContext.newJobRunId("Storage Cleanup/Nightly")).matches("storage-cleanup-nightly-[0-9a-f]{8}");
        assertThat(CorrelationContext.newJobRunId(null)).matches("job-[0-9a-f]{8}");
        assertThat(CorrelationContext.newJobRunId("x".repeat(80))).hasSize(59);
    }

    @Test
    void currentIgnoresIdsThatMayNotBeStored() {
        MDC.put(AuditContext.CORRELATION_ID, "short");
        assertThat(CorrelationContext.current()).isEmpty();
        MDC.put(AuditContext.CORRELATION_ID, "a-valid.request_id-1");
        assertThat(CorrelationContext.current()).contains("a-valid.request_id-1");
    }
}

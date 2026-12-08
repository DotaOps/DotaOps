package si.um.feri.dotaops.backend.common.observability;

import java.util.HashMap;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.slf4j.MDC;

import si.um.feri.dotaops.backend.common.audit.AuditContext;

/**
 * The log context that links a request to the work it causes (46. Uvedi observability, health, metrics in SLO, #184).
 * {@link si.um.feri.dotaops.backend.common.audit.CorrelationIdFilter} puts the request id into the MDC; a background
 * job gets its own run id; a queued import or notification stores the id of the request that queued it, and the
 * worker restores that id while it processes the row. {@code AuditingTransactionManager} reads the same MDC key, so
 * audit rows carry it too.
 */
public final class CorrelationContext {

    /** The shape {@code X-Request-Id} and the queue columns accept. */
    public static final Pattern VALID_ID = Pattern.compile("^[A-Za-z0-9._-]{8,64}$");
    public static final String JOB = "job";

    private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9._-]+");

    private CorrelationContext() {
    }

    /** The current request or job id, when it has a shape that may be stored with queued work. */
    public static Optional<String> current() {
        return AuditContext.correlationId().filter(id -> VALID_ID.matcher(id).matches());
    }

    /** A new run id for a background job, such as {@code match-import-worker-3f2a9c1e}. */
    public static String newJobRunId(String job) {
        String prefix = UNSAFE.matcher(job == null ? "job" : job.toLowerCase(Locale.ROOT)).replaceAll("-");
        if (prefix.length() > 50) {
            prefix = prefix.substring(0, 50);
        }
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }

    /**
     * Runs {@code work} with {@code correlationId} (kept when null or malformed) and {@code attributes} in the MDC, then
     * puts back what was there before.
     */
    public static <T> T runWith(String correlationId, Map<String, String> attributes, Supplier<T> work) {
        Map<String, String> changes = new HashMap<>(attributes);
        if (correlationId != null && VALID_ID.matcher(correlationId).matches()) {
            changes.put(AuditContext.CORRELATION_ID, correlationId);
        }
        Map<String, String> previous = new HashMap<>();
        changes.forEach((key, value) -> {
            previous.put(key, MDC.get(key));
            MDC.put(key, value);
        });
        try {
            return work.get();
        } finally {
            previous.forEach((key, value) -> {
                if (value == null) {
                    MDC.remove(key);
                } else {
                    MDC.put(key, value);
                }
            });
        }
    }

    /**
     * Runs a background job in its own context: a new run id unless the thread already has a request id, and the job's
     * name under {@value #JOB}.
     */
    public static <T> T runJob(String job, Supplier<T> work) {
        String runId = current().isPresent() ? null : newJobRunId(job);
        return runWith(runId, Map.of(JOB, job), work);
    }
}

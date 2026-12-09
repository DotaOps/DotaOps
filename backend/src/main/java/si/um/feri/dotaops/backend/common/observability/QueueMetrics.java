package si.um.feri.dotaops.backend.common.observability;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.ToDoubleFunction;

import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.config.properties.ObservabilityProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;

/**
 * Gauges of the import queue and the notification outbox (46. Uvedi observability, health, metrics in SLO, #184),
 * read from the database, so every backend instance reports the same numbers and a dead worker shows up as growing
 * age. One snapshot of both tables serves all gauges for {@code dotaops.observability.queue-snapshot-ttl}. If the
 * snapshot fails, the gauges report NaN until the database answers again. Names and meaning: docs/reference/observability.md.
 */
@Component
public class QueueMetrics implements MeterBinder {

    /** A processing row whose lease ended this long ago has no worker taking it back: the workers are down. */
    static final Duration STUCK_AFTER = Duration.ofMinutes(2);
    /** The window of the recent-outcome gauges. */
    static final Duration RECENT = Duration.ofHours(1);
    static final String UNKNOWN_ERROR_CODE = "UNKNOWN";

    private static final Logger LOGGER = LoggerFactory.getLogger(QueueMetrics.class);
    private static final Duration FAILURE_LOG_INTERVAL = Duration.ofMinutes(5);

    private final JdbcTemplate jdbcTemplate;
    private final Duration ttl;
    private final Clock clock;

    private Snapshot snapshot = Snapshot.unavailable();
    private Instant takenAt = Instant.MIN;
    private Instant lastFailureLog = Instant.MIN;

    @Autowired
    public QueueMetrics(JdbcTemplate jdbcTemplate, ObservabilityProperties properties) {
        this(jdbcTemplate, properties.queueSnapshotTtl(), Clock.systemUTC());
    }

    QueueMetrics(JdbcTemplate jdbcTemplate, Duration ttl, Clock clock) {
        this.jdbcTemplate = jdbcTemplate;
        this.ttl = ttl;
        this.clock = clock;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        gauge(registry, "dotaops.imports.queue", "Imports waiting or being processed.", "state", "due",
                s -> s.imports.due);
        gauge(registry, "dotaops.imports.queue", "Imports waiting or being processed.", "state", "scheduled",
                s -> s.imports.scheduled);
        gauge(registry, "dotaops.imports.queue", "Imports waiting or being processed.", "state", "processing",
                s -> s.imports.processing);
        gauge(registry, "dotaops.imports.queue", "Imports waiting or being processed.", "state", "retrying",
                s -> s.imports.retrying);
        Gauge.builder("dotaops.imports.oldest.due.age", this, metrics -> metrics.current().imports.oldestDueSeconds)
                .description("Seconds the longest-waiting due import has waited for a worker.")
                .baseUnit("seconds")
                .register(registry);
        Gauge.builder("dotaops.imports.stuck", this, metrics -> metrics.current().imports.stuck)
                .description("Processing imports whose lease ended over two minutes ago without a worker taking them.")
                .register(registry);
        Gauge.builder("dotaops.imports.ready.recent", this, metrics -> metrics.current().importsReadyRecent)
                .description("Imports that finished ready in the last hour.")
                .register(registry);
        List<String> errorCodes = new ArrayList<>();
        for (OpenDotaErrorCode code : OpenDotaErrorCode.values()) {
            errorCodes.add(code.name());
        }
        errorCodes.add(UNKNOWN_ERROR_CODE);
        for (String code : errorCodes) {
            Gauge.builder("dotaops.imports.failed.recent", this,
                            metrics -> metrics.current().importsFailedRecent.getOrDefault(code, 0.0))
                    .description("Imports that failed in the last hour, by error code.")
                    .tag("error_code", code)
                    .register(registry);
        }

        gauge(registry, "dotaops.notifications.outbox", "Outbox rows waiting or being delivered.", "state", "due",
                s -> s.outbox.due);
        gauge(registry, "dotaops.notifications.outbox", "Outbox rows waiting or being delivered.", "state",
                "scheduled", s -> s.outbox.scheduled);
        gauge(registry, "dotaops.notifications.outbox", "Outbox rows waiting or being delivered.", "state",
                "processing", s -> s.outbox.processing);
        gauge(registry, "dotaops.notifications.outbox", "Outbox rows waiting or being delivered.", "state",
                "retrying", s -> s.outbox.retrying);
        Gauge.builder("dotaops.notifications.oldest.due.age", this,
                        metrics -> metrics.current().outbox.oldestDueSeconds)
                .description("Seconds the longest-waiting due notification has waited for a worker.")
                .baseUnit("seconds")
                .register(registry);
        Gauge.builder("dotaops.notifications.stuck", this, metrics -> metrics.current().outbox.stuck)
                .description("Processing outbox rows whose lease ended over two minutes ago without a worker.")
                .register(registry);
        for (NotificationChannel channel : NotificationChannel.values()) {
            String tag = channel.name().toLowerCase(Locale.ROOT);
            Gauge.builder("dotaops.notifications.delivered.recent", this,
                            metrics -> metrics.current().outboxDeliveredRecent.getOrDefault(tag, 0.0))
                    .description("Notifications delivered in the last hour, by channel.")
                    .tag("channel", tag)
                    .register(registry);
            Gauge.builder("dotaops.notifications.failed.recent", this,
                            metrics -> metrics.current().outboxFailedRecent.getOrDefault(tag, 0.0))
                    .description("Notifications given up on (dead letters) in the last hour, by channel.")
                    .tag("channel", tag)
                    .register(registry);
        }
    }

    private void gauge(MeterRegistry registry, String name, String description, String tagKey, String tagValue,
            ToDoubleFunction<Snapshot> value) {
        Gauge.builder(name, this, metrics -> value.applyAsDouble(metrics.current()))
                .description(description)
                .tag(tagKey, tagValue)
                .register(registry);
    }

    /** The snapshot the gauges read, taken again when it is older than the TTL. */
    synchronized Snapshot current() {
        Instant now = clock.instant();
        if (Duration.between(takenAt, now).compareTo(ttl) < 0) {
            return snapshot;
        }
        try {
            snapshot = read();
        } catch (RuntimeException exception) {
            snapshot = Snapshot.unavailable();
            if (Duration.between(lastFailureLog, now).compareTo(FAILURE_LOG_INTERVAL) >= 0) {
                lastFailureLog = now;
                LOGGER.warn("The queue metrics could not be read from the database.", exception);
            }
        }
        takenAt = now;
        return snapshot;
    }

    private Snapshot read() {
        long stuckSeconds = STUCK_AFTER.toSeconds();
        long recentSeconds = RECENT.toSeconds();
        Queue imports = jdbcTemplate.queryForObject(
                """
                select
                  count(*) filter (where status = 'queued' and next_attempt_at <= now()) as due,
                  count(*) filter (where status = 'queued' and next_attempt_at > now()) as scheduled,
                  count(*) filter (where status = 'processing') as processing,
                  count(*) filter (where status = 'queued' and attempt_count > 0) as retrying,
                  coalesce(extract(epoch from now()
                    - min(next_attempt_at) filter (where status = 'queued' and next_attempt_at <= now())), 0)
                    as oldest_due_seconds,
                  count(*) filter (where status = 'processing'
                                   and lease_expires_at < now() - make_interval(secs => ?)) as stuck
                from public.match_imports
                where status in ('queued', 'processing')
                """,
                (resultSet, rowNumber) -> new Queue(
                        resultSet.getDouble("due"),
                        resultSet.getDouble("scheduled"),
                        resultSet.getDouble("processing"),
                        resultSet.getDouble("retrying"),
                        resultSet.getDouble("oldest_due_seconds"),
                        resultSet.getDouble("stuck")),
                stuckSeconds);
        Map<String, Double> importsFailed = new HashMap<>();
        double[] importsReady = {0};
        jdbcTemplate.query(
                """
                select status::text as status, coalesce(error_code, ?) as error_code, count(*) as total
                from public.match_imports
                where status in ('ready', 'error')
                  and coalesce(completed_at, updated_at) >= now() - make_interval(secs => ?)
                group by 1, 2
                """,
                resultSet -> {
                    if ("ready".equals(resultSet.getString("status"))) {
                        importsReady[0] += resultSet.getDouble("total");
                    } else {
                        importsFailed.merge(resultSet.getString("error_code"), resultSet.getDouble("total"), Double::sum);
                    }
                },
                UNKNOWN_ERROR_CODE,
                recentSeconds);

        Queue outbox = jdbcTemplate.queryForObject(
                """
                select
                  count(*) filter (where status = 'queued' and next_attempt_at <= now()) as due,
                  count(*) filter (where status = 'queued' and next_attempt_at > now()) as scheduled,
                  count(*) filter (where status = 'processing') as processing,
                  count(*) filter (where status = 'queued' and coalesce(attempt_count, attempts, 0) > 0) as retrying,
                  coalesce(extract(epoch from now()
                    - min(next_attempt_at) filter (where status = 'queued' and next_attempt_at <= now())), 0)
                    as oldest_due_seconds,
                  count(*) filter (where status = 'processing'
                                   and lease_expires_at < now() - make_interval(secs => ?)) as stuck
                from public.notification_outbox
                where status in ('queued', 'processing')
                """,
                (resultSet, rowNumber) -> new Queue(
                        resultSet.getDouble("due"),
                        resultSet.getDouble("scheduled"),
                        resultSet.getDouble("processing"),
                        resultSet.getDouble("retrying"),
                        resultSet.getDouble("oldest_due_seconds"),
                        resultSet.getDouble("stuck")),
                stuckSeconds);
        Map<String, Double> delivered = new HashMap<>();
        Map<String, Double> failed = new HashMap<>();
        jdbcTemplate.query(
                """
                select channel::text as channel, status::text as status, count(*) as total
                from public.notification_outbox
                where status in ('delivered', 'failed')
                  and coalesce(processed_at, updated_at) >= now() - make_interval(secs => ?)
                group by 1, 2
                """,
                resultSet -> {
                    Map<String, Double> target = "delivered".equals(resultSet.getString("status")) ? delivered : failed;
                    target.merge(resultSet.getString("channel"), resultSet.getDouble("total"), Double::sum);
                },
                recentSeconds);

        return new Snapshot(imports, importsReady[0], importsFailed, outbox, delivered, failed);
    }

    record Queue(double due, double scheduled, double processing, double retrying, double oldestDueSeconds,
            double stuck) {

        static Queue unavailable() {
            return new Queue(Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN, Double.NaN);
        }
    }

    record Snapshot(
            Queue imports,
            double importsReadyRecent,
            Map<String, Double> importsFailedRecent,
            Queue outbox,
            Map<String, Double> outboxDeliveredRecent,
            Map<String, Double> outboxFailedRecent
    ) {

        static Snapshot unavailable() {
            Map<String, Double> nan = new NaNMap();
            return new Snapshot(Queue.unavailable(), Double.NaN, nan, Queue.unavailable(), nan, nan);
        }
    }

    /** Answers NaN for every key, so the per-tag gauges also show the gap. */
    private static final class NaNMap extends HashMap<String, Double> {

        @Override
        public Double getOrDefault(Object key, Double defaultValue) {
            return Double.NaN;
        }
    }
}

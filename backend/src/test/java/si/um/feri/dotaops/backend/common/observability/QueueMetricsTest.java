package si.um.feri.dotaops.backend.common.observability;

import java.sql.SQLException;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;

import javax.sql.DataSource;

import io.micrometer.core.instrument.Meter;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** What the queue gauges do when the database does not answer; the values themselves: QueueMetricsIntegrationTest. */
class QueueMetricsTest {

    @Test
    void everyGaugeIsRegisteredWithItsTags() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new QueueMetrics(new JdbcTemplate(failingDataSource()), Duration.ofSeconds(15), Clock.systemUTC())
                .bindTo(registry);

        assertThat(registry.find("dotaops.imports.queue").gauges()).hasSize(4);
        assertThat(registry.find("dotaops.notifications.outbox").gauges()).hasSize(4);
        assertThat(registry.find("dotaops.imports.failed.recent").gauges())
                .hasSize(OpenDotaErrorCode.values().length + 1);
        assertThat(registry.find("dotaops.notifications.failed.recent").gauges())
                .hasSize(NotificationChannel.values().length);
        assertThat(registry.find("dotaops.notifications.delivered.recent").tag("channel", "discord").gauge())
                .isNotNull();
        assertThat(registry.getMeters()).extracting(meter -> meter.getId().getName()).contains(
                "dotaops.imports.oldest.due.age",
                "dotaops.imports.stuck",
                "dotaops.imports.ready.recent",
                "dotaops.notifications.oldest.due.age",
                "dotaops.notifications.stuck");
    }

    @Test
    void anUnreachableDatabaseShowsAsNaNInsteadOfZero() {
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        new QueueMetrics(new JdbcTemplate(failingDataSource()), Duration.ofSeconds(15), Clock.systemUTC())
                .bindTo(registry);

        for (Meter meter : registry.getMeters()) {
            assertThat(meter.measure().iterator().next().getValue())
                    .as(meter.getId().toString())
                    .isNaN();
        }
    }

    @Test
    void oneSnapshotServesAllGaugesUntilItExpires() throws SQLException {
        DataSource dataSource = failingDataSource();
        MutableClock clock = new MutableClock(Instant.parse("2026-12-08T10:00:00Z"));
        QueueMetrics metrics = new QueueMetrics(new JdbcTemplate(dataSource), Duration.ofSeconds(15), clock);
        SimpleMeterRegistry registry = new SimpleMeterRegistry();
        metrics.bindTo(registry);

        registry.getMeters().forEach(meter -> meter.measure().forEach(measurement -> measurement.getValue()));
        clock.advance(Duration.ofSeconds(14));
        metrics.current();
        verify(dataSource, times(1)).getConnection();

        clock.advance(Duration.ofSeconds(1));
        metrics.current();
        verify(dataSource, times(2)).getConnection();
    }

    private static DataSource failingDataSource() {
        DataSource dataSource = mock(DataSource.class);
        try {
            when(dataSource.getConnection()).thenThrow(new SQLException("database is down"));
        } catch (SQLException impossible) {
            throw new IllegalStateException(impossible);
        }
        return dataSource;
    }

    private static final class MutableClock extends Clock {

        private Instant now;

        MutableClock(Instant now) {
            this.now = now;
        }

        void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    }
}

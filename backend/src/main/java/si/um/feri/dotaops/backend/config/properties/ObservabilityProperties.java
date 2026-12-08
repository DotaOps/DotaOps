package si.um.feri.dotaops.backend.config.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the observability layer (46. Uvedi observability, health, metrics in SLO, #184).
 *
 * @param metricsScrapeToken the bearer token a Prometheus scraper must send to {@code /actuator/prometheus}; blank
 *                           closes the endpoint
 * @param queueSnapshotTtl   how long the import and outbox gauges reuse one database snapshot
 */
@ConfigurationProperties(prefix = "dotaops.observability")
public record ObservabilityProperties(String metricsScrapeToken, Duration queueSnapshotTtl) {

    public ObservabilityProperties {
        metricsScrapeToken = metricsScrapeToken == null ? "" : metricsScrapeToken.trim();
        queueSnapshotTtl = queueSnapshotTtl == null || queueSnapshotTtl.isNegative() ? Duration.ofSeconds(15)
                : queueSnapshotTtl;
    }

    public boolean metricsScrapeEnabled() {
        return !metricsScrapeToken.isEmpty();
    }
}

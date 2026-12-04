package si.um.feri.dotaops.backend.config.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the background import worker (#159).
 *
 * @param enabled            whether the scheduled poller runs; tests and the replay command turn it off
 * @param pollInterval       delay between two polls when the previous one found nothing to do
 * @param batchSize          most imports processed in one poll
 * @param lease              how long a claim holds an import before another worker may reclaim it
 * @param maxAttempts        automatic attempts before an import fails for good
 * @param retryBackoff       delay before the first automatic retry; doubles per attempt
 * @param maxRetryBackoff    upper bound for the retry delay
 * @param minRequestInterval smallest gap between two live OpenDota match requests
 */
@ConfigurationProperties(prefix = "dotaops.imports.worker")
public record MatchImportWorkerProperties(
        Boolean enabled,
        Duration pollInterval,
        Integer batchSize,
        Duration lease,
        Integer maxAttempts,
        Duration retryBackoff,
        Duration maxRetryBackoff,
        Duration minRequestInterval
) {

    public MatchImportWorkerProperties {
        enabled = enabled == null || enabled;
        pollInterval = positive(pollInterval, Duration.ofSeconds(5));
        batchSize = batchSize == null || batchSize < 1 ? 5 : batchSize;
        lease = positive(lease, Duration.ofMinutes(2));
        maxAttempts = maxAttempts == null || maxAttempts < 1 ? 5 : maxAttempts;
        retryBackoff = positive(retryBackoff, Duration.ofSeconds(30));
        maxRetryBackoff = positive(maxRetryBackoff, Duration.ofMinutes(30));
        minRequestInterval = minRequestInterval == null || minRequestInterval.isNegative()
                ? Duration.ofSeconds(1)
                : minRequestInterval;
    }

    public static MatchImportWorkerProperties defaults() {
        return new MatchImportWorkerProperties(null, null, null, null, null, null, null, null);
    }

    /**
     * Delay before the next automatic attempt after {@code attemptsSoFar} failed attempts:
     * {@code retryBackoff * 2^(attemptsSoFar - 1)}, capped at {@code maxRetryBackoff}.
     */
    public Duration retryDelay(int attemptsSoFar) {
        int exponent = Math.max(0, Math.min(attemptsSoFar - 1, 20));
        Duration delay = retryBackoff.multipliedBy(1L << exponent);
        return delay.compareTo(maxRetryBackoff) > 0 ? maxRetryBackoff : delay;
    }

    private static Duration positive(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }
}

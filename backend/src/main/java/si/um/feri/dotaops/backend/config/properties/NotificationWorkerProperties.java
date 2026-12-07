package si.um.feri.dotaops.backend.config.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the notification outbox worker (#156).
 *
 * @param enabled         whether the scheduled poller runs; tests and the replay command turn it off
 * @param pollInterval    delay between two polls
 * @param batchSize       most rows claimed in one poll
 * @param lease           how long a claim holds a row before another worker may reclaim it
 * @param maxAttempts     delivery attempts before a row fails for good
 * @param retryBackoff    delay before the first retry; doubles per attempt
 * @param maxRetryBackoff upper bound for the retry delay
 */
@ConfigurationProperties(prefix = "dotaops.notifications.worker")
public record NotificationWorkerProperties(
        Boolean enabled,
        Duration pollInterval,
        Integer batchSize,
        Duration lease,
        Integer maxAttempts,
        Duration retryBackoff,
        Duration maxRetryBackoff
) {

    public NotificationWorkerProperties {
        enabled = enabled == null || enabled;
        pollInterval = positive(pollInterval, Duration.ofSeconds(10));
        batchSize = batchSize == null || batchSize < 1 ? 50 : batchSize;
        lease = positive(lease, Duration.ofMinutes(2));
        maxAttempts = maxAttempts == null || maxAttempts < 1 ? 5 : maxAttempts;
        retryBackoff = positive(retryBackoff, Duration.ofMinutes(1));
        maxRetryBackoff = positive(maxRetryBackoff, Duration.ofHours(1));
    }

    public static NotificationWorkerProperties defaults() {
        return new NotificationWorkerProperties(null, null, null, null, null, null, null);
    }

    /** Delay before the next attempt after {@code attemptsSoFar} failed ones, doubling up to the cap. */
    public Duration retryDelay(int attemptsSoFar) {
        int exponent = Math.max(0, Math.min(attemptsSoFar - 1, 20));
        Duration delay = retryBackoff.multipliedBy(1L << exponent);
        return delay.compareTo(maxRetryBackoff) > 0 ? maxRetryBackoff : delay;
    }

    private static Duration positive(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }
}

package si.um.feri.dotaops.backend.opendota.service;

import java.time.Duration;

import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;

/**
 * Spaces live OpenDota match requests at least {@code minRequestInterval} apart, so bulk imports stay inside the
 * free-tier limits (plan section 4, "Fetcher"). Callers wait their turn instead of failing.
 */
@Component
public class OpenDotaRequestThrottle {

    private final long minIntervalNanos;
    private long nextAllowedAt = Long.MIN_VALUE;

    public OpenDotaRequestThrottle(MatchImportWorkerProperties properties) {
        this.minIntervalNanos = properties.minRequestInterval().toNanos();
    }

    public void acquire() {
        long waitNanos;
        synchronized (this) {
            long now = System.nanoTime();
            long slot = nextAllowedAt == Long.MIN_VALUE ? now : Math.max(now, nextAllowedAt);
            nextAllowedAt = slot + minIntervalNanos;
            waitNanos = slot - now;
        }

        if (waitNanos > 0) {
            try {
                Thread.sleep(Duration.ofNanos(waitNanos));
            } catch (InterruptedException exception) {
                Thread.currentThread().interrupt();
                throw new OpenDotaClientException(
                        OpenDotaErrorCode.PROVIDER_TIMEOUT,
                        "OpenDota request was interrupted while waiting for its turn.",
                        exception);
            }
        }
    }
}

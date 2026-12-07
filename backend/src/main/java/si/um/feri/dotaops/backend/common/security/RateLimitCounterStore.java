package si.um.feri.dotaops.backend.common.security;

import java.time.Duration;
import java.time.Instant;

/** Fixed-window request counters for {@link RequestRateLimiter}. */
public interface RateLimitCounterStore {

    /**
     * Adds one request to the counter of {@code key} in the window starting at {@code windowStart}.
     *
     * @return the count including this request
     */
    int increment(String key, Instant windowStart, Duration window);
}

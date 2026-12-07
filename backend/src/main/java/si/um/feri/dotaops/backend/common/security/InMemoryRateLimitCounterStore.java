package si.um.feri.dotaops.backend.common.security;

import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.stereotype.Component;

/**
 * Counters in this backend's memory. Each instance counts on its own, so this store is only for tests and a single
 * local backend ({@code dotaops.rate-limit.store=memory}).
 */
@Component
@ConditionalOnProperty(name = "dotaops.rate-limit.store", havingValue = "memory")
public class InMemoryRateLimitCounterStore implements RateLimitCounterStore {

    private static final int MAX_COUNTERS_BEFORE_CLEANUP = 10_000;
    private static final Duration COUNTER_RETENTION = Duration.ofMinutes(10);

    private final ConcurrentMap<String, WindowCounter> counters = new ConcurrentHashMap<>();

    @Override
    public int increment(String key, Instant windowStart, Duration window) {
        long start = windowStart.toEpochMilli();
        WindowCounter counter = counters.compute(key, (ignored, existing) -> {
            if (existing == null || existing.windowStartMillis() != start) {
                return new WindowCounter(start, 1);
            }
            return new WindowCounter(start, existing.count() + 1);
        });

        if (counters.size() > MAX_COUNTERS_BEFORE_CLEANUP) {
            long oldestWindowToKeep = start - COUNTER_RETENTION.toMillis();
            counters.entrySet().removeIf(entry -> entry.getValue().windowStartMillis() < oldestWindowToKeep);
        }
        return counter.count();
    }

    private record WindowCounter(long windowStartMillis, int count) {
    }
}

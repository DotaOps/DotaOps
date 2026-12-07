package si.um.feri.dotaops.backend.common.security;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.concurrent.atomic.AtomicLong;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

/**
 * Counters in {@code private.rate_limit_counters} (V49), shared by every backend instance on the database (#147).
 * One upsert per checked request; expired rows are dropped every few hundred requests.
 *
 * <p>The upsert joins the caller's transaction when there is one, so a request that fails afterwards takes its count
 * back with it. The limiters are checked before any other work, and the public reads have no transaction.
 */
@Component
@ConditionalOnProperty(name = "dotaops.rate-limit.store", havingValue = "postgres", matchIfMissing = true)
public class PostgresRateLimitCounterStore implements RateLimitCounterStore {

    private static final long CLEANUP_EVERY = 500;

    private final JdbcTemplate jdbcTemplate;
    private final AtomicLong calls = new AtomicLong();

    public PostgresRateLimitCounterStore(JdbcTemplate jdbcTemplate) {
        this.jdbcTemplate = jdbcTemplate;
    }

    @Override
    public int increment(String key, Instant windowStart, Duration window) {
        if (calls.incrementAndGet() % CLEANUP_EVERY == 0) {
            jdbcTemplate.update("delete from private.rate_limit_counters where expires_at < now()");
        }
        Integer count = jdbcTemplate.queryForObject(
                """
                insert into private.rate_limit_counters (counter_key, window_start, request_count, expires_at)
                values (?, ?, 1, ?)
                on conflict (counter_key, window_start)
                do update set request_count = private.rate_limit_counters.request_count + 1
                returning request_count
                """,
                Integer.class,
                key,
                Timestamp.from(windowStart),
                Timestamp.from(windowStart.plus(window)));
        return count == null ? 1 : count;
    }
}

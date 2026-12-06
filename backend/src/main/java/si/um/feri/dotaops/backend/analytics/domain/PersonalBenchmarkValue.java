package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One OpenDota benchmark key of one of the player's own games (#165). A game without a benchmarks object comes back
 * once with a {@code null} key, so the service can count it.
 *
 * @param pct OpenDota's percentile as a share (0–1), already oriented so that higher is better
 */
public record PersonalBenchmarkValue(
        UUID gameKey,
        OffsetDateTime playedAt,
        String key,
        BigDecimal pct,
        BigDecimal raw
) {
}

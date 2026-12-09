package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A validated request for the public games list ({@code docs/reference/public-analytics-api.md} section 11). Every filter is
 * optional; the order is fixed (newest first).
 */
public record PublicGameQuery(
        UUID tournamentId,
        UUID seriesId,
        UUID teamId,
        UUID profileId,
        UUID heroId,
        OffsetDateTime from,
        OffsetDateTime to,
        Integer patchId,
        int page,
        int size
) {

    public long offset() {
        return (long) page * size;
    }
}

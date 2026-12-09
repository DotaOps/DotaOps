package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * A validated request for one of the public stats tables ({@code docs/reference/public-analytics-api.md}). {@code sort} is a key
 * of the table's sort list, {@code q} is trimmed and null when blank, and {@code position} is null for the teams table.
 */
public record PublicStatsQuery(
        UUID tournamentId,
        OffsetDateTime from,
        OffsetDateTime to,
        Integer patchId,
        UUID teamId,
        Integer position,
        int minGames,
        String q,
        String sort,
        boolean descending,
        int page,
        int size
) {

    public long offset() {
        return (long) page * size;
    }
}

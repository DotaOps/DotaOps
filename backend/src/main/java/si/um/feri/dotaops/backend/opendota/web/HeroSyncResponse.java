package si.um.feri.dotaops.backend.opendota.web;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * What one hero sync did. {@code syncedCount} is the number of distinct heroes the source listed; inserted, updated
 * and unchanged add up to it. Heroes the catalog had but the source no longer lists are deactivated, and ids the
 * source listed twice are reported and synced once.
 */
public record HeroSyncResponse(
        int syncedCount,
        int insertedCount,
        int updatedCount,
        int unchangedCount,
        List<Integer> deactivatedDotaHeroIds,
        List<Integer> duplicateDotaHeroIds,
        OffsetDateTime startedAt,
        OffsetDateTime finishedAt
) {

    public HeroSyncResponse {
        deactivatedDotaHeroIds = List.copyOf(deactivatedDotaHeroIds);
        duplicateDotaHeroIds = List.copyOf(duplicateDotaHeroIds);
    }

    public boolean changedCatalog() {
        return insertedCount > 0 || updatedCount > 0 || !deactivatedDotaHeroIds.isEmpty();
    }
}

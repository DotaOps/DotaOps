package si.um.feri.dotaops.backend.tournament.dto;

import java.time.OffsetDateTime;

import jakarta.validation.constraints.NotNull;

public record ScheduleMatchRequest(
        @NotNull
        OffsetDateTime scheduledAt,
        // The match's updatedAt the organizer saw; optional. A stale value answers 409 STALE_STATE (#151).
        OffsetDateTime expectedUpdatedAt
) {
}

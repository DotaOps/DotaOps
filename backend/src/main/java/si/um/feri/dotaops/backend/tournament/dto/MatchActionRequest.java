package si.um.feri.dotaops.backend.tournament.dto;

import java.time.OffsetDateTime;

/**
 * Optional body of the start and finish endpoints.
 *
 * @param expectedUpdatedAt the match's {@code updatedAt} the organizer saw. When the match has changed since, the
 *                          action answers 409 {@code STALE_STATE} and changes nothing (#151).
 */
public record MatchActionRequest(OffsetDateTime expectedUpdatedAt) {
}

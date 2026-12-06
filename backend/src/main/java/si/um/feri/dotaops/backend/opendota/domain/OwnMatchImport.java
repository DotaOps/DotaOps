package si.um.feri.dotaops.backend.opendota.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One row of a player's own import list: an import they requested, or one whose game they played in.
 *
 * @param parseVersion OpenDota's parse version of the stored game; null when the game is stored unparsed or not yet
 * @param parseOutcome how a parse request ended, see {@link MatchParseState}; null when none was made or it is
 *                     still waiting
 * @param parseWaiting whether the worker is waiting for a requested parse
 */
public record OwnMatchImport(
        UUID id,
        String dotaMatchId,
        MatchImportStatus status,
        OpenDotaErrorCode errorCode,
        OffsetDateTime gameStartedAt,
        Integer parseVersion,
        String parseOutcome,
        boolean parseWaiting,
        OffsetDateTime createdAt,
        OffsetDateTime completedAt
) {
}

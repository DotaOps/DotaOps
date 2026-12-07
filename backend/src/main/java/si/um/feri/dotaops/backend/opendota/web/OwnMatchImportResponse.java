package si.um.feri.dotaops.backend.opendota.web;

import java.time.OffsetDateTime;
import java.util.UUID;

import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OwnMatchImport;

/**
 * One row of the player's import list.
 *
 * @param detail {@code full} when the stored game is parsed (advanced metrics present), {@code waiting_for_parse}
 *               while the worker waits for a requested parse, {@code basic} when the game is stored unparsed, and
 *               null while the import has not stored a game yet
 */
public record OwnMatchImportResponse(
        UUID id,
        String dotaMatchId,
        MatchImportStatus status,
        OpenDotaErrorCode errorCode,
        OffsetDateTime gameStartedAt,
        String detail,
        String parseOutcome,
        OffsetDateTime createdAt,
        OffsetDateTime completedAt
) {

    public static OwnMatchImportResponse from(OwnMatchImport row) {
        return new OwnMatchImportResponse(
                row.id(),
                row.dotaMatchId(),
                row.status(),
                row.errorCode(),
                row.gameStartedAt(),
                detail(row),
                row.parseOutcome(),
                row.createdAt(),
                row.completedAt());
    }

    private static String detail(OwnMatchImport row) {
        if (row.parseWaiting()) {
            return "waiting_for_parse";
        }

        if (row.status() != MatchImportStatus.READY) {
            return null;
        }

        return row.parseVersion() != null ? "full" : "basic";
    }
}

package si.um.feri.dotaops.backend.opendota.web;

import java.time.OffsetDateTime;
import java.util.UUID;

import si.um.feri.dotaops.backend.opendota.domain.LinkedMatchGame;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;

/**
 * A series game with the state of its linked import, for the organizer's match view. Raw payloads and provider
 * diagnostics are never included (security model, import diagnostics).
 *
 * @param sideSource how the sides were decided: {@code opendota_team}, {@code roster} or {@code organizer}
 */
public record LinkedMatchGameResponse(
        UUID gameId,
        UUID matchId,
        int gameNumber,
        String dotaMatchId,
        String status,
        UUID radiantTeamId,
        UUID direTeamId,
        UUID winnerTeamId,
        String sideSource,
        Integer durationSeconds,
        OffsetDateTime startedAt,
        ImportResponse matchImport
) {

    public static LinkedMatchGameResponse from(LinkedMatchGame game) {
        LinkedMatchGame.ImportState state = game.importState();
        return new LinkedMatchGameResponse(
                game.gameId(),
                game.matchId(),
                game.gameNumber(),
                game.dotaMatchId(),
                game.gameStatus(),
                game.radiantTeamId(),
                game.direTeamId(),
                game.winnerTeamId(),
                game.sideSource() == null ? null : game.sideSource().databaseValue(),
                game.durationSeconds(),
                game.startedAt(),
                state == null
                        ? null
                        : new ImportResponse(
                                state.importId(),
                                state.status(),
                                state.errorCode(),
                                state.errorMessage(),
                                state.attemptCount(),
                                state.nextAttemptAt(),
                                state.updatedAt()));
    }

    public record ImportResponse(
            UUID id,
            MatchImportStatus status,
            OpenDotaErrorCode errorCode,
            String errorMessage,
            int attemptCount,
            OffsetDateTime nextAttemptAt,
            OffsetDateTime updatedAt
    ) {
    }
}

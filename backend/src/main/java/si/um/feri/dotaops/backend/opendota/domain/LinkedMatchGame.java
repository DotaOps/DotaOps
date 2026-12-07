package si.um.feri.dotaops.backend.opendota.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides.SideSource;

/** A game of a tournament series with the state of its linked OpenDota import, as the organizer sees it. */
public record LinkedMatchGame(
        UUID gameId,
        UUID matchId,
        int gameNumber,
        String dotaMatchId,
        String gameStatus,
        UUID radiantTeamId,
        UUID direTeamId,
        UUID winnerTeamId,
        SideSource sideSource,
        Integer durationSeconds,
        OffsetDateTime startedAt,
        ImportState importState
) {

    /**
     * @param attemptCount  automatic attempts since the import was last queued by a person
     * @param nextAttemptAt when a queued import is due; in the future while it waits out a retry backoff
     */
    public record ImportState(
            UUID importId,
            MatchImportStatus status,
            OpenDotaErrorCode errorCode,
            String errorMessage,
            int attemptCount,
            OffsetDateTime nextAttemptAt,
            OffsetDateTime updatedAt
    ) {
    }
}

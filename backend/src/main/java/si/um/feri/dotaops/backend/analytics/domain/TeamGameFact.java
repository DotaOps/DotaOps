package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * One application-linked game of a team (docs/analytics-source-and-scope.md, section 9). The team is the one recorded
 * on the game's player rows at the time, so a later roster change does not move the game. {@code won} is null while
 * the game has no winner; {@code seriesWon} is null until the parent match is finished with a winner.
 */
public record TeamGameFact(
        UUID matchGameId,
        UUID matchId,
        UUID tournamentId,
        String tournamentName,
        String roundName,
        OffsetDateTime playedAt,
        Integer durationSeconds,
        Boolean won,
        UUID opponentId,
        String opponentName,
        Integer bestOf,
        Integer seriesScoreFor,
        Integer seriesScoreAgainst,
        Boolean seriesWon
) {
}

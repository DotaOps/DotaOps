package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;
import java.util.UUID;

import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentGroup;

/**
 * A tournament group as the public tournament page shows it.
 *
 * @param stageName the stage the group belongs to; null for a group without one
 * @param format    {@code round_robin}, {@code gsl}, {@code swiss} or {@code knockout}; null for a group that does not say (a round robin)
 */
public record PublicTournamentGroupResponse(
        UUID groupId,
        UUID tournamentId,
        String groupName,
        int displayOrder,
        String stageName,
        String format,
        List<PublicTeamResponse> teams
) {

    public static PublicTournamentGroupResponse from(PublicTournamentGroup group) {
        return new PublicTournamentGroupResponse(
                group.id(),
                group.tournamentId(),
                group.name(),
                group.sortOrder(),
                group.stageName(),
                group.format(),
                group.teams().stream()
                        .map(PublicTeamResponse::from)
                        .toList());
    }
}

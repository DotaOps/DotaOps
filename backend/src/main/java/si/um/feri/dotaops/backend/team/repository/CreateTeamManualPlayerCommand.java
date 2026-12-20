package si.um.feri.dotaops.backend.team.repository;

import java.util.UUID;

import si.um.feri.dotaops.backend.team.domain.TeamMemberRole;

public record CreateTeamManualPlayerCommand(
        UUID teamId,
        String displayName,
        String nickname,
        String note,
        TeamMemberRole role
) {
}

package si.um.feri.dotaops.backend.team.repository;

import si.um.feri.dotaops.backend.team.domain.TeamMemberRole;

public record UpdateTeamManualPlayerCommand(
        boolean displayNamePresent,
        String displayName,
        boolean nicknamePresent,
        String nickname,
        boolean notePresent,
        String note,
        TeamMemberRole role
) {
}

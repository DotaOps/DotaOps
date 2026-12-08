package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;
import java.util.UUID;

import si.um.feri.dotaops.backend.tournament.domain.PublicRosterMember;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentTeam;

public record PublicTeamResponse(
        UUID id,
        String name,
        String tag,
        String slug,
        String logoUrl,
        String bannerUrl,
        Integer seedNumber,
        List<PublicManualPlayerResponse> manualPlayers,
        /* The approved roster snapshot (38. Javne strani); empty where only the team itself is shown. */
        List<PublicRosterMemberResponse> roster
) {

    public PublicTeamResponse(
            UUID id,
            String name,
            String tag,
            String slug,
            String logoUrl,
            Integer seedNumber
    ) {
        this(id, name, tag, slug, logoUrl, null, seedNumber, List.of(), List.of());
    }

    public static PublicTeamResponse from(PublicTournamentTeam team) {
        return from(team, List.of());
    }

    /** The team with its roster snapshot in the tournament. */
    public static PublicTeamResponse from(PublicTournamentTeam team, List<PublicRosterMember> roster) {
        if (team == null) {
            return null;
        }

        return new PublicTeamResponse(
                team.id(),
                team.name(),
                team.tag(),
                team.slug(),
                team.logoUrl(),
                team.bannerUrl(),
                team.seedNumber(),
                team.manualPlayers().stream()
                        .map(PublicManualPlayerResponse::from)
                        .toList(),
                roster.stream().map(PublicRosterMemberResponse::from).toList());
    }
}

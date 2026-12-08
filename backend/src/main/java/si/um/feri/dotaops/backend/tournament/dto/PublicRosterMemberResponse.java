package si.um.feri.dotaops.backend.tournament.dto;

import java.util.UUID;

import si.um.feri.dotaops.backend.tournament.domain.PublicRosterMember;

/** A player of a team's roster snapshot in a public tournament; {@code name} is the public name; {@code profileId} is
 * null for a player without an account. */
public record PublicRosterMemberResponse(UUID profileId, String name, String role, boolean starter) {

    public static PublicRosterMemberResponse from(PublicRosterMember member) {
        return new PublicRosterMemberResponse(member.profileId(), member.name(), member.role(), member.starter());
    }
}

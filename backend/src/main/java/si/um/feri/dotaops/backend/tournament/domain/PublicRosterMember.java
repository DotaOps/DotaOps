package si.um.feri.dotaops.backend.tournament.domain;

import java.util.UUID;

/**
 * A player of a team's approved roster snapshot ({@code tournament_registration_members}) in a public tournament,
 * as the public sees it (38. Javne strani): the profile id for the player page (null for a player without an
 * account), the public name, the role and whether the player starts. No email, Steam id, note or other profile field.
 */
public record PublicRosterMember(UUID teamId, UUID profileId, String name, String role, boolean starter) {
}

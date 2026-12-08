package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;

/**
 * A public tournament a team or player is registered in (38. Javne strani), for the team and player pages: an approved
 * registration of a public tournament. On a team page {@code team} and {@code role} are null; on a player page
 * {@code team} is the registered team and {@code role} the player's role in the roster snapshot.
 */
public record PublicTournamentEntry(
        UUID id,
        String slug,
        String title,
        String status,
        OffsetDateTime startsAt,
        Integer seedNumber,
        TeamRef team,
        String role
) {
}

package si.um.feri.dotaops.backend.auth.steam.domain;

import java.time.Instant;
import java.util.UUID;

/**
 * @param sessionId the cookie's {@code jti}; logout revokes this id (#147)
 */
public record SteamSessionClaims(
        UUID sessionId,
        UUID profileId,
        String steamId,
        Instant issuedAt,
        Instant expiresAt
) {
}

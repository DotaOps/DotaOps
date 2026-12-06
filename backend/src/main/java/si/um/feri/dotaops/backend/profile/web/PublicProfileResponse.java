package si.um.feri.dotaops.backend.profile.web;

import java.time.OffsetDateTime;
import java.util.UUID;

import si.um.feri.dotaops.backend.profile.domain.Profile;

/**
 * A profile as anyone may see it through the anonymous {@code /api/profiles} endpoints. The Steam ID and the OpenDota
 * account ID are left out: they identify a real Steam account, and only the owner reads them, through
 * {@code /api/me/profile} ({@link ProfileResponse}).
 */
public record PublicProfileResponse(
        UUID id,
        String nickname,
        String displayName,
        String role,
        String avatarUrl,
        String bio,
        String countryCode,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static PublicProfileResponse from(Profile profile) {
        return new PublicProfileResponse(
                profile.id(),
                profile.nickname(),
                profile.displayName(),
                profile.role().databaseValue(),
                profile.avatarUrl(),
                profile.bio(),
                profile.countryCode(),
                profile.createdAt(),
                profile.updatedAt());
    }
}

package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.common.error.BadRequestException;

/**
 * Canonical analytics dataset scope (analytics contract section 13): the conjunctive filters plus the
 * server-derived visibility. New analytics endpoints take this type rather than raw filters.
 */
public record AnalyticsScope(
        UUID profileId,
        UUID teamId,
        UUID tournamentId,
        UUID heroFilterId,
        OffsetDateTime fromInclusive,
        OffsetDateTime toExclusive,
        AnalyticsVisibility visibility,
        int limit
) {

    public AnalyticsScope {
        Objects.requireNonNull(visibility, "visibility");
        if (fromInclusive != null && toExclusive != null && !fromInclusive.isBefore(toExclusive)) {
            throw new BadRequestException("Analytics time range is invalid: 'from' must be before 'to'.");
        }
        if (visibility == AnalyticsVisibility.SELF && profileId == null) {
            throw new IllegalArgumentException("A SELF analytics scope requires the actor's profileId.");
        }
        if (visibility == AnalyticsVisibility.MANAGED_TOURNAMENT && tournamentId == null) {
            throw new BadRequestException("Managed tournament analytics require tournamentId.");
        }
        if (visibility == AnalyticsVisibility.TEAM_MEMBER && teamId == null) {
            throw new IllegalArgumentException("A TEAM_MEMBER analytics scope requires teamId.");
        }
        limit = new AnalyticsFilters(null, null, null, null, limit).limit();
    }

    /**
     * Personal scope: the profile is always the authenticated actor. A query profileId may be absent or equal
     * to the actor; any other value selects another player and is refused.
     */
    public static AnalyticsScope self(AnalyticsScopeRequest request, UUID actorProfileId) {
        Objects.requireNonNull(actorProfileId, "actorProfileId");
        if (request.profileId() != null && !request.profileId().equals(actorProfileId)) {
            throw new AccessDeniedException("Personal analytics are available only for your own profile.");
        }

        return new AnalyticsScope(
                actorProfileId,
                request.teamId(),
                request.tournamentId(),
                request.heroFilterId(),
                request.fromInclusive(),
                request.toExclusive(),
                AnalyticsVisibility.SELF,
                request.limit());
    }

    public boolean publicOnly() {
        return visibility == AnalyticsVisibility.PUBLIC;
    }

    /**
     * Adapter for repositories that still take {@link AnalyticsFilters}.
     */
    public AnalyticsFilters toFilters() {
        return new AnalyticsFilters(tournamentId, teamId, profileId, heroFilterId, fromInclusive, toExclusive, limit);
    }
}

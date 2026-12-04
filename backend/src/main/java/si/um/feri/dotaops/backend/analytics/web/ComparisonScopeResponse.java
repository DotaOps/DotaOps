package si.um.feri.dotaops.backend.analytics.web;

import java.util.UUID;

/**
 * The one dataset both sides of a comparison are read from, derived by the server (analytics contract 7, 8, 19).
 *
 * @param kind SHARED_TEAM, MANAGED_TOURNAMENT, PUBLIC or ADMIN
 * @param teamId the shared team for SHARED_TEAM, otherwise the requested team filter or null
 * @param tournamentId the managed tournament for MANAGED_TOURNAMENT, otherwise the requested filter or null
 */
public record ComparisonScopeResponse(
        String kind,
        String accessScope,
        UUID teamId,
        UUID tournamentId,
        String description
) {
}

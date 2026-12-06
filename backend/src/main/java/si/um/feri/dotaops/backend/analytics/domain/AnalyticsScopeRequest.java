package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.Objects;
import java.util.UUID;

import si.um.feri.dotaops.backend.common.error.BadRequestException;

/**
 * Client-supplied analytics filters, validated at the API boundary before any authorization.
 *
 * <p>Implements the request half of the canonical {@code AnalyticsScope} (analytics contract sections 13 and 15):
 * camelCase and snake_case aliases must agree, the time window is half-open {@code [from, to)} and must not be
 * empty or inverted, and an identifier from the URL path is authoritative over a conflicting query value.
 * Every filter only narrows the actor's base scope; visibility is added later by {@link #resolve}.
 */
public record AnalyticsScopeRequest(
        UUID profileId,
        UUID teamId,
        UUID tournamentId,
        UUID heroFilterId,
        OffsetDateTime fromInclusive,
        OffsetDateTime toExclusive,
        int limit
) {

    public AnalyticsScopeRequest {
        if (fromInclusive != null && toExclusive != null && !fromInclusive.isBefore(toExclusive)) {
            throw new BadRequestException("Analytics time range is invalid: 'from' must be before 'to'.");
        }
        limit = new AnalyticsFilters(null, null, null, null, limit).limit();
    }

    /**
     * Resolves a parameter that may arrive as camelCase or snake_case. Both may be sent only if they agree.
     */
    public static UUID alias(String name, UUID camelCase, UUID snakeCase) {
        if (camelCase != null && snakeCase != null && !camelCase.equals(snakeCase)) {
            throw new BadRequestException("Conflicting values for analytics filter '" + name + "'.");
        }

        return camelCase != null ? camelCase : snakeCase;
    }

    /**
     * Applies a tournament ID taken from the URL path. A different query value is a validation error,
     * never silently ignored.
     */
    public AnalyticsScopeRequest withPathTournament(UUID pathTournamentId) {
        Objects.requireNonNull(pathTournamentId, "pathTournamentId");
        if (tournamentId != null && !tournamentId.equals(pathTournamentId)) {
            throw new BadRequestException("Query tournamentId conflicts with the tournament in the path.");
        }

        return new AnalyticsScopeRequest(
                profileId, teamId, pathTournamentId, heroFilterId, fromInclusive, toExclusive, limit);
    }

    /**
     * Binds this request to a visibility that the server derived from the actor and object scope.
     */
    public AnalyticsScope resolve(AnalyticsVisibility visibility) {
        return new AnalyticsScope(
                profileId, teamId, tournamentId, heroFilterId, fromInclusive, toExclusive, visibility, limit);
    }

    /**
     * Adapter for endpoints that still take {@link AnalyticsFilters}; until they migrate to
     * {@link AnalyticsScope}, the hero filter maps onto the legacy {@code heroId} field.
     */
    public AnalyticsFilters toFilters() {
        return new AnalyticsFilters(tournamentId, teamId, profileId, heroFilterId, fromInclusive, toExclusive, limit);
    }
}

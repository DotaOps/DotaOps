package si.um.feri.dotaops.backend.analytics.web;

import java.time.OffsetDateTime;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;

/** The filters a personal snapshot or form response was computed with. */
public record PersonalAnalyticsFiltersResponse(
        OffsetDateTime from,
        OffsetDateTime to,
        UUID heroId,
        UUID teamId,
        UUID tournamentId
) {

    public static PersonalAnalyticsFiltersResponse from(AnalyticsFilters filters) {
        return new PersonalAnalyticsFiltersResponse(
                filters.from(),
                filters.to(),
                filters.heroId(),
                filters.teamId(),
                filters.tournamentId());
    }
}

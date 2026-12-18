package si.um.feri.dotaops.backend.analytics.web;

import java.util.List;

/** Saved personal games across all filters. Only rows with a matchGameId have a detail page. */
public record PersonalMatchHistoryResponse(
        int page,
        int size,
        int total,
        int withDetails,
        List<PersonalAnalyticsSnapshotResponse.RecentMatch> games
) {
}

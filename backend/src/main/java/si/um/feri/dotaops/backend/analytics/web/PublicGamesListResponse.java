package si.um.feri.dotaops.backend.analytics.web;

import java.util.List;

import si.um.feri.dotaops.backend.analytics.domain.PublicGamePage;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameQuery;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameSummary;
import si.um.feri.dotaops.backend.common.pagination.PageMeta;

/** One page of the public games list. */
public record PublicGamesListResponse(List<PublicGameSummary> items, PageMeta page) {

    public static PublicGamesListResponse from(PublicGamePage result) {
        PublicGameQuery query = result.query();
        int totalPages = (int) ((result.totalElements() + query.size() - 1) / query.size());
        return new PublicGamesListResponse(
                result.items(),
                new PageMeta(
                        query.page(),
                        query.size(),
                        result.totalElements(),
                        totalPages,
                        query.page() + 1 < totalPages,
                        query.page() > 0));
    }
}

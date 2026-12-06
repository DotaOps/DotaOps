package si.um.feri.dotaops.backend.analytics.web;

import java.util.List;

import si.um.feri.dotaops.backend.analytics.domain.PublicStatsPage;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsQuery;
import si.um.feri.dotaops.backend.analytics.domain.PublicStatsScope;
import si.um.feri.dotaops.backend.common.pagination.PageMeta;

/** One page of a public stats table with its scope and the sort that produced it. */
public record PublicStatsTableResponse<T>(
        List<T> items,
        PageMeta page,
        PublicStatsScope scope,
        String sort,
        String direction
) {

    public static <T> PublicStatsTableResponse<T> from(PublicStatsPage<T> result) {
        PublicStatsQuery query = result.query();
        int totalPages = (int) ((result.totalElements() + query.size() - 1) / query.size());
        return new PublicStatsTableResponse<>(
                result.items(),
                new PageMeta(
                        query.page(),
                        query.size(),
                        result.totalElements(),
                        totalPages,
                        query.page() + 1 < totalPages,
                        query.page() > 0),
                result.scope(),
                query.sort(),
                query.descending() ? "desc" : "asc");
    }
}

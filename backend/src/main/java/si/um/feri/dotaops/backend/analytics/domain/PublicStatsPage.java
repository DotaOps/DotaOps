package si.um.feri.dotaops.backend.analytics.domain;

import java.util.List;

/** One page of a public stats table, the number of rows on all pages, the table's scope and the query it answers. */
public record PublicStatsPage<T>(List<T> items, long totalElements, PublicStatsScope scope, PublicStatsQuery query) {
}

package si.um.feri.dotaops.backend.analytics.domain;

import java.util.List;

/** One page of the public games list, the number of games on all pages and the query it answers. */
public record PublicGamePage(List<PublicGameSummary> items, long totalElements, PublicGameQuery query) {
}

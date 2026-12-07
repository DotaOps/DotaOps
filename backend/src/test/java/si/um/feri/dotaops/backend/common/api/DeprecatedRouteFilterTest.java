package si.um.feri.dotaops.backend.common.api;

import org.junit.jupiter.api.Test;
import org.springframework.http.server.PathContainer;

import static org.assertj.core.api.Assertions.assertThat;

class DeprecatedRouteFilterTest {

    private final DeprecatedRouteFilter filter = new DeprecatedRouteFilter();

    @Test
    void fillsTheSuccessorFromTheSamePath() {
        assertThat(filter.match("GET", PathContainer.parsePath("/api/tournaments/spring-cup")))
                .get()
                .extracting(DeprecatedRouteFilter.Match::successor)
                .isEqualTo("/api/public/tournaments/spring-cup");
        assertThat(filter.match("GET", PathContainer.parsePath("/api/matches/abc")))
                .get()
                .extracting(DeprecatedRouteFilter.Match::successor)
                .isEqualTo("/api/public/matches/abc");
    }

    @Test
    void aRouteWithoutAFillableSuccessorHasNoLink() {
        assertThat(filter.match("GET", PathContainer.parsePath("/api/tournament-groups/g1/teams")))
                .get()
                .extracting(DeprecatedRouteFilter.Match::successor)
                .isNull();
    }

    @Test
    void canonicalPlayerAndOrganizerRoutesAreNotDeprecated() {
        assertThat(filter.match("POST", PathContainer.parsePath("/api/tournaments/t1/registrations"))).isEmpty();
        assertThat(filter.match("POST", PathContainer.parsePath("/api/tournaments/t1/registrations/r1/check-in")))
                .isEmpty();
        assertThat(filter.match("GET", PathContainer.parsePath("/api/public/tournaments/t1"))).isEmpty();
        assertThat(filter.match("GET", PathContainer.parsePath("/api/organizer/tournaments/t1/matches"))).isEmpty();
        assertThat(filter.match("GET", PathContainer.parsePath("/api/tournaments/t1/registrations"))).isEmpty();
    }

    @Test
    void everyDeprecatedRouteHasAParsablePattern() {
        DeprecatedRouteFilter.ROUTES.forEach(route -> assertThat(route.pathPattern()).isNotNull());
        assertThat(DeprecatedRouteFilter.ROUTES).hasSize(8);
    }
}

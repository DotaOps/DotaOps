package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.common.error.BadRequestException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AnalyticsScopeTest {

    private static final UUID ACTOR_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID TOURNAMENT_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID OTHER_TOURNAMENT_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final OffsetDateTime T1 = OffsetDateTime.parse("2026-11-01T00:00:00Z");
    private static final OffsetDateTime T2 = OffsetDateTime.parse("2026-12-01T00:00:00Z");

    @Test
    void aliasesMayRepeatTheSameValue() {
        assertThat(AnalyticsScopeRequest.alias("teamId", ACTOR_ID, ACTOR_ID)).isEqualTo(ACTOR_ID);
        assertThat(AnalyticsScopeRequest.alias("teamId", null, ACTOR_ID)).isEqualTo(ACTOR_ID);
        assertThat(AnalyticsScopeRequest.alias("teamId", ACTOR_ID, null)).isEqualTo(ACTOR_ID);
        assertThat(AnalyticsScopeRequest.alias("teamId", null, null)).isNull();
    }

    @Test
    void conflictingAliasesAreRejectedInsteadOfSilentlyPickingOne() {
        assertThatThrownBy(() -> AnalyticsScopeRequest.alias("tournamentId", TOURNAMENT_ID, OTHER_TOURNAMENT_ID))
                .isInstanceOf(BadRequestException.class)
                .hasMessageContaining("tournamentId");
    }

    @Test
    void timeWindowIsHalfOpenAndMustNotBeEmptyOrInverted() {
        assertThat(request(T1, T2).fromInclusive()).isEqualTo(T1);
        assertThat(request(null, T2).toExclusive()).isEqualTo(T2);
        assertThat(request(T1, null).fromInclusive()).isEqualTo(T1);

        assertThatThrownBy(() -> request(T1, T1)).isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> request(T2, T1)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void limitIsClampedLikeLegacyFilters() {
        assertThat(new AnalyticsScopeRequest(null, null, null, null, null, null, 0).limit())
                .isEqualTo(AnalyticsFilters.DEFAULT_LIMIT);
        assertThat(new AnalyticsScopeRequest(null, null, null, null, null, null, 500).limit()).isEqualTo(100);
    }

    @Test
    void pathTournamentIsAuthoritative() {
        AnalyticsScopeRequest withoutQuery = request(null, null).withPathTournament(TOURNAMENT_ID);
        AnalyticsScopeRequest sameQuery = requestForTournament(TOURNAMENT_ID).withPathTournament(TOURNAMENT_ID);

        assertThat(withoutQuery.tournamentId()).isEqualTo(TOURNAMENT_ID);
        assertThat(sameQuery.tournamentId()).isEqualTo(TOURNAMENT_ID);
        assertThatThrownBy(() -> requestForTournament(OTHER_TOURNAMENT_ID).withPathTournament(TOURNAMENT_ID))
                .isInstanceOf(BadRequestException.class);
    }

    @Test
    void selfScopeIsAlwaysTheActor() {
        AnalyticsScope implicit = AnalyticsScope.self(request(null, null), ACTOR_ID);
        AnalyticsScope explicit = AnalyticsScope.self(
                new AnalyticsScopeRequest(ACTOR_ID, null, null, null, null, null, 10), ACTOR_ID);

        assertThat(implicit.profileId()).isEqualTo(ACTOR_ID);
        assertThat(implicit.visibility()).isEqualTo(AnalyticsVisibility.SELF);
        assertThat(explicit.profileId()).isEqualTo(ACTOR_ID);
        assertThatThrownBy(() -> AnalyticsScope.self(
                new AnalyticsScopeRequest(OTHER_ID, null, null, null, null, null, 10), ACTOR_ID))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void managedTournamentScopeRequiresTournament() {
        assertThatThrownBy(() -> request(null, null).resolve(AnalyticsVisibility.MANAGED_TOURNAMENT))
                .isInstanceOf(BadRequestException.class);
        assertThat(requestForTournament(TOURNAMENT_ID).resolve(AnalyticsVisibility.MANAGED_TOURNAMENT).tournamentId())
                .isEqualTo(TOURNAMENT_ID);
    }

    @Test
    void scopeAdaptsToLegacyFiltersWithoutLosingAnyDimension() {
        UUID team = UUID.randomUUID();
        UUID hero = UUID.randomUUID();
        AnalyticsScope scope = new AnalyticsScopeRequest(ACTOR_ID, team, TOURNAMENT_ID, hero, T1, T2, 25)
                .resolve(AnalyticsVisibility.PUBLIC);

        AnalyticsFilters filters = scope.toFilters();

        assertThat(scope.publicOnly()).isTrue();
        assertThat(filters).isEqualTo(new AnalyticsFilters(TOURNAMENT_ID, team, ACTOR_ID, hero, T1, T2, 25));
    }

    private static AnalyticsScopeRequest request(OffsetDateTime from, OffsetDateTime to) {
        return new AnalyticsScopeRequest(null, null, null, null, from, to, 10);
    }

    private static AnalyticsScopeRequest requestForTournament(UUID tournamentId) {
        return new AnalyticsScopeRequest(null, null, tournamentId, null, null, null, 10);
    }
}

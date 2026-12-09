package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.BenchmarkCohortEntry;
import si.um.feri.dotaops.backend.analytics.domain.PersonalBenchmarkValue;
import si.um.feri.dotaops.backend.analytics.domain.TeamBenchmarkMetric;
import si.um.feri.dotaops.backend.analytics.repository.BenchmarkRepository;
import si.um.feri.dotaops.backend.analytics.repository.TeamAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsState;
import si.um.feri.dotaops.backend.analytics.web.PersonalBenchmarksResponse;
import si.um.feri.dotaops.backend.analytics.web.TeamBenchmarksResponse;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The benchmark arithmetic of #165 on a deterministic set (docs/reference/analytics-benchmarks.md). */
class BenchmarkServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 4, 20, 0, 0, 0, ZoneOffset.UTC);
    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final AnalyticsFilters ALL_GAMES = new AnalyticsFilters(null, null, null, null, 10);

    private final BenchmarkRepository repository = mock(BenchmarkRepository.class);
    private final CurrentUserProvider currentUserProvider = mock(CurrentUserProvider.class);
    private final BenchmarkService service = new BenchmarkService(
            repository,
            mock(TeamAnalyticsRepository.class),
            mock(TeamAnalyticsService.class),
            mock(TeamRepository.class),
            mock(TournamentRepository.class),
            currentUserProvider,
            Clock.fixed(Instant.from(NOW), ZoneOffset.UTC));

    @Test
    void midRankSplitsTiesAndNeverGivesTheBestPlayerAHundred() {
        List<BigDecimal> cohort = values(400, 410, 420, 430, 440, 450, 460, 460);

        assertThat(Percentiles.midRank(cohort, BigDecimal.valueOf(400), true)).isEqualTo(6);
        assertThat(Percentiles.midRank(cohort, BigDecimal.valueOf(430), true)).isEqualTo(44);
        // Two players share the top value: 6 below, 2 equal -> (6 + 1) / 8 = 87.5 -> 88.
        assertThat(Percentiles.midRank(cohort, BigDecimal.valueOf(460), true)).isEqualTo(88);
        // Lower is better (deaths): the lowest value ranks highest.
        assertThat(Percentiles.midRank(cohort, BigDecimal.valueOf(400), false)).isEqualTo(94);
        assertThat(Percentiles.midRank(values(5, 5, 5, 5, 5, 5, 5, 5), BigDecimal.valueOf(5), true)).isEqualTo(50);
    }

    @Test
    void midRankRefusesAValueOutsideTheCohort() {
        assertThatThrownBy(() -> Percentiles.midRank(values(1, 2), BigDecimal.TEN, true))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void medianUsesTheMiddleOrTheMeanOfTheTwoMiddleValues() {
        assertThat(Percentiles.median(values(3, 1, 2))).isEqualByComparingTo("2");
        assertThat(Percentiles.median(values(4, 1, 3, 2))).isEqualByComparingTo("2.5");
        assertThat(Percentiles.median(List.of())).isNull();
    }

    @Test
    void personalViewTakesTheMedianOfTheNewestGamesAndCountsGamesWithoutBenchmarks() {
        actor();
        List<PersonalBenchmarkValue> rows = new ArrayList<>();
        // Seven games with GPM percentiles 0.10 ... 0.70, newest has the highest; only five have XPM.
        for (int index = 0; index < 7; index++) {
            UUID game = UUID.randomUUID();
            OffsetDateTime playedAt = NOW.minusDays(7 - index);
            rows.add(new PersonalBenchmarkValue(game, playedAt, "gold_per_min",
                    BigDecimal.valueOf(index + 1, 1), BigDecimal.valueOf(500 + index * 10)));
            if (index >= 2) {
                rows.add(new PersonalBenchmarkValue(game, playedAt, "xp_per_min",
                        BigDecimal.valueOf(0.5), BigDecimal.valueOf(600)));
            }
            rows.add(new PersonalBenchmarkValue(game, playedAt, "unknown_metric", BigDecimal.ONE, BigDecimal.ONE));
        }
        rows.add(new PersonalBenchmarkValue(UUID.randomUUID(), NOW.minusHours(1), null, null, null));
        when(repository.findPersonalValues(PROFILE_ID, ALL_GAMES)).thenReturn(rows);

        PersonalBenchmarksResponse response = service.personal(10, ALL_GAMES);

        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.OK);
        assertThat(response.gamesInWindow()).isEqualTo(7);
        assertThat(response.gamesWithoutBenchmarks()).isEqualTo(1);
        assertThat(metric(response, "gold_per_min").percentile()).isEqualTo(40);
        assertThat(metric(response, "gold_per_min").medianValue()).isEqualByComparingTo("530");
        assertThat(metric(response, "xp_per_min").games()).isEqualTo(5);
        assertThat(metric(response, "xp_per_min").percentile()).isEqualTo(50);
        assertThat(metric(response, "kills_per_min").games()).isZero();
        assertThat(metric(response, "kills_per_min").percentile()).isNull();
        assertThat(metric(response, "kills_per_min").state()).isEqualTo(PersonalAnalyticsState.INSUFFICIENT_DATA);
    }

    @Test
    void personalWindowKeepsOnlyTheNewestGames() {
        actor();
        List<PersonalBenchmarkValue> rows = new ArrayList<>();
        // Twelve games; the two oldest have percentile 0, the ten newest 1.
        for (int index = 0; index < 12; index++) {
            rows.add(new PersonalBenchmarkValue(UUID.randomUUID(), NOW.minusDays(12 - index), "gold_per_min",
                    index < 2 ? BigDecimal.ZERO : BigDecimal.ONE, BigDecimal.TEN));
        }
        when(repository.findPersonalValues(PROFILE_ID, ALL_GAMES)).thenReturn(rows);

        PersonalBenchmarksResponse response = service.personal(null, ALL_GAMES);
        assertThat(response.window()).isEqualTo(20);
        assertThat(metric(response, "gold_per_min").games()).isEqualTo(12);

        response = service.personal(10, ALL_GAMES);
        assertThat(metric(response, "gold_per_min").games()).isEqualTo(10);
        assertThat(metric(response, "gold_per_min").percentile()).isEqualTo(100);
        assertThatThrownBy(() -> service.personal(7, ALL_GAMES)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void personalBenchmarksUseTheActorsOwnFilteredGames() {
        actor();
        AnalyticsFilters filters = new AnalyticsFilters(UUID.randomUUID(), UUID.randomUUID(), null, null,
                NOW.minusDays(7), NOW, 10);
        when(repository.findPersonalValues(PROFILE_ID, filters)).thenReturn(List.of());

        PersonalBenchmarksResponse response = service.personal(10, filters);

        verify(repository).findPersonalValues(PROFILE_ID, filters);
        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.EMPTY);
        assertThat(response.gamesInWindow()).isZero();
        assertThat(response.metrics()).allMatch(metric -> metric.percentile() == null);
    }

    @Test
    void teamPlayerIsRankedAtTheirMainPositionAndSmallCohortsShowNoPercentileOrMedian() {
        UUID teamPlayer = UUID.randomUUID();
        List<BenchmarkCohortEntry> cohort = new ArrayList<>();
        // The team player: 6 games at position 2 for the team, 2 games at position 3 for the team.
        cohort.add(entry(teamPlayer, 2, 6, 6, 455));
        cohort.add(entry(teamPlayer, 3, 2, 2, 300));
        // Seven other mids; one has too few games and is not in the cohort.
        for (int index = 0; index < 7; index++) {
            cohort.add(entry(UUID.randomUUID(), 2, index == 0 ? 4 : 5, 0, 400 + index * 10));
        }

        List<BenchmarkCohortEntry> players = BenchmarkService.teamPlayers(cohort);
        assertThat(players).hasSize(1);
        assertThat(players.get(0).position()).isEqualTo(2);

        // Cohort: the team player + 6 eligible mids = 7 < 8.
        TeamBenchmarksResponse.Metric gpm = BenchmarkService.teamMetrics(players.get(0), cohort).get(0);
        assertThat(gpm.key()).isEqualTo("gold_per_min");
        assertThat(gpm.cohortSize()).isEqualTo(7);
        assertThat(gpm.percentile()).isNull();
        assertThat(gpm.cohortMedian()).isNull();
        assertThat(gpm.value()).isEqualByComparingTo("455");
        assertThat(gpm.state()).isEqualTo(PersonalAnalyticsState.INSUFFICIENT_DATA);

        // One more eligible mid makes 8: 455 beats 410..450 (5 of 8) -> (5 + 0.5) / 8 = 68.75 -> 69.
        cohort.add(entry(UUID.randomUUID(), 2, 9, 0, 470));
        gpm = BenchmarkService.teamMetrics(players.get(0), cohort).get(0);
        assertThat(gpm.cohortSize()).isEqualTo(8);
        assertThat(gpm.percentile()).isEqualTo(69);
        // Sorted 410 420 430 440 | 450 455 460 470: the two middle values are 440 and 450.
        assertThat(gpm.cohortMedian()).isEqualByComparingTo("445.00");
        assertThat(gpm.state()).isEqualTo(PersonalAnalyticsState.OK);
    }

    private void actor() {
        when(currentUserProvider.requireActor()).thenReturn(
                new AuthenticatedActor(UUID.randomUUID(), PROFILE_ID, "p@dotaops.local", null, ProfileRole.PLAYER));
    }

    private static BenchmarkCohortEntry entry(UUID profileId, int position, int games, int teamGames, int gpm) {
        Map<TeamBenchmarkMetric, BenchmarkCohortEntry.MetricValue> metrics = new EnumMap<>(TeamBenchmarkMetric.class);
        for (TeamBenchmarkMetric metric : TeamBenchmarkMetric.values()) {
            metrics.put(metric, new BenchmarkCohortEntry.MetricValue(null, 0));
        }
        metrics.put(TeamBenchmarkMetric.GOLD_PER_MIN,
                new BenchmarkCohortEntry.MetricValue(BigDecimal.valueOf(gpm), games));
        return new BenchmarkCohortEntry(profileId, "Player " + gpm, position, games, teamGames, metrics);
    }

    private static PersonalBenchmarksResponse.Metric metric(PersonalBenchmarksResponse response, String key) {
        return response.metrics().stream().filter(metric -> metric.key().equals(key)).findFirst().orElseThrow();
    }

    private static List<BigDecimal> values(int... values) {
        List<BigDecimal> result = new ArrayList<>();
        for (int value : values) {
            result.add(BigDecimal.valueOf(value));
        }
        return result;
    }
}

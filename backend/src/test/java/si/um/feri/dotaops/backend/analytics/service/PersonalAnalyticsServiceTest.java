package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.PersonalGameFact;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository.ImportCounts;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsFormResponse;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsSnapshotResponse;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsState;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class PersonalAnalyticsServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 4, 17, 0, 0, 0, ZoneOffset.UTC);
    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final UUID HERO_A = UUID.randomUUID();
    private static final UUID HERO_B = UUID.randomUUID();

    private final PersonalAnalyticsRepository repository = mock(PersonalAnalyticsRepository.class);
    private final CurrentUserProvider currentUserProvider = mock(CurrentUserProvider.class);
    private final PersonalAnalyticsService service = new PersonalAnalyticsService(
            repository,
            currentUserProvider,
            Clock.fixed(Instant.from(NOW), ZoneOffset.UTC));

    private final List<PersonalGameFact> facts = new ArrayList<>();
    private ImportCounts imports = new ImportCounts(0, 0);

    @BeforeEach
    void setUp() {
        actAs(ProfileRole.PLAYER);
        when(repository.findGameFacts(eq(PROFILE_ID), any())).thenAnswer(invocation -> List.copyOf(facts));
        when(repository.countOwnImports(PROFILE_ID)).thenAnswer(invocation -> imports);
    }

    @Test
    void noGamesIsEmptyWithNullAveragesAndEmptyLists() {
        PersonalAnalyticsSnapshotResponse snapshot = service.snapshot(noFilters());

        assertThat(snapshot.state()).isEqualTo(PersonalAnalyticsState.EMPTY);
        assertThat(snapshot.asOf()).isEqualTo(NOW);
        assertThat(snapshot.summary().games()).isZero();
        assertThat(snapshot.summary().winRate()).isNull();
        assertThat(snapshot.summary().kda()).isNull();
        assertThat(snapshot.summary().avgGpm()).isNull();
        assertThat(snapshot.heroes()).isEmpty();
        assertThat(snapshot.recentMatches()).isEmpty();
        assertThat(snapshot.timeContext().firstPlayedAt()).isNull();

        PersonalAnalyticsFormResponse form = service.form(noFilters());
        assertThat(form.state()).isEqualTo(PersonalAnalyticsState.EMPTY);
        assertThat(form.windows()).extracting(PersonalAnalyticsFormResponse.Window::size).containsExactly(5, 10, 20);
        assertThat(form.windows().get(0).current().winRate()).isNull();
        assertThat(form.windows().get(0).current().lastPlayedAt()).isNull();
        assertThat(form.splits().side()).extracting(PersonalAnalyticsFormResponse.Split::key)
                .containsExactly("RADIANT", "DIRE");
        assertThat(form.splits().context()).allMatch(PersonalAnalyticsFormResponse.Split::insufficient);
    }

    @Test
    void fewerThanTheMinimumSampleIsInsufficientButStillCounted() {
        for (int index = 0; index < 4; index++) {
            facts.add(game(index, true, false, "RADIANT", HERO_A));
        }

        PersonalAnalyticsSnapshotResponse snapshot = service.snapshot(noFilters());

        assertThat(snapshot.state()).isEqualTo(PersonalAnalyticsState.INSUFFICIENT_DATA);
        assertThat(snapshot.summary().games()).isEqualTo(4);
        assertThat(snapshot.summary().winRate()).isEqualByComparingTo("100.00");
    }

    @Test
    void snapshotCountsCoverageAndSummarisesEveryEligibleGame() {
        for (int index = 0; index < 6; index++) {
            facts.add(game(index, index % 2 == 0, index >= 4, index % 2 == 0 ? "RADIANT" : "DIRE", HERO_A));
        }
        facts.add(game(6, false, false, "DIRE", null));                 // no hero
        facts.add(unknownOutcome(7));
        facts.add(withoutPlayedAt(game(8, true, false, "RADIANT", HERO_B)));
        imports = new ImportCounts(2, 1);

        PersonalAnalyticsSnapshotResponse snapshot = service.snapshot(noFilters());

        PersonalAnalyticsSnapshotResponse.Coverage coverage = snapshot.coverage();
        assertThat(snapshot.state()).isEqualTo(PersonalAnalyticsState.PARTIAL);
        assertThat(coverage.eligibleGames()).isEqualTo(8).isEqualTo(snapshot.summary().games());
        assertThat(coverage.applicationLinkedGames() + coverage.standaloneGames()).isEqualTo(8);
        assertThat(coverage.standaloneGames()).isEqualTo(2);
        assertThat(coverage.excluded().unknownOutcome()).isEqualTo(1);
        assertThat(coverage.excluded().missingPlayedAt()).isEqualTo(1);
        assertThat(coverage.excluded().missingHero()).isEqualTo(1);
        assertThat(coverage.imports().pending()).isEqualTo(2);
        assertThat(coverage.imports().failed()).isEqualTo(1);
        assertThat(snapshot.summary().wins() + snapshot.summary().losses()).isEqualTo(snapshot.summary().games());
        // The game without a played-at time counts in the summary but is not listed or placed in time.
        assertThat(snapshot.recentMatches()).hasSize(7);
        assertThat(snapshot.recentMatches().get(0).playedAt()).isEqualTo(NOW.minusHours(1));
        assertThat(snapshot.timeContext().lastPlayedAt()).isEqualTo(NOW.minusHours(1));
        assertThat(snapshot.timeContext().firstPlayedAt()).isEqualTo(NOW.minusHours(7));
        assertThat(snapshot.heroes()).extracting(PersonalAnalyticsSnapshotResponse.Hero::heroId)
                .containsExactly(HERO_A, HERO_B);
        assertThat(snapshot.heroes().get(0).games()).isEqualTo(6);
    }

    @Test
    void cleanDataIsOk() {
        for (int index = 0; index < 5; index++) {
            facts.add(game(index, true, false, "RADIANT", HERO_A));
        }

        assertThat(service.snapshot(noFilters()).state()).isEqualTo(PersonalAnalyticsState.OK);
    }

    @Test
    void formWindowsDoNotOverlapAndAreComparableOnlyWhenBothAreFull() {
        for (int index = 0; index < 12; index++) {
            facts.add(game(index, index < 3, false, "RADIANT", HERO_A)); // the 3 newest games are wins
        }

        PersonalAnalyticsFormResponse form = service.form(noFilters());

        PersonalAnalyticsFormResponse.Window five = form.windows().get(0);
        assertThat(five.current().results()).containsExactly("W", "W", "W", "L", "L");
        assertThat(five.current().lastPlayedAt()).isEqualTo(NOW.minusHours(1));
        assertThat(five.current().firstPlayedAt()).isEqualTo(NOW.minusHours(5));
        assertThat(five.previous().games()).isEqualTo(5);
        assertThat(five.previous().lastPlayedAt()).isEqualTo(NOW.minusHours(6));
        assertThat(five.complete()).isTrue();
        assertThat(five.comparable()).isTrue();
        assertThat(five.current().winRate()).isEqualByComparingTo(new BigDecimal("60.00"));

        PersonalAnalyticsFormResponse.Window ten = form.windows().get(1);
        assertThat(ten.complete()).isTrue();
        assertThat(ten.previous().games()).isEqualTo(2);
        assertThat(ten.comparable()).isFalse();

        PersonalAnalyticsFormResponse.Window twenty = form.windows().get(2);
        assertThat(twenty.current().games()).isEqualTo(12);
        assertThat(twenty.previous().games()).isZero();
        assertThat(twenty.previous().winRate()).isNull();
        assertThat(twenty.complete()).isFalse();
        assertThat(twenty.comparable()).isFalse();
    }

    @Test
    void splitsSumToTheTotal() {
        for (int index = 0; index < 8; index++) {
            facts.add(game(index, index % 3 == 0, index % 2 == 0, index < 4 ? "RADIANT" : "DIRE", HERO_A));
        }
        facts.add(game(8, true, true, null, HERO_A));
        facts.add(withoutPlayedAt(game(9, false, false, "DIRE", HERO_A)));

        PersonalAnalyticsFormResponse form = service.form(noFilters());

        int side = form.splits().side().stream().mapToInt(PersonalAnalyticsFormResponse.Split::games).sum();
        int context = form.splits().context().stream().mapToInt(PersonalAnalyticsFormResponse.Split::games).sum();
        assertThat(form.totalGames()).isEqualTo(10);
        assertThat(form.splits().sideUnknownGames()).isEqualTo(1);
        assertThat(side).isEqualTo(form.totalGames() - form.splits().sideUnknownGames());
        assertThat(context).isEqualTo(form.totalGames());
        assertThat(form.splits().side().get(0).insufficient()).isTrue();  // 4 Radiant games
        assertThat(form.splits().side().get(1).insufficient()).isFalse(); // 4 + 1 Dire games
        // The game without a played-at time is in the splits but not in the windows.
        assertThat(form.windows().get(2).current().games()).isEqualTo(9);
    }

    @Test
    void timeRangeIsHalfOpenAndCountsGamesItCannotPlace() {
        for (int index = 0; index < 6; index++) {
            facts.add(game(index, true, false, "RADIANT", HERO_A));
        }
        facts.add(withoutPlayedAt(game(6, true, false, "RADIANT", HERO_A)));
        AnalyticsFilters filters = new AnalyticsFilters(
                null, null, null, null, NOW.minusHours(5), NOW.minusHours(2), 10);

        PersonalAnalyticsSnapshotResponse snapshot = service.snapshot(filters);

        // Hours 5, 4 and 3 are in [from, to); hour 2 is the excluded end.
        assertThat(snapshot.summary().games()).isEqualTo(3);
        assertThat(snapshot.coverage().excluded().missingPlayedAt()).isEqualTo(1);
        assertThat(snapshot.filters().from()).isEqualTo(NOW.minusHours(5));
    }

    @Test
    void emptyTimeRangeIsRejected() {
        AnalyticsFilters filters = new AnalyticsFilters(null, null, null, null, NOW, NOW, 10);

        assertThatThrownBy(() -> service.snapshot(filters)).isInstanceOf(BadRequestException.class);
    }

    @Test
    void anotherProfileIsForbidden() {
        AnalyticsFilters filters = new AnalyticsFilters(null, null, UUID.randomUUID(), null, 10);

        assertThatThrownBy(() -> service.form(filters)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void ownProfileFilterIsAllowed() {
        AnalyticsFilters filters = new AnalyticsFilters(null, null, PROFILE_ID, null, 10);

        assertThat(service.snapshot(filters).state()).isEqualTo(PersonalAnalyticsState.EMPTY);
    }

    @Test
    void organizersAreForbidden() {
        actAs(ProfileRole.ORGANIZER);

        assertThatThrownBy(() -> service.snapshot(noFilters())).isInstanceOf(AccessDeniedException.class);
    }

    private void actAs(ProfileRole role) {
        when(currentUserProvider.requireActor())
                .thenReturn(new AuthenticatedActor(UUID.randomUUID(), PROFILE_ID, "player@dotaops.local", null, role));
    }

    private static AnalyticsFilters noFilters() {
        return new AnalyticsFilters(null, null, null, null, 10);
    }

    /** A game played {@code index + 1} hours ago, so a lower index is newer. */
    private static PersonalGameFact game(int index, boolean won, boolean standalone, String side, UUID heroId) {
        return new PersonalGameFact(
                UUID.randomUUID(),
                UUID.randomUUID(),
                Long.toString(8_000_000_000L + index),
                NOW.minusHours(index + 1L),
                standalone,
                standalone ? null : "Cup",
                standalone ? null : "Team",
                heroId,
                heroId == null ? null : 1,
                heroId == HERO_A ? "Anti-Mage" : "Axe",
                null,
                side,
                won,
                5,
                2,
                7,
                500,
                600,
                20_000,
                2_000,
                true);
    }

    private static PersonalGameFact unknownOutcome(int index) {
        PersonalGameFact game = game(index, true, false, "RADIANT", HERO_A);
        return copy(game, game.playedAt(), null);
    }

    private static PersonalGameFact withoutPlayedAt(PersonalGameFact game) {
        return copy(game, null, game.won());
    }

    private static PersonalGameFact copy(PersonalGameFact game, OffsetDateTime playedAt, Boolean won) {
        return new PersonalGameFact(
                game.gameKey(), game.matchGameId(), game.dotaMatchId(), playedAt, game.standalone(),
                game.tournamentName(), game.teamName(), game.heroId(), game.dotaHeroId(), game.heroName(),
                game.heroIconUrl(), game.side(), won, game.kills(), game.deaths(), game.assists(),
                game.goldPerMinute(), game.experiencePerMinute(), game.heroDamage(), game.durationSeconds(),
                game.parsed());
    }
}

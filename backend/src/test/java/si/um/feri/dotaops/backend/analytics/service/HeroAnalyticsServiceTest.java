package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository.CatalogHero;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository.ImportCounts;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Comparison;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Metric;
import si.um.feri.dotaops.backend.analytics.web.HeroMasteryComparisonDirection;
import si.um.feri.dotaops.backend.analytics.web.HeroMasteryVerdict;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsState;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** The rules of Hero Analytics V2 (docs/reference/hero-analytics-v2.md) on hand-made games. */
class HeroAnalyticsServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 8, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final UUID HERO_A = UUID.fromString("00000000-0000-4000-8000-00000000000a");
    private static final UUID HERO_B = UUID.fromString("00000000-0000-4000-8000-00000000000b");
    private static final UUID HERO_C = UUID.fromString("00000000-0000-4000-8000-00000000000c");
    private static final AnalyticsFilters NO_FILTERS = new AnalyticsFilters(null, null, null, null, null, null, 10);
    private static final ImportCounts NO_IMPORTS = new ImportCounts(0, 0);

    private int sequence;

    /** A won or lost game on a hero, {@code daysAgo} days before NOW, with GPM 500 (+ {@code bonus}). */
    private HeroGameFact game(UUID heroId, boolean won, int daysAgo, int bonus) {
        sequence++;
        return new HeroGameFact(
                UUID.fromString(String.format("00000000-0000-4000-9000-%012d", sequence)),
                UUID.randomUUID(),
                Long.toString(8_000_000_000L + sequence),
                NOW.minusDays(daysAgo),
                false,
                "Test Cup",
                heroId,
                heroId == null ? 999_999 : 1,
                heroId == null ? null : "Hero " + heroId.toString().substring(35),
                heroId == null ? null : "hero-" + heroId.toString().substring(35),
                null,
                heroId != null,
                won,
                won ? 10 : 2,
                won ? 2 : 8,
                10,
                200,
                10,
                500 + bonus,
                600 + bonus,
                18_000,
                20_000 + bonus * 10,
                null,
                1_500,
                25,
                2_400,
                true);
    }

    private List<HeroGameFact> games(UUID heroId, int count, int wins, int firstDaysAgo, int bonus) {
        List<HeroGameFact> games = new ArrayList<>();
        for (int index = 0; index < count; index++) {
            games.add(game(heroId, index < wins, firstDaysAgo + index, bonus));
        }
        return games;
    }

    private static HeroAnalyticsResponse assemble(AnalyticsFilters filters, UUID selected, List<HeroGameFact> facts) {
        return HeroAnalyticsService.assemble(NOW, filters, selected, facts, NO_IMPORTS, null);
    }

    private static Comparison comparison(HeroAnalyticsResponse response, String key) {
        return response.selected().metrics().stream().filter(entry -> entry.key().equals(key)).findFirst().orElseThrow();
    }

    private static Metric metric(List<Metric> metrics, String key) {
        return metrics.stream().filter(entry -> entry.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void theTableAndBaselineCountEveryGameInTheScope() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 6, 4, 1, 100));
        facts.addAll(games(HERO_B, 4, 1, 10, 0));

        HeroAnalyticsResponse response = assemble(NO_FILTERS, null, facts);

        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.OK);
        assertThat(response.coverage().games()).isEqualTo(10);
        assertThat(response.baseline().games()).isEqualTo(10);
        assertThat(response.heroes()).extracting(row -> row.hero().id()).containsExactly(HERO_A, HERO_B);
        assertThat(response.heroes().get(0).usagePct()).isEqualByComparingTo("60.00");
        assertThat(response.heroes().get(0).sufficient()).isTrue();
        assertThat(response.heroes().get(1).sufficient()).isFalse();
        Metric winRate = metric(response.heroes().get(0).metrics(), "winRate");
        assertThat(winRate.value()).isEqualByComparingTo("66.67");
        assertThat(winRate.games()).isEqualTo(6);
        assertThat(winRate.firstPlayedAt()).isEqualTo(NOW.minusDays(6));
        assertThat(winRate.lastPlayedAt()).isEqualTo(NOW.minusDays(1));
        assertThat(metric(response.baseline().metrics(), "gpm").value()).isEqualByComparingTo("560.00");
        assertThat(response.selected()).isNull();
    }

    @Test
    void theSelectedHeroIsComparedWithTheBaselineAndGetsAVerdict() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 6, 6, 1, 100));
        facts.addAll(games(HERO_B, 6, 0, 10, 0));

        HeroAnalyticsResponse response = assemble(NO_FILTERS, HERO_A, facts);

        assertThat(response.selected().state()).isEqualTo(PersonalAnalyticsState.OK);
        assertThat(response.selected().games()).isEqualTo(6);
        Comparison gpm = comparison(response, "gpm");
        assertThat(gpm.hero().value()).isEqualByComparingTo("600.00");
        assertThat(gpm.baseline().value()).isEqualByComparingTo("550.00");
        assertThat(gpm.delta()).isEqualByComparingTo("50.00");
        assertThat(gpm.direction()).isEqualTo(HeroMasteryComparisonDirection.BETTER);
        assertThat(comparison(response, "deaths").direction()).isEqualTo(HeroMasteryComparisonDirection.BETTER);
        assertThat(comparison(response, "healing").direction()).isEqualTo(HeroMasteryComparisonDirection.SIMILAR);
        assertThat(response.selected().mastery().verdict()).isEqualTo(HeroMasteryVerdict.STRONG);
        assertThat(response.selected().mastery().basis()).doesNotContain("towerDamage");
    }

    @Test
    void aMissingValueIsNotZeroAndItsMetricIsNotCompared() {
        HeroAnalyticsResponse response = assemble(NO_FILTERS, HERO_A, games(HERO_A, 6, 3, 1, 0));

        Comparison towerDamage = comparison(response, "towerDamage");
        assertThat(towerDamage.hero().value()).isNull();
        assertThat(towerDamage.hero().games()).isZero();
        assertThat(towerDamage.hero().coveragePct()).isEqualByComparingTo("0.00");
        assertThat(towerDamage.hero().sufficient()).isFalse();
        assertThat(towerDamage.delta()).isNull();
        assertThat(towerDamage.direction()).isNull();
    }

    @Test
    void theSelectedHeroNeverChangesTheScopeTheTableOrTheBaseline() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 6, 4, 1, 100));
        facts.addAll(games(HERO_B, 4, 1, 10, 0));

        HeroAnalyticsResponse without = assemble(NO_FILTERS, null, facts);
        HeroAnalyticsResponse with = assemble(NO_FILTERS, HERO_B, facts);

        assertThat(with.scope().heroFilterId()).isNull();
        assertThat(with.scope().selectedHeroId()).isEqualTo(HERO_B);
        assertThat(with.heroes()).isEqualTo(without.heroes());
        assertThat(with.coverage()).isEqualTo(without.coverage());
        assertThat(with.baseline()).isEqualTo(without.baseline());
    }

    @Test
    void theHeroFilterNarrowsTheDataButNotTheBaseline() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 6, 4, 1, 100));
        facts.addAll(games(HERO_B, 4, 1, 10, 0));
        AnalyticsFilters heroFilter = new AnalyticsFilters(null, null, null, HERO_B, null, null, 10);

        HeroAnalyticsResponse onB = assemble(heroFilter, HERO_B, facts);
        assertThat(onB.coverage().games()).isEqualTo(4);
        assertThat(onB.heroes()).extracting(row -> row.hero().id()).containsExactly(HERO_B);
        assertThat(onB.baseline().games()).isEqualTo(10);
        assertThat(onB.selected().outsideHeroFilter()).isFalse();
        assertThat(onB.selected().usagePct()).isEqualByComparingTo("40.00");

        HeroAnalyticsResponse onA = assemble(heroFilter, HERO_A, facts);
        assertThat(onA.scope().heroFilterId()).isEqualTo(HERO_B);
        assertThat(onA.selected().outsideHeroFilter()).isTrue();
        assertThat(onA.selected().state()).isEqualTo(PersonalAnalyticsState.EMPTY);
        assertThat(onA.selected().mastery()).isNull();
    }

    @Test
    void recentFormComparesTwoFullWindowsNewestFirst() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 5, 5, 1, 200));
        facts.addAll(games(HERO_A, 5, 0, 6, 0));

        HeroAnalyticsResponse.RecentForm form = assemble(NO_FILTERS, HERO_A, facts).selected().recentForm();

        assertThat(form.comparable()).isTrue();
        assertThat(form.current().results()).containsExactly("W", "W", "W", "W", "W");
        assertThat(form.previous().results()).containsExactly("L", "L", "L", "L", "L");
        assertThat(form.current().lastPlayedAt()).isEqualTo(NOW.minusDays(1));
        assertThat(form.changes()).extracting(HeroAnalyticsResponse.FormChange::key)
                .containsExactly("winRate", "kda", "gpm", "xpm", "heroDamage", "deaths");
        assertThat(form.changes().get(2).delta()).isEqualByComparingTo("200.00");
        assertThat(form.games()).hasSize(10);
        assertThat(form.games().get(0).playedAt()).isEqualTo(NOW.minusDays(1));

        HeroAnalyticsResponse.RecentForm shortForm = assemble(NO_FILTERS, HERO_A, games(HERO_A, 7, 3, 1, 0))
                .selected().recentForm();
        assertThat(shortForm.comparable()).isFalse();
        assertThat(shortForm.previous().games()).isEqualTo(2);
        assertThat(shortForm.changes()).isEmpty();
    }

    @Test
    void aHeroWithoutGamesIsEmptyWithoutAVerdictOrInventedNumbers() {
        CatalogHero catalogHero = new CatalogHero(HERO_C, 7, "Earthshaker", "earthshaker", null, true);

        HeroAnalyticsResponse response = HeroAnalyticsService.assemble(
                NOW, NO_FILTERS, HERO_C, games(HERO_A, 6, 3, 1, 0), NO_IMPORTS, catalogHero);

        assertThat(response.selected().hero().name()).isEqualTo("Earthshaker");
        assertThat(response.selected().hero().status()).isEqualTo(HeroAnalyticsService.STATUS_ACTIVE);
        assertThat(response.selected().state()).isEqualTo(PersonalAnalyticsState.EMPTY);
        assertThat(response.selected().games()).isZero();
        assertThat(response.selected().mastery()).isNull();
        assertThat(response.selected().metrics()).allSatisfy(entry -> {
            assertThat(entry.hero().value()).isNull();
            assertThat(entry.hero().sufficient()).isFalse();
            assertThat(entry.direction()).isNull();
        });
        assertThat(response.selected().recentForm().games()).isEmpty();
        assertThat(response.selected().recentForm().current().winRate()).isNull();
    }

    @Test
    void aFewGamesGiveNotEnoughGamesInsteadOfAVerdict() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 3, 3, 1, 100));
        facts.addAll(games(HERO_B, 6, 0, 10, 0));

        HeroAnalyticsResponse response = assemble(NO_FILTERS, HERO_A, facts);

        assertThat(response.selected().state()).isEqualTo(PersonalAnalyticsState.INSUFFICIENT_DATA);
        assertThat(response.selected().mastery().verdict()).isEqualTo(HeroMasteryVerdict.INSUFFICIENT_DATA);
        assertThat(response.selected().mastery().reason()).isEqualTo("3 of 5 games needed on this hero for a verdict.");
        assertThat(comparison(response, "gpm").direction()).isNull();
        assertThat(comparison(response, "gpm").hero().value()).isEqualByComparingTo("600.00");
    }

    @Test
    void unknownAndInactiveHeroesAreReportedNotHidden() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 5, 3, 1, 0));
        facts.add(game(null, true, 20, 0));
        facts.add(game(null, false, 21, 0));

        HeroAnalyticsResponse response = assemble(NO_FILTERS, null, facts);
        assertThat(response.coverage().unknownHeroGames()).isEqualTo(2);
        assertThat(response.unknownHeroes()).singleElement().satisfies(unknown -> {
            assertThat(unknown.dotaHeroId()).isEqualTo(999_999);
            assertThat(unknown.games()).isEqualTo(2);
        });
        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.PARTIAL);
        assertThat(response.baseline().games()).isEqualTo(7);
        assertThat(response.heroes()).hasSize(1);

        HeroAnalyticsResponse notInCatalog = assemble(NO_FILTERS, HERO_C, facts);
        assertThat(notInCatalog.selected().hero().status()).isEqualTo(HeroAnalyticsService.STATUS_UNKNOWN);
        assertThat(notInCatalog.selected().state()).isEqualTo(PersonalAnalyticsState.EMPTY);

        HeroAnalyticsResponse inactive = HeroAnalyticsService.assemble(NOW, NO_FILTERS, HERO_C, facts, NO_IMPORTS,
                new CatalogHero(HERO_C, 1000, "Old hero", "old-hero", null, false));
        assertThat(inactive.selected().hero().status()).isEqualTo(HeroAnalyticsService.STATUS_INACTIVE);
    }

    @Test
    void theTimeRangeLeavesOutOlderGamesAndUnplacedGamesAreCounted() {
        List<HeroGameFact> facts = new ArrayList<>(games(HERO_A, 6, 3, 1, 0));
        HeroGameFact unplaced = game(HERO_A, true, 1, 0);
        facts.add(new HeroGameFact(unplaced.gameKey(), unplaced.matchGameId(), unplaced.dotaMatchId(), null,
                true, null, HERO_A, 1, unplaced.heroName(), unplaced.heroSlug(), null, true, true, 1, 1, 1, 1, 1,
                null, null, null, null, null, null, null, null, false));
        AnalyticsFilters lastThreeDays = new AnalyticsFilters(null, null, null, null, NOW.minusDays(3), NOW, 10);

        HeroAnalyticsResponse response = assemble(lastThreeDays, HERO_A, facts);

        assertThat(response.coverage().games()).isEqualTo(3);
        assertThat(response.coverage().missingPlayedAtGames()).isEqualTo(1);
        assertThat(response.window().from()).isEqualTo(NOW.minusDays(3));
        assertThat(response.window().firstPlayedAt()).isEqualTo(NOW.minusDays(3));
        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.INSUFFICIENT_DATA);
    }

    @Test
    void theCatalogIsReadOnlyForAHeroWithoutGamesAndAnotherProfileIsRefused() {
        PersonalAnalyticsRepository repository = mock(PersonalAnalyticsRepository.class);
        CurrentUserProvider users = mock(CurrentUserProvider.class);
        UUID profileId = UUID.randomUUID();
        when(users.requireActor()).thenReturn(new AuthenticatedActor(UUID.randomUUID(), profileId, "player@dotaops.local", null,
                ProfileRole.PLAYER));
        when(repository.findHeroGameFacts(any(), any())).thenReturn(games(HERO_A, 2, 1, 1, 0));
        when(repository.countOwnImports(profileId)).thenReturn(NO_IMPORTS);
        HeroAnalyticsService service = new HeroAnalyticsService(repository, users);

        service.analytics(NO_FILTERS, HERO_A);
        verify(repository, never()).findCatalogHero(any());

        when(repository.findCatalogHero(HERO_C)).thenReturn(Optional.empty());
        assertThat(service.analytics(NO_FILTERS, HERO_C).selected().hero().status())
                .isEqualTo(HeroAnalyticsService.STATUS_UNKNOWN);

        AnalyticsFilters otherProfile = new AnalyticsFilters(null, null, UUID.randomUUID(), null, null, null, 10);
        assertThatThrownBy(() -> service.analytics(otherProfile, null)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void ratesAreHalfUpPercentsAndNullWithoutAWhole() {
        assertThat(HeroAnalyticsService.rate(2, 3)).isEqualByComparingTo(new BigDecimal("66.67"));
        assertThat(HeroAnalyticsService.rate(0, 0)).isNull();
    }
}

package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository.CatalogHero;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository.ImportCounts;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Baseline;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Comparison;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Coverage;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.FormChange;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.FormWindow;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Hero;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.HeroRow;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Mastery;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Metric;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.RecentForm;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.RecentGame;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Scope;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Selected;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.UnknownHero;
import si.um.feri.dotaops.backend.analytics.web.HeroAnalyticsResponse.Window;
import si.um.feri.dotaops.backend.analytics.web.HeroMasteryComparisonDirection;
import si.um.feri.dotaops.backend.analytics.web.HeroMasteryVerdict;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsState;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;

/**
 * Hero Analytics V2 (27. Nadgradi Hero Analytics na različico V2, {@code docs/reference/hero-analytics-v2.md}). Reads the
 * player's own games once, the population of the personal snapshot (standalone imports included, missing values kept
 * null), and computes the hero table, the baseline, the selected hero's detail, its recent form and the mastery
 * verdict from them.
 *
 * <p>{@code heroFilterId} narrows the data: the table, the coverage and the selected hero's games. {@code
 * selectedHeroId} only picks the hero whose detail is returned; it never changes the scope. The baseline is every
 * hero in the scope without the hero filter, so a hero is never compared with itself only.
 */
@Service
public class HeroAnalyticsService {

    public static final int MINIMUM_SAMPLE = PersonalAnalyticsService.MINIMUM_SAMPLE;
    static final int FORM_WINDOW = 5;
    static final int RECENT_GAMES = 20;

    static final String STATUS_ACTIVE = "ACTIVE";
    static final String STATUS_INACTIVE = "INACTIVE";
    static final String STATUS_UNKNOWN = "UNKNOWN";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    /** Newest played-at time first; ties by the game id, so the order is stable (as in the personal form). */
    private static final Comparator<HeroGameFact> NEWEST_FIRST = Comparator
            .comparing(HeroGameFact::playedAt, Comparator.reverseOrder())
            .thenComparing(fact -> fact.gameKey().toString(), Comparator.reverseOrder());

    /**
     * A metric: how it is read from a game and how far apart two values must be to differ. The thresholds of the
     * ten metrics the mastery verdict uses are those of the first hero mastery report.
     */
    enum MetricKey {
        WIN_RATE("winRate", null, true, "5.00"),
        KDA("kda", null, true, "0.25"),
        KILLS("kills", fact -> fact.kills(), true, "0.75"),
        DEATHS("deaths", fact -> fact.deaths(), false, "0.75"),
        ASSISTS("assists", fact -> fact.assists(), true, "0.75"),
        GPM("gpm", HeroGameFact::goldPerMinute, true, "25.00"),
        XPM("xpm", HeroGameFact::experiencePerMinute, true, "25.00"),
        LAST_HITS("lastHits", fact -> fact.lastHits(), true, "15.00"),
        DENIES("denies", fact -> fact.denies(), true, "2.00"),
        NET_WORTH("netWorth", HeroGameFact::netWorth, true, "500.00"),
        HERO_DAMAGE("heroDamage", HeroGameFact::heroDamage, true, "1000.00"),
        TOWER_DAMAGE("towerDamage", HeroGameFact::towerDamage, true, "400.00"),
        HEALING("healing", HeroGameFact::heroHealing, true, "300.00"),
        LEVEL("level", HeroGameFact::level, true, "0.50");

        final String key;
        final Function<HeroGameFact, Integer> value;
        final boolean higherIsBetter;
        final BigDecimal threshold;

        MetricKey(String key, Function<HeroGameFact, Integer> value, boolean higherIsBetter, String threshold) {
            this.key = key;
            this.value = value;
            this.higherIsBetter = higherIsBetter;
            this.threshold = new BigDecimal(threshold);
        }
    }

    static final List<MetricKey> TABLE_METRICS = List.of(
            MetricKey.WIN_RATE, MetricKey.KDA, MetricKey.GPM, MetricKey.XPM, MetricKey.HERO_DAMAGE);
    static final List<MetricKey> VERDICT_METRICS = List.of(
            MetricKey.WIN_RATE, MetricKey.KDA, MetricKey.GPM, MetricKey.XPM, MetricKey.DEATHS,
            MetricKey.HERO_DAMAGE, MetricKey.TOWER_DAMAGE, MetricKey.HEALING, MetricKey.LAST_HITS, MetricKey.DENIES);
    static final List<MetricKey> FORM_METRICS = List.of(
            MetricKey.WIN_RATE, MetricKey.KDA, MetricKey.GPM, MetricKey.XPM, MetricKey.HERO_DAMAGE, MetricKey.DEATHS);

    private final PersonalAnalyticsRepository repository;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    @Autowired
    public HeroAnalyticsService(PersonalAnalyticsRepository repository, CurrentUserProvider currentUserProvider) {
        this(repository, currentUserProvider, Clock.systemUTC());
    }

    HeroAnalyticsService(PersonalAnalyticsRepository repository, CurrentUserProvider currentUserProvider, Clock clock) {
        this.repository = repository;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public HeroAnalyticsResponse analytics(AnalyticsFilters requestedFilters, UUID selectedHeroId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (actor.role() != ProfileRole.PLAYER) {
            throw new AccessDeniedException("Player profile role is required.");
        }
        AnalyticsFilters filters = PersonalAnalyticsService.ownFilters(requestedFilters, actor.profileId());

        List<HeroGameFact> facts = repository.findHeroGameFacts(actor.profileId(), filters);
        ImportCounts imports = repository.countOwnImports(actor.profileId());
        CatalogHero catalogHero = null;
        if (selectedHeroId != null && facts.stream().noneMatch(fact -> selectedHeroId.equals(fact.heroId()))) {
            catalogHero = repository.findCatalogHero(selectedHeroId).orElse(null);
        }

        return assemble(OffsetDateTime.now(clock), filters, selectedHeroId, facts, imports, catalogHero);
    }

    static HeroAnalyticsResponse assemble(
            OffsetDateTime asOf,
            AnalyticsFilters filters,
            UUID selectedHeroId,
            List<HeroGameFact> facts,
            ImportCounts imports,
            CatalogHero catalogHero
    ) {
        UUID heroFilterId = filters.heroId();
        boolean timeFiltered = filters.from() != null || filters.to() != null;

        // The scope: known outcome, in the time range, every hero. The data: the scope under the hero filter.
        List<HeroGameFact> scope = new ArrayList<>();
        List<HeroGameFact> data = new ArrayList<>();
        int unknownOutcome = 0;
        int missingPlayedAt = 0;
        for (HeroGameFact fact : facts) {
            boolean inData = heroFilterId == null || heroFilterId.equals(fact.heroId());
            if (inData && fact.won() != null && fact.playedAt() == null) {
                missingPlayedAt++;
            }
            if (timeFiltered && !inRange(fact.playedAt(), filters)) {
                continue;
            }
            if (fact.won() == null) {
                if (inData) {
                    unknownOutcome++;
                }
                continue;
            }
            scope.add(fact);
            if (inData) {
                data.add(fact);
            }
        }

        int unknownHeroGames = count(data, fact -> fact.heroId() == null);
        int standalone = count(data, HeroGameFact::standalone);
        Coverage coverage = new Coverage(
                data.size(),
                data.size() - standalone,
                standalone,
                count(data, HeroGameFact::parsed),
                unknownHeroGames,
                unknownOutcome,
                missingPlayedAt,
                imports.pending(),
                imports.failed());

        List<HeroGameFact> timedData = data.stream().filter(fact -> fact.playedAt() != null).sorted(NEWEST_FIRST).toList();
        Window window = new Window(
                filters.from(),
                filters.to(),
                timedData.isEmpty() ? null : timedData.get(timedData.size() - 1).playedAt(),
                timedData.isEmpty() ? null : timedData.get(0).playedAt());

        return new HeroAnalyticsResponse(
                asOf,
                new Scope(filters.from(), filters.to(), filters.teamId(), filters.tournamentId(), heroFilterId,
                        selectedHeroId),
                state(data.size(), unknownOutcome + missingPlayedAt + unknownHeroGames > 0 || imports.pending() > 0),
                MINIMUM_SAMPLE,
                window,
                coverage,
                new Baseline(scope.size(), metrics(scope, List.of(MetricKey.values()))),
                heroRows(data, scope.size()),
                unknownHeroes(data),
                selectedHeroId == null
                        ? null
                        : selected(selectedHeroId, heroFilterId, facts, data, scope, catalogHero));
    }

    // --- table -----------------------------------------------------------------------------------------------------

    private static List<HeroRow> heroRows(List<HeroGameFact> data, int scopeGames) {
        Map<UUID, List<HeroGameFact>> byHero = new LinkedHashMap<>();
        for (HeroGameFact fact : data) {
            if (fact.heroId() != null) {
                byHero.computeIfAbsent(fact.heroId(), ignored -> new ArrayList<>()).add(fact);
            }
        }

        return byHero.values().stream()
                .map(games -> {
                    List<HeroGameFact> timed = games.stream().filter(fact -> fact.playedAt() != null)
                            .sorted(NEWEST_FIRST).toList();
                    int wins = count(games, fact -> Boolean.TRUE.equals(fact.won()));
                    return new HeroRow(
                            hero(games.get(0)),
                            games.size(),
                            wins,
                            games.size() - wins,
                            rate(games.size(), scopeGames),
                            timed.isEmpty() ? null : timed.get(timed.size() - 1).playedAt(),
                            timed.isEmpty() ? null : timed.get(0).playedAt(),
                            games.size() >= MINIMUM_SAMPLE,
                            metrics(games, TABLE_METRICS));
                })
                .sorted(Comparator.comparingInt(HeroRow::games).reversed()
                        .thenComparing(row -> row.metrics().get(0).value(), Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(row -> row.hero().name(), Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(row -> row.hero().id()))
                .toList();
    }

    private static List<UnknownHero> unknownHeroes(List<HeroGameFact> data) {
        Map<Integer, Integer> byDotaId = new HashMap<>();
        for (HeroGameFact fact : data) {
            if (fact.heroId() == null) {
                byDotaId.merge(fact.dotaHeroId(), 1, Integer::sum);
            }
        }

        return byDotaId.entrySet().stream()
                .map(entry -> new UnknownHero(entry.getKey(), entry.getValue()))
                .sorted(Comparator.comparingInt(UnknownHero::games).reversed()
                        .thenComparing(UnknownHero::dotaHeroId, Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private static Hero hero(HeroGameFact fact) {
        return new Hero(fact.heroId(), fact.dotaHeroId(), fact.heroName(), fact.heroSlug(), fact.heroIconUrl(),
                fact.heroActive() ? STATUS_ACTIVE : STATUS_INACTIVE);
    }

    // --- selected hero ---------------------------------------------------------------------------------------------

    private static Selected selected(
            UUID heroId,
            UUID heroFilterId,
            List<HeroGameFact> facts,
            List<HeroGameFact> data,
            List<HeroGameFact> scope,
            CatalogHero catalogHero
    ) {
        Hero hero = facts.stream()
                .filter(fact -> heroId.equals(fact.heroId()))
                .findFirst()
                .map(HeroAnalyticsService::hero)
                .orElseGet(() -> catalogHero == null
                        ? new Hero(heroId, null, null, null, null, STATUS_UNKNOWN)
                        : new Hero(catalogHero.id(), catalogHero.dotaHeroId(), catalogHero.name(), catalogHero.slug(),
                                catalogHero.iconUrl(), catalogHero.active() ? STATUS_ACTIVE : STATUS_INACTIVE));

        List<HeroGameFact> games = data.stream().filter(fact -> heroId.equals(fact.heroId())).toList();
        List<HeroGameFact> newestFirst = games.stream().filter(fact -> fact.playedAt() != null).sorted(NEWEST_FIRST)
                .toList();
        int wins = count(games, fact -> Boolean.TRUE.equals(fact.won()));

        List<Comparison> comparisons = new ArrayList<>();
        for (MetricKey key : MetricKey.values()) {
            comparisons.add(comparison(key, metric(key, games), metric(key, scope)));
        }

        return new Selected(
                hero,
                games.isEmpty()
                        ? PersonalAnalyticsState.EMPTY
                        : games.size() < MINIMUM_SAMPLE ? PersonalAnalyticsState.INSUFFICIENT_DATA : PersonalAnalyticsState.OK,
                heroFilterId != null && !heroFilterId.equals(heroId),
                games.size(),
                wins,
                games.size() - wins,
                rate(games.size(), scope.size()),
                newestFirst.isEmpty() ? null : newestFirst.get(newestFirst.size() - 1).playedAt(),
                newestFirst.isEmpty() ? null : newestFirst.get(0).playedAt(),
                comparisons,
                recentForm(newestFirst),
                games.isEmpty() ? null : mastery(games.size(), scope.size(), comparisons));
    }

    private static Comparison comparison(MetricKey key, Metric hero, Metric baseline) {
        BigDecimal delta = hero.value() == null || baseline.value() == null
                ? null
                : hero.value().subtract(baseline.value());
        HeroMasteryComparisonDirection direction = delta == null || !hero.sufficient() || !baseline.sufficient()
                ? null
                : direction(delta, key);
        return new Comparison(key.key, key.higherIsBetter, hero, baseline, delta, direction);
    }

    private static HeroMasteryComparisonDirection direction(BigDecimal delta, MetricKey key) {
        if (delta.abs().compareTo(key.threshold) <= 0) {
            return HeroMasteryComparisonDirection.SIMILAR;
        }
        boolean higher = delta.signum() > 0;
        return higher == key.higherIsBetter ? HeroMasteryComparisonDirection.BETTER : HeroMasteryComparisonDirection.WORSE;
    }

    /**
     * The verdict of the first hero mastery report on the V2 comparisons: not enough games below the minimum sample on
     * the hero or in the baseline; strong when win rate and KDA are not worse, four or more metrics are better and at
     * most one is worse; needs work with three or more worse, or more deaths with a worse KDA or damage; stable
     * otherwise. A metric whose sample is not sufficient is not compared.
     */
    static Mastery mastery(int heroGames, int baselineGames, List<Comparison> comparisons) {
        if (heroGames < MINIMUM_SAMPLE || baselineGames < MINIMUM_SAMPLE) {
            String reason = heroGames < MINIMUM_SAMPLE
                    ? heroGames + " of " + MINIMUM_SAMPLE + " games needed on this hero for a verdict."
                    : baselineGames + " of " + MINIMUM_SAMPLE + " games needed overall for a verdict.";
            return new Mastery(HeroMasteryVerdict.INSUFFICIENT_DATA, 0, 0, List.of(), reason);
        }

        Map<String, HeroMasteryComparisonDirection> directions = new HashMap<>();
        List<String> basis = new ArrayList<>();
        for (MetricKey key : VERDICT_METRICS) {
            comparisons.stream()
                    .filter(comparison -> comparison.key().equals(key.key) && comparison.direction() != null)
                    .findFirst()
                    .ifPresent(comparison -> {
                        directions.put(key.key, comparison.direction());
                        basis.add(key.key);
                    });
        }
        int better = (int) directions.values().stream().filter(HeroMasteryComparisonDirection.BETTER::equals).count();
        int worse = (int) directions.values().stream().filter(HeroMasteryComparisonDirection.WORSE::equals).count();
        boolean worseDeaths = directions.get(MetricKey.DEATHS.key) == HeroMasteryComparisonDirection.WORSE;
        boolean worseKda = directions.get(MetricKey.KDA.key) == HeroMasteryComparisonDirection.WORSE;
        boolean worseWinRate = directions.get(MetricKey.WIN_RATE.key) == HeroMasteryComparisonDirection.WORSE;
        boolean worseDamage = directions.get(MetricKey.HERO_DAMAGE.key) == HeroMasteryComparisonDirection.WORSE
                || directions.get(MetricKey.TOWER_DAMAGE.key) == HeroMasteryComparisonDirection.WORSE;

        HeroMasteryVerdict verdict;
        if (!worseWinRate && !worseKda && better >= 4 && worse <= 1) {
            verdict = HeroMasteryVerdict.STRONG;
        } else if (worse >= 3 || (worseDeaths && (worseKda || worseDamage))) {
            verdict = HeroMasteryVerdict.NEEDS_WORK;
        } else {
            verdict = HeroMasteryVerdict.STABLE;
        }
        String reason = better + " of " + basis.size() + " compared metrics better than your average, " + worse
                + " worse.";
        return new Mastery(verdict, better, worse, List.copyOf(basis), reason);
    }

    // --- recent form -----------------------------------------------------------------------------------------------

    private static RecentForm recentForm(List<HeroGameFact> newestFirst) {
        int currentEnd = Math.min(FORM_WINDOW, newestFirst.size());
        int previousEnd = Math.min(currentEnd + FORM_WINDOW, newestFirst.size());
        List<HeroGameFact> current = newestFirst.subList(0, currentEnd);
        List<HeroGameFact> previous = newestFirst.subList(currentEnd, previousEnd);
        boolean comparable = current.size() == FORM_WINDOW && previous.size() == FORM_WINDOW;

        List<FormChange> changes = new ArrayList<>();
        if (comparable) {
            for (MetricKey key : FORM_METRICS) {
                BigDecimal now = metric(key, current).value();
                BigDecimal before = metric(key, previous).value();
                if (now != null && before != null) {
                    BigDecimal delta = now.subtract(before);
                    changes.add(new FormChange(key.key, now, before, delta, direction(delta, key)));
                }
            }
        }

        return new RecentForm(
                FORM_WINDOW,
                formWindow(current),
                formWindow(previous),
                comparable,
                changes,
                newestFirst.stream().limit(RECENT_GAMES).map(HeroAnalyticsService::recentGame).toList());
    }

    private static FormWindow formWindow(List<HeroGameFact> newestFirst) {
        int wins = count(newestFirst, fact -> Boolean.TRUE.equals(fact.won()));
        return new FormWindow(
                newestFirst.size(),
                wins,
                newestFirst.size() - wins,
                metric(MetricKey.WIN_RATE, newestFirst).value(),
                metric(MetricKey.KDA, newestFirst).value(),
                metric(MetricKey.GPM, newestFirst).value(),
                metric(MetricKey.XPM, newestFirst).value(),
                metric(MetricKey.HERO_DAMAGE, newestFirst).value(),
                metric(MetricKey.DEATHS, newestFirst).value(),
                newestFirst.isEmpty() ? null : newestFirst.get(newestFirst.size() - 1).playedAt(),
                newestFirst.isEmpty() ? null : newestFirst.get(0).playedAt(),
                newestFirst.stream().map(fact -> Boolean.TRUE.equals(fact.won()) ? "W" : "L").toList());
    }

    private static RecentGame recentGame(HeroGameFact fact) {
        return new RecentGame(
                fact.matchGameId(),
                fact.dotaMatchId(),
                fact.playedAt(),
                fact.standalone() ? "standalone" : "application",
                fact.tournamentName(),
                Boolean.TRUE.equals(fact.won()),
                fact.kills(),
                fact.deaths(),
                fact.assists(),
                ratio(fact.kills() + (long) fact.assists(), Math.max(fact.deaths(), 1)),
                fact.goldPerMinute(),
                fact.experiencePerMinute(),
                fact.heroDamage(),
                fact.durationSeconds(),
                fact.parsed());
    }

    // --- metrics ---------------------------------------------------------------------------------------------------

    private static List<Metric> metrics(List<HeroGameFact> games, List<MetricKey> keys) {
        return keys.stream().map(key -> metric(key, games)).toList();
    }

    /**
     * One metric over a sample. Win rate and KDA use every game (the outcome and K/D/A are always known); an average
     * uses the games that have the value.
     */
    static Metric metric(MetricKey key, List<HeroGameFact> games) {
        BigDecimal value;
        List<HeroGameFact> present;
        switch (key) {
            case WIN_RATE -> {
                present = games;
                value = rate(count(games, fact -> Boolean.TRUE.equals(fact.won())), games.size());
            }
            case KDA -> {
                present = games;
                long kills = games.stream().mapToLong(HeroGameFact::kills).sum();
                long deaths = games.stream().mapToLong(HeroGameFact::deaths).sum();
                long assists = games.stream().mapToLong(HeroGameFact::assists).sum();
                value = games.isEmpty() ? null : ratio(kills + assists, Math.max(deaths, 1));
            }
            default -> {
                present = games.stream().filter(fact -> key.value.apply(fact) != null).toList();
                long sum = present.stream().mapToLong(fact -> key.value.apply(fact)).sum();
                value = present.isEmpty() ? null : ratio(sum, present.size());
            }
        }

        List<OffsetDateTime> times = present.stream().map(HeroGameFact::playedAt).filter(Objects::nonNull).sorted()
                .toList();
        return new Metric(
                key.key,
                value,
                present.size(),
                rate(present.size(), games.size()),
                times.isEmpty() ? null : times.get(0),
                times.isEmpty() ? null : times.get(times.size() - 1),
                present.size() >= MINIMUM_SAMPLE);
    }

    // --- helpers ---------------------------------------------------------------------------------------------------

    private static PersonalAnalyticsState state(int games, boolean partial) {
        if (games == 0) {
            return PersonalAnalyticsState.EMPTY;
        }
        if (games < MINIMUM_SAMPLE) {
            return PersonalAnalyticsState.INSUFFICIENT_DATA;
        }
        return partial ? PersonalAnalyticsState.PARTIAL : PersonalAnalyticsState.OK;
    }

    private static boolean inRange(OffsetDateTime playedAt, AnalyticsFilters filters) {
        if (playedAt == null) {
            return false;
        }
        return (filters.from() == null || !playedAt.isBefore(filters.from()))
                && (filters.to() == null || playedAt.isBefore(filters.to()));
    }

    private static int count(List<HeroGameFact> games, Predicate<HeroGameFact> predicate) {
        return (int) games.stream().filter(predicate).count();
    }

    /** {@code part / whole} in percent, two decimals half up; null without a whole. */
    static BigDecimal rate(int part, int whole) {
        if (whole <= 0) {
            return null;
        }
        return BigDecimal.valueOf(part).multiply(HUNDRED).divide(BigDecimal.valueOf(whole), 2, RoundingMode.HALF_UP);
    }

    private static BigDecimal ratio(long numerator, long denominator) {
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }
}

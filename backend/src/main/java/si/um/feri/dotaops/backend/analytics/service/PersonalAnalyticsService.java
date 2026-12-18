package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;
import java.util.function.Predicate;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.PersonalGameFact;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository.ImportCounts;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsFiltersResponse;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsFormResponse;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsSnapshotResponse;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsState;
import si.um.feri.dotaops.backend.analytics.web.PersonalMatchHistoryResponse;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;

/**
 * The signed-in player's personal snapshot (#163) and recent form with splits (#164). Both read one population, the
 * player's own games, standalone ones included, and follow docs/reference/personal-analytics-snapshot-api.md.
 */
@Service
public class PersonalAnalyticsService {

    public static final int MINIMUM_SAMPLE = 5;
    static final List<Integer> FORM_WINDOW_SIZES = List.of(5, 10, 20);
    static final int MAX_HEROES = 10;
    static final int MAX_RECENT_MATCHES = 20;

    private static final String CONTEXT_APPLICATION = "application";
    private static final String CONTEXT_STANDALONE = "standalone";
    private static final String RADIANT = "RADIANT";
    private static final String DIRE = "DIRE";

    /** Newest played-at time first; ties by the game id, newest-looking last, so the order is stable. */
    private static final Comparator<PersonalGameFact> NEWEST_FIRST = Comparator
            .comparing(PersonalGameFact::playedAt, Comparator.reverseOrder())
            .thenComparing(fact -> fact.gameKey().toString(), Comparator.reverseOrder());

    private final PersonalAnalyticsRepository repository;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    @Autowired
    public PersonalAnalyticsService(PersonalAnalyticsRepository repository, CurrentUserProvider currentUserProvider) {
        this(repository, currentUserProvider, Clock.systemUTC());
    }

    PersonalAnalyticsService(
            PersonalAnalyticsRepository repository,
            CurrentUserProvider currentUserProvider,
            Clock clock
    ) {
        this.repository = repository;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PersonalAnalyticsSnapshotResponse snapshot(AnalyticsFilters requestedFilters) {
        Population population = population(requestedFilters);
        List<PersonalGameFact> games = population.games();
        List<PersonalGameFact> timed = population.timedNewestFirst();
        int standalone = count(games, PersonalGameFact::standalone);
        int parsed = count(games, PersonalGameFact::parsed);

        PersonalAnalyticsSnapshotResponse.Coverage coverage = new PersonalAnalyticsSnapshotResponse.Coverage(
                games.size(),
                games.size() - standalone,
                standalone,
                parsed,
                games.size() - parsed,
                new PersonalAnalyticsSnapshotResponse.Excluded(
                        population.unknownOutcome(),
                        population.missingPlayedAt(),
                        count(games, fact -> fact.heroId() == null)),
                new PersonalAnalyticsSnapshotResponse.Imports(
                        population.imports().pending(),
                        population.imports().failed()));

        return new PersonalAnalyticsSnapshotResponse(
                population.asOf(),
                PersonalAnalyticsFiltersResponse.from(population.filters()),
                population.state(coverage.excluded().missingHero()),
                MINIMUM_SAMPLE,
                coverage,
                summary(games),
                heroes(games),
                new PersonalAnalyticsSnapshotResponse.TimeContext(
                        timed.isEmpty() ? null : timed.get(timed.size() - 1).playedAt(),
                        timed.isEmpty() ? null : timed.get(0).playedAt()),
                timed.stream().limit(MAX_RECENT_MATCHES).map(PersonalAnalyticsService::recentMatch).toList());
    }

    @Transactional(readOnly = true)
    public PersonalMatchHistoryResponse history(int page) {
        UUID profileId = requirePlayer().profileId();
        if (page < 0) {
            throw new BadRequestException("The page number must be non-negative.");
        }
        var rows = repository.history(profileId, page, MAX_RECENT_MATCHES);
        if (rows.isEmpty() && page > 0) {
            throw new BadRequestException("This page is outside your match history.");
        }
        return new PersonalMatchHistoryResponse(page, MAX_RECENT_MATCHES,
                rows.isEmpty() ? 0 : rows.getFirst().total(),
                rows.isEmpty() ? 0 : rows.getFirst().withDetails(),
                rows.stream().map(row -> recentMatch(row.game())).toList());
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PersonalAnalyticsFormResponse form(AnalyticsFilters requestedFilters) {
        Population population = population(requestedFilters);
        List<PersonalGameFact> games = population.games();
        List<PersonalGameFact> timed = population.timedNewestFirst();

        List<PersonalAnalyticsFormResponse.Window> windows = FORM_WINDOW_SIZES.stream()
                .map(size -> window(timed, size))
                .toList();

        PersonalAnalyticsFormResponse.Splits splits = new PersonalAnalyticsFormResponse.Splits(
                List.of(
                        split(RADIANT, games, fact -> RADIANT.equals(fact.side())),
                        split(DIRE, games, fact -> DIRE.equals(fact.side()))),
                count(games, fact -> !RADIANT.equals(fact.side()) && !DIRE.equals(fact.side())),
                List.of(
                        split(CONTEXT_APPLICATION, games, fact -> !fact.standalone()),
                        split(CONTEXT_STANDALONE, games, PersonalGameFact::standalone)));

        return new PersonalAnalyticsFormResponse(
                population.asOf(),
                PersonalAnalyticsFiltersResponse.from(population.filters()),
                population.state(count(games, fact -> fact.heroId() == null)),
                MINIMUM_SAMPLE,
                games.size(),
                windows,
                splits);
    }

    private Population population(AnalyticsFilters requestedFilters) {
        AuthenticatedActor actor = requirePlayer();
        AnalyticsFilters filters = ownFilters(requestedFilters, actor.profileId());
        OffsetDateTime asOf = OffsetDateTime.now(clock);
        boolean timeFiltered = filters.from() != null || filters.to() != null;

        List<PersonalGameFact> games = new ArrayList<>();
        int unknownOutcome = 0;
        int missingPlayedAt = 0;
        for (PersonalGameFact fact : repository.findGameFacts(actor.profileId(), filters)) {
            if (fact.won() != null && fact.playedAt() == null) {
                missingPlayedAt++;
            }
            if (timeFiltered && !inRange(fact.playedAt(), filters)) {
                continue;
            }
            if (fact.won() == null) {
                unknownOutcome++;
            } else {
                games.add(fact);
            }
        }

        List<PersonalGameFact> timed = games.stream()
                .filter(fact -> fact.playedAt() != null)
                .sorted(NEWEST_FIRST)
                .toList();
        return new Population(
                asOf,
                filters,
                List.copyOf(games),
                timed,
                unknownOutcome,
                missingPlayedAt,
                repository.countOwnImports(actor.profileId()));
    }

    private AuthenticatedActor requirePlayer() {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (actor.role() != ProfileRole.PLAYER) {
            throw new AccessDeniedException("Player profile role is required.");
        }

        return actor;
    }

    /** The requested filters bound to the actor's own profile; another profile is 403, a backwards range 400. */
    static AnalyticsFilters ownFilters(AnalyticsFilters requested, UUID profileId) {
        if (requested.profileId() != null && !requested.profileId().equals(profileId)) {
            throw new AccessDeniedException("Players can only view their own private analytics.");
        }
        if (requested.from() != null && requested.to() != null && !requested.from().isBefore(requested.to())) {
            throw new BadRequestException("Analytics time range is invalid.");
        }

        return requested.withProfileId(profileId);
    }

    private static boolean inRange(OffsetDateTime playedAt, AnalyticsFilters filters) {
        if (playedAt == null) {
            return false;
        }

        return (filters.from() == null || !playedAt.isBefore(filters.from()))
                && (filters.to() == null || playedAt.isBefore(filters.to()));
    }

    private static PersonalAnalyticsSnapshotResponse.Summary summary(List<PersonalGameFact> games) {
        Totals totals = Totals.of(games);
        return new PersonalAnalyticsSnapshotResponse.Summary(
                totals.games(),
                totals.wins(),
                totals.games() - totals.wins(),
                totals.winRate(),
                average(games, fact -> fact.kills()),
                average(games, fact -> fact.deaths()),
                average(games, fact -> fact.assists()),
                totals.kda(),
                average(games, PersonalGameFact::goldPerMinute),
                average(games, PersonalGameFact::experiencePerMinute),
                average(games, PersonalGameFact::heroDamage));
    }

    private static List<PersonalAnalyticsSnapshotResponse.Hero> heroes(List<PersonalGameFact> games) {
        Map<UUID, List<PersonalGameFact>> byHero = new LinkedHashMap<>();
        for (PersonalGameFact fact : games) {
            if (fact.heroId() != null) {
                byHero.computeIfAbsent(fact.heroId(), heroId -> new ArrayList<>()).add(fact);
            }
        }

        return byHero.values().stream()
                .map(heroGames -> {
                    PersonalGameFact first = heroGames.get(0);
                    Totals totals = Totals.of(heroGames);
                    return new PersonalAnalyticsSnapshotResponse.Hero(
                            first.heroId(),
                            first.dotaHeroId(),
                            first.heroName(),
                            first.heroIconUrl(),
                            totals.games(),
                            totals.wins(),
                            totals.games() - totals.wins(),
                            totals.winRate(),
                            totals.kda());
                })
                .sorted(Comparator
                        .comparingInt(PersonalAnalyticsSnapshotResponse.Hero::games).reversed()
                        .thenComparing(PersonalAnalyticsSnapshotResponse.Hero::winRate,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(PersonalAnalyticsSnapshotResponse.Hero::name,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(MAX_HEROES)
                .toList();
    }

    private static PersonalAnalyticsSnapshotResponse.RecentMatch recentMatch(PersonalGameFact fact) {
        return new PersonalAnalyticsSnapshotResponse.RecentMatch(
                fact.matchGameId(),
                fact.dotaMatchId(),
                fact.playedAt(),
                fact.standalone() ? CONTEXT_STANDALONE : CONTEXT_APPLICATION,
                fact.tournamentName(),
                fact.teamName(),
                fact.heroId(),
                fact.heroName(),
                fact.heroIconUrl(),
                fact.side(),
                Boolean.TRUE.equals(fact.won()),
                fact.kills(),
                fact.deaths(),
                fact.assists(),
                fact.goldPerMinute(),
                fact.experiencePerMinute(),
                fact.durationSeconds(),
                fact.parsed());
    }

    private static PersonalAnalyticsFormResponse.Window window(List<PersonalGameFact> newestFirst, int size) {
        int currentEnd = Math.min(size, newestFirst.size());
        int previousEnd = Math.min(currentEnd + size, newestFirst.size());
        PersonalAnalyticsFormResponse.WindowStats current = windowStats(newestFirst.subList(0, currentEnd));
        PersonalAnalyticsFormResponse.WindowStats previous =
                windowStats(newestFirst.subList(currentEnd, previousEnd));
        boolean complete = current.games() == size;
        return new PersonalAnalyticsFormResponse.Window(
                size,
                current,
                previous,
                complete,
                complete && previous.games() == size);
    }

    private static PersonalAnalyticsFormResponse.WindowStats windowStats(List<PersonalGameFact> newestFirst) {
        Totals totals = Totals.of(newestFirst);
        return new PersonalAnalyticsFormResponse.WindowStats(
                totals.games(),
                totals.wins(),
                totals.games() - totals.wins(),
                totals.winRate(),
                totals.kda(),
                average(newestFirst, PersonalGameFact::goldPerMinute),
                average(newestFirst, PersonalGameFact::experiencePerMinute),
                newestFirst.isEmpty() ? null : newestFirst.get(newestFirst.size() - 1).playedAt(),
                newestFirst.isEmpty() ? null : newestFirst.get(0).playedAt(),
                newestFirst.stream().map(fact -> Boolean.TRUE.equals(fact.won()) ? "W" : "L").toList());
    }

    private static PersonalAnalyticsFormResponse.Split split(
            String key,
            List<PersonalGameFact> games,
            Predicate<PersonalGameFact> belongs
    ) {
        Totals totals = Totals.of(games.stream().filter(belongs).toList());
        return new PersonalAnalyticsFormResponse.Split(
                key,
                totals.games(),
                totals.wins(),
                totals.games() - totals.wins(),
                totals.winRate(),
                totals.kda(),
                totals.games() < MINIMUM_SAMPLE);
    }

    private static int count(List<PersonalGameFact> games, Predicate<PersonalGameFact> predicate) {
        return (int) games.stream().filter(predicate).count();
    }

    /** The average of the values that are present; null when none is. */
    private static BigDecimal average(List<PersonalGameFact> games, Function<PersonalGameFact, Integer> value) {
        long sum = 0;
        int present = 0;
        for (PersonalGameFact fact : games) {
            Integer number = value.apply(fact);
            if (number != null) {
                sum += number;
                present++;
            }
        }

        return present == 0 ? null : ratio(sum, present, 1);
    }

    private static BigDecimal ratio(long numerator, long denominator, int multiplier) {
        return BigDecimal.valueOf(numerator * (long) multiplier)
                .divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private record Totals(int games, int wins, long kills, long deaths, long assists) {

        static Totals of(List<PersonalGameFact> games) {
            int wins = 0;
            long kills = 0;
            long deaths = 0;
            long assists = 0;
            for (PersonalGameFact fact : games) {
                if (Boolean.TRUE.equals(fact.won())) {
                    wins++;
                }
                kills += fact.kills();
                deaths += fact.deaths();
                assists += fact.assists();
            }

            return new Totals(games.size(), wins, kills, deaths, assists);
        }

        BigDecimal winRate() {
            return games == 0 ? null : ratio(wins, games, 100);
        }

        /** (kills + assists) / deaths, with at least one death, as the other analytics compute it. */
        BigDecimal kda() {
            return games == 0 ? null : ratio(kills + assists, Math.max(deaths, 1), 1);
        }
    }

    private record Population(
            OffsetDateTime asOf,
            AnalyticsFilters filters,
            List<PersonalGameFact> games,
            List<PersonalGameFact> timedNewestFirst,
            int unknownOutcome,
            int missingPlayedAt,
            ImportCounts imports
    ) {

        PersonalAnalyticsState state(int missingHero) {
            if (games.isEmpty()) {
                return PersonalAnalyticsState.EMPTY;
            }
            if (games.size() < MINIMUM_SAMPLE) {
                return PersonalAnalyticsState.INSUFFICIENT_DATA;
            }
            if (unknownOutcome + missingPlayedAt + missingHero > 0 || imports.pending() > 0) {
                return PersonalAnalyticsState.PARTIAL;
            }

            return PersonalAnalyticsState.OK;
        }
    }
}

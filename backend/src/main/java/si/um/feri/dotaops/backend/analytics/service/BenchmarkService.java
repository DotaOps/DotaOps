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
import java.util.Set;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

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
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

/**
 * Benchmarks (#165, docs/reference/analytics-benchmarks.md): the player's own games against OpenDota's per-hero percentiles, and
 * a team's players against the DotaOps cohort at their position, with mid-rank percentiles.
 */
@Service
public class BenchmarkService {

    public static final int MINIMUM_GAMES = 5;
    public static final int MINIMUM_COHORT = 8;
    public static final int DEFAULT_WINDOW = 20;
    static final Set<Integer> WINDOWS = Set.of(10, 20, 50);
    static final List<String> PERSONAL_KEYS = List.of(
            "gold_per_min",
            "xp_per_min",
            "kills_per_min",
            "deaths_per_min",
            "assists_per_min",
            "last_hits_per_min",
            "denies_per_min",
            "hero_damage_per_min",
            "tower_damage",
            "hero_healing_per_min");
    static final String PERSONAL_COHORT = "All players on the same hero, as computed by OpenDota at import time";

    private static final BigDecimal HUNDRED = BigDecimal.valueOf(100);

    private final BenchmarkRepository repository;
    private final TeamAnalyticsRepository teamAnalyticsRepository;
    private final TeamAnalyticsService teamAnalyticsService;
    private final TeamRepository teamRepository;
    private final TournamentRepository tournamentRepository;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    @Autowired
    public BenchmarkService(
            BenchmarkRepository repository,
            TeamAnalyticsRepository teamAnalyticsRepository,
            TeamAnalyticsService teamAnalyticsService,
            TeamRepository teamRepository,
            TournamentRepository tournamentRepository,
            CurrentUserProvider currentUserProvider
    ) {
        this(repository, teamAnalyticsRepository, teamAnalyticsService, teamRepository, tournamentRepository,
                currentUserProvider, Clock.systemUTC());
    }

    BenchmarkService(
            BenchmarkRepository repository,
            TeamAnalyticsRepository teamAnalyticsRepository,
            TeamAnalyticsService teamAnalyticsService,
            TeamRepository teamRepository,
            TournamentRepository tournamentRepository,
            CurrentUserProvider currentUserProvider,
            Clock clock
    ) {
        this.repository = repository;
        this.teamAnalyticsRepository = teamAnalyticsRepository;
        this.teamAnalyticsService = teamAnalyticsService;
        this.teamRepository = teamRepository;
        this.tournamentRepository = tournamentRepository;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public PersonalBenchmarksResponse personal(Integer requestedWindow, AnalyticsFilters filters) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (actor.role() != ProfileRole.PLAYER) {
            throw new AccessDeniedException("Player profile role is required.");
        }
        int window = requestedWindow == null ? DEFAULT_WINDOW : requestedWindow;
        if (!WINDOWS.contains(window)) {
            throw new BadRequestException("Benchmark window must be 10, 20 or 50 games.");
        }
        if (filters.from() != null && filters.to() != null && !filters.from().isBefore(filters.to())) {
            throw new BadRequestException("Analytics time range is invalid.");
        }

        Map<UUID, Game> games = new LinkedHashMap<>();
        for (PersonalBenchmarkValue value : repository.findPersonalValues(actor.requireProfileId(), filters)) {
            Game game = games.computeIfAbsent(value.gameKey(), key -> new Game(key, value.playedAt()));
            if (value.key() != null && PERSONAL_KEYS.contains(value.key()) && value.pct() != null) {
                game.values.put(value.key(), value);
            }
        }
        List<Game> withBenchmarks = games.values().stream()
                .filter(game -> !game.values.isEmpty())
                .sorted(Comparator.comparing((Game game) -> game.playedAt).reversed()
                        .thenComparing(game -> game.key.toString(), Comparator.reverseOrder()))
                .limit(window)
                .toList();
        int withoutBenchmarks = (int) games.values().stream().filter(game -> game.values.isEmpty()).count();

        List<PersonalBenchmarksResponse.Metric> metrics = new ArrayList<>();
        for (String key : PERSONAL_KEYS) {
            List<BigDecimal> percentiles = new ArrayList<>();
            List<BigDecimal> raws = new ArrayList<>();
            for (Game game : withBenchmarks) {
                PersonalBenchmarkValue value = game.values.get(key);
                if (value != null) {
                    percentiles.add(value.pct().multiply(HUNDRED));
                    if (value.raw() != null) {
                        raws.add(value.raw());
                    }
                }
            }
            boolean enough = percentiles.size() >= MINIMUM_GAMES;
            metrics.add(new PersonalBenchmarksResponse.Metric(
                    key,
                    percentiles.size(),
                    enough ? Percentiles.median(percentiles).setScale(0, RoundingMode.HALF_UP).intValueExact() : null,
                    scale(Percentiles.median(raws)),
                    enough ? PersonalAnalyticsState.OK : PersonalAnalyticsState.INSUFFICIENT_DATA));
        }

        return new PersonalBenchmarksResponse(
                OffsetDateTime.now(clock),
                PERSONAL_COHORT,
                window,
                withBenchmarks.size(),
                withoutBenchmarks,
                MINIMUM_GAMES,
                sampleState(withBenchmarks.size()),
                metrics);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TeamBenchmarksResponse team(UUID teamId, AnalyticsFilters filters) {
        if (filters.from() != null && filters.to() != null && !filters.from().isBefore(filters.to())) {
            throw new BadRequestException("Analytics time range is invalid.");
        }
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
        String access = teamAnalyticsService.authorize(team, filters);
        String tournamentName = null;
        if (filters.tournamentId() != null) {
            tournamentName = tournamentRepository.findById(filters.tournamentId())
                    .map(Tournament::title)
                    .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", filters.tournamentId()));
        }

        List<BenchmarkCohortEntry> cohort = repository.findCohort(
                teamId,
                filters.tournamentId(),
                TeamAnalyticsService.ACCESS_ORGANIZER.equals(access),
                filters.from(),
                filters.to());
        Set<UUID> currentMembers = teamAnalyticsRepository.findCurrentMemberIds(teamId);

        List<TeamBenchmarksResponse.Player> players = teamPlayers(cohort).stream()
                .map(entry -> new TeamBenchmarksResponse.Player(
                        entry.profileId(),
                        entry.displayName(),
                        entry.position(),
                        entry.games(),
                        currentMembers.contains(entry.profileId()),
                        teamMetrics(entry, cohort)))
                .toList();

        return new TeamBenchmarksResponse(
                OffsetDateTime.now(clock),
                new TeamBenchmarksResponse.TeamRef(team.id(), team.name()),
                new TeamBenchmarksResponse.Scope(access, filters.tournamentId(), tournamentName, filters.from(),
                        filters.to()),
                tournamentName == null
                        ? "Players at the same position in every tournament you can see, with at least "
                        + MINIMUM_GAMES + " games"
                        : "Players at the same position in " + tournamentName + " with at least "
                        + MINIMUM_GAMES + " games",
                MINIMUM_GAMES,
                MINIMUM_COHORT,
                players);
    }

    /**
     * The team's players, each at the position where they played the most games for the team (the lower position on
     * a tie), and only when they reach the minimum games there.
     */
    static List<BenchmarkCohortEntry> teamPlayers(List<BenchmarkCohortEntry> cohort) {
        Map<UUID, BenchmarkCohortEntry> chosen = new LinkedHashMap<>();
        for (BenchmarkCohortEntry entry : cohort) {
            if (entry.teamGames() == 0) {
                continue;
            }
            chosen.merge(entry.profileId(), entry, (current, candidate) ->
                    candidate.teamGames() > current.teamGames()
                            || (candidate.teamGames() == current.teamGames()
                            && candidate.position() < current.position()) ? candidate : current);
        }
        return chosen.values().stream()
                .filter(entry -> entry.games() >= MINIMUM_GAMES)
                .sorted(Comparator.comparingInt(BenchmarkCohortEntry::position)
                        .thenComparing(BenchmarkCohortEntry::games, Comparator.reverseOrder())
                        .thenComparing(BenchmarkCohortEntry::displayName))
                .toList();
    }

    static List<TeamBenchmarksResponse.Metric> teamMetrics(
            BenchmarkCohortEntry player,
            List<BenchmarkCohortEntry> cohort
    ) {
        List<TeamBenchmarksResponse.Metric> metrics = new ArrayList<>();
        for (TeamBenchmarkMetric metric : TeamBenchmarkMetric.values()) {
            List<BigDecimal> values = cohort.stream()
                    .filter(entry -> entry.position() == player.position() && entry.games() >= MINIMUM_GAMES)
                    .map(entry -> entry.metrics().get(metric))
                    .filter(value -> value.value() != null && value.games() >= MINIMUM_GAMES)
                    .map(BenchmarkCohortEntry.MetricValue::value)
                    .toList();
            BenchmarkCohortEntry.MetricValue own = player.metrics().get(metric);
            boolean inCohort = own.value() != null && own.games() >= MINIMUM_GAMES;
            boolean enough = inCohort && values.size() >= MINIMUM_COHORT;
            metrics.add(new TeamBenchmarksResponse.Metric(
                    metric.key(),
                    metric.higherIsBetter(),
                    scale(own.value()),
                    own.games(),
                    values.size(),
                    values.size() >= MINIMUM_COHORT ? scale(Percentiles.median(values)) : null,
                    enough ? Percentiles.midRank(values, own.value(), metric.higherIsBetter()) : null,
                    enough ? PersonalAnalyticsState.OK : PersonalAnalyticsState.INSUFFICIENT_DATA));
        }
        return metrics;
    }

    private static PersonalAnalyticsState sampleState(int games) {
        if (games == 0) {
            return PersonalAnalyticsState.EMPTY;
        }
        return games < MINIMUM_GAMES ? PersonalAnalyticsState.INSUFFICIENT_DATA : PersonalAnalyticsState.OK;
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static final class Game {

        private final UUID key;
        private final OffsetDateTime playedAt;
        private final Map<String, PersonalBenchmarkValue> values = new LinkedHashMap<>();

        private Game(UUID key, OffsetDateTime playedAt) {
            this.key = key;
            this.playedAt = playedAt;
        }
    }
}

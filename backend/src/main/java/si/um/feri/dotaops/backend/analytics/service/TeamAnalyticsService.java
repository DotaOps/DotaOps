package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.domain.TeamPlayerFact;
import si.um.feri.dotaops.backend.analytics.repository.TeamAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.web.PersonalAnalyticsState;
import si.um.feri.dotaops.backend.analytics.web.TeamAnalyticsResponse;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamMemberRepository;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

/**
 * Team Analytics V1 (#169): one team's results, form, series, hero pool, player contributions and tournament splits,
 * from application-linked games only. Players are counted for the team they played for in each game, so a roster
 * change does not rewrite history. Members read their own team; admins read a team inside one tournament; organizers
 * get no analytics (docs/reference/analytics-source-and-scope.md, section 9).
 */
@Service
public class TeamAnalyticsService {

    public static final int MINIMUM_SAMPLE = 5;
    static final int FORM_GAMES = 10;
    static final int MAX_SERIES = 20;
    static final int MAX_HEROES = 20;

    static final String ACCESS_MEMBER = "member";
    static final String ACCESS_ORGANIZER = "organizer";

    private static final Comparator<TeamGameFact> NEWEST_FIRST = Comparator
            .comparing(TeamGameFact::playedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(game -> game.matchGameId().toString(), Comparator.reverseOrder());

    private final TeamAnalyticsRepository repository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final TournamentRepository tournamentRepository;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    @Autowired
    public TeamAnalyticsService(
            TeamAnalyticsRepository repository,
            TeamRepository teamRepository,
            TeamMemberRepository teamMemberRepository,
            TournamentRepository tournamentRepository,
            CurrentUserProvider currentUserProvider
    ) {
        this(repository, teamRepository, teamMemberRepository, tournamentRepository, currentUserProvider,
                Clock.systemUTC());
    }

    TeamAnalyticsService(
            TeamAnalyticsRepository repository,
            TeamRepository teamRepository,
            TeamMemberRepository teamMemberRepository,
            TournamentRepository tournamentRepository,
            CurrentUserProvider currentUserProvider,
            Clock clock
    ) {
        this.repository = repository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.tournamentRepository = tournamentRepository;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public TeamAnalyticsResponse teamAnalytics(UUID teamId, AnalyticsFilters filters) {
        if (filters.from() != null && filters.to() != null && !filters.from().isBefore(filters.to())) {
            throw new BadRequestException("Analytics time range is invalid.");
        }
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
        String access = authorize(team, filters);
        OffsetDateTime asOf = OffsetDateTime.now(clock);
        boolean timeFiltered = filters.from() != null || filters.to() != null;

        List<TeamGameFact> inScope = new ArrayList<>();
        int missingPlayedAt = 0;
        for (TeamGameFact game : repository.findGames(teamId, filters)) {
            if (game.won() != null && game.playedAt() == null) {
                missingPlayedAt++;
            }
            if (!timeFiltered || inRange(game.playedAt(), filters)) {
                inScope.add(game);
            }
        }
        List<TeamGameFact> decided = inScope.stream().filter(game -> game.won() != null).toList();
        int unknownOutcome = inScope.size() - decided.size();
        // A decided game without all ten player rows is partial: out of the metrics, reported in coverage (#170).
        List<TeamGameFact> games = decided.stream().filter(TeamGameFact::complete).toList();
        int incompleteGames = decided.size() - games.size();
        Set<UUID> eligibleIds = new HashSet<>();
        games.forEach(game -> eligibleIds.add(game.matchGameId()));
        Map<UUID, TeamGameFact> gamesById = new LinkedHashMap<>();
        games.forEach(game -> gamesById.put(game.matchGameId(), game));

        List<TeamPlayerFact> rows = repository.findPlayers(teamId, filters).stream()
                .filter(row -> eligibleIds.contains(row.matchGameId()))
                .toList();
        List<SeriesTally> series = series(inScope);

        return new TeamAnalyticsResponse(
                asOf,
                new TeamAnalyticsResponse.TeamRef(team.id(), team.name(), team.tag(), team.logoUrl()),
                new TeamAnalyticsResponse.Scope(access, filters.tournamentId(), filters.from(), filters.to(),
                        filters.heroId()),
                state(games.size(), unknownOutcome + missingPlayedAt + incompleteGames),
                MINIMUM_SAMPLE,
                new TeamAnalyticsResponse.Coverage(
                        games.size(),
                        series.size(),
                        unknownOutcome,
                        missingPlayedAt,
                        (int) rows.stream().filter(row -> row.profileId() == null).count(),
                        incompleteGames),
                summary(games, rows, series),
                form(games),
                series.stream()
                        .sorted(Comparator.comparing(SeriesTally::playedAt,
                                Comparator.nullsLast(Comparator.reverseOrder())))
                        .limit(MAX_SERIES)
                        .map(SeriesTally::toResponse)
                        .toList(),
                heroPool(rows, gamesById),
                players(rows, gamesById, repository.findCurrentMemberIds(teamId)),
                tournaments(games, series));
    }

    /**
     * The member path, or the admin path inside one tournament (access label {@code organizer}), for {@code team}; also
     * used by the team benchmarks (#165). Organizers get no analytics (6 December 2026).
     */
    String authorize(Team team, AnalyticsFilters filters) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (actor.role() == ProfileRole.PLAYER) {
            UUID profileId = actor.requireProfileId();
            if (!profileId.equals(team.captainProfileId()) && !teamMemberRepository.existsActive(team.id(), profileId)) {
                throw new AccessDeniedException("You can only view analytics for your own team.");
            }
            return ACCESS_MEMBER;
        }
        if (actor.role() == ProfileRole.ADMIN) {
            if (filters.tournamentId() == null) {
                throw new BadRequestException("Choose a tournament to view team analytics.");
            }
            tournamentRepository.findById(filters.tournamentId())
                    .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", filters.tournamentId()));
            if (!tournamentRepository.canManage(filters.tournamentId(), actor.requireProfileId(), actor.isAdmin())) {
                throw new AccessDeniedException("Only tournament organizers can view team analytics.");
            }
            return ACCESS_ORGANIZER;
        }

        throw new AccessDeniedException("You do not have permission to view team analytics.");
    }

    private static boolean inRange(OffsetDateTime playedAt, AnalyticsFilters filters) {
        return playedAt != null
                && (filters.from() == null || !playedAt.isBefore(filters.from()))
                && (filters.to() == null || playedAt.isBefore(filters.to()));
    }

    private static PersonalAnalyticsState state(int games, int excluded) {
        if (games == 0) {
            return PersonalAnalyticsState.EMPTY;
        }
        if (games < MINIMUM_SAMPLE) {
            return PersonalAnalyticsState.INSUFFICIENT_DATA;
        }
        return excluded > 0 ? PersonalAnalyticsState.PARTIAL : PersonalAnalyticsState.OK;
    }

    private static TeamAnalyticsResponse.Summary summary(
            List<TeamGameFact> games,
            List<TeamPlayerFact> rows,
            List<SeriesTally> series
    ) {
        int wins = count(games, game -> Boolean.TRUE.equals(game.won()));
        int seriesWon = (int) series.stream().filter(tally -> Boolean.TRUE.equals(tally.won())).count();
        int seriesLost = (int) series.stream().filter(tally -> Boolean.FALSE.equals(tally.won())).count();
        List<Integer> durations = games.stream().map(TeamGameFact::durationSeconds).filter(Objects::nonNull).toList();
        Map<UUID, int[]> perGame = new LinkedHashMap<>();
        for (TeamPlayerFact row : rows) {
            int[] totals = perGame.computeIfAbsent(row.matchGameId(), id -> new int[2]);
            totals[0] += row.kills();
            totals[1] += row.deaths();
        }

        return new TeamAnalyticsResponse.Summary(
                games.size(),
                wins,
                games.size() - wins,
                rate(wins, games.size()),
                seriesWon + seriesLost,
                seriesWon,
                seriesLost,
                rate(seriesWon, seriesWon + seriesLost),
                durations.isEmpty() ? null
                        : (int) Math.round(durations.stream().mapToInt(Integer::intValue).average().orElse(0)),
                perGame.isEmpty() ? null
                        : ratio(perGame.values().stream().mapToLong(totals -> totals[0]).sum(), perGame.size()),
                perGame.isEmpty() ? null
                        : ratio(perGame.values().stream().mapToLong(totals -> totals[1]).sum(), perGame.size()));
    }

    private static TeamAnalyticsResponse.Form form(List<TeamGameFact> games) {
        List<TeamGameFact> newest = games.stream()
                .filter(game -> game.playedAt() != null)
                .sorted(NEWEST_FIRST)
                .limit(FORM_GAMES)
                .toList();
        int wins = count(newest, game -> Boolean.TRUE.equals(game.won()));
        return new TeamAnalyticsResponse.Form(
                newest.size(),
                wins,
                newest.size() - wins,
                rate(wins, newest.size()),
                newest.stream().map(game -> Boolean.TRUE.equals(game.won()) ? "W" : "L").toList());
    }

    private static List<SeriesTally> series(List<TeamGameFact> inScope) {
        Map<UUID, SeriesTally> byMatch = new LinkedHashMap<>();
        for (TeamGameFact game : inScope) {
            byMatch.computeIfAbsent(game.matchId(), id -> new SeriesTally(game)).add(game);
        }
        return List.copyOf(byMatch.values());
    }

    private static List<TeamAnalyticsResponse.Hero> heroPool(
            List<TeamPlayerFact> rows,
            Map<UUID, TeamGameFact> gamesById
    ) {
        Map<UUID, List<TeamPlayerFact>> byHero = group(rows.stream().filter(row -> row.heroId() != null).toList(),
                TeamPlayerFact::heroId);
        return byHero.values().stream()
                .map(heroRows -> {
                    TeamPlayerFact first = heroRows.get(0);
                    Set<UUID> heroGames = new HashSet<>();
                    Set<UUID> players = new HashSet<>();
                    heroRows.forEach(row -> {
                        heroGames.add(row.matchGameId());
                        if (row.profileId() != null) {
                            players.add(row.profileId());
                        }
                    });
                    int wins = countWins(heroGames, gamesById);
                    return new TeamAnalyticsResponse.Hero(
                            first.heroId(),
                            first.dotaHeroId(),
                            first.heroName(),
                            first.heroIconUrl(),
                            heroGames.size(),
                            wins,
                            heroGames.size() - wins,
                            rate(wins, heroGames.size()),
                            players.size());
                })
                .sorted(Comparator.comparingInt(TeamAnalyticsResponse.Hero::games).reversed()
                        .thenComparing(TeamAnalyticsResponse.Hero::winRate,
                                Comparator.nullsLast(Comparator.reverseOrder()))
                        .thenComparing(TeamAnalyticsResponse.Hero::name,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .limit(MAX_HEROES)
                .toList();
    }

    private static List<TeamAnalyticsResponse.Player> players(
            List<TeamPlayerFact> rows,
            Map<UUID, TeamGameFact> gamesById,
            Set<UUID> currentMembers
    ) {
        Map<UUID, List<TeamPlayerFact>> byProfile = group(
                rows.stream().filter(row -> row.profileId() != null).toList(),
                TeamPlayerFact::profileId);
        return byProfile.entrySet().stream()
                .map(entry -> {
                    List<TeamPlayerFact> playerRows = entry.getValue();
                    Set<UUID> playerGames = new HashSet<>();
                    Set<UUID> heroes = new HashSet<>();
                    long kills = 0;
                    long deaths = 0;
                    long assists = 0;
                    OffsetDateTime first = null;
                    OffsetDateTime last = null;
                    for (TeamPlayerFact row : playerRows) {
                        playerGames.add(row.matchGameId());
                        if (row.heroId() != null) {
                            heroes.add(row.heroId());
                        }
                        kills += row.kills();
                        deaths += row.deaths();
                        assists += row.assists();
                        OffsetDateTime playedAt = gamesById.get(row.matchGameId()).playedAt();
                        if (playedAt != null) {
                            first = first == null || playedAt.isBefore(first) ? playedAt : first;
                            last = last == null || playedAt.isAfter(last) ? playedAt : last;
                        }
                    }
                    int wins = countWins(playerGames, gamesById);
                    return new TeamAnalyticsResponse.Player(
                            entry.getKey(),
                            playerRows.get(0).displayName(),
                            currentMembers.contains(entry.getKey()),
                            playerGames.size(),
                            wins,
                            playerGames.size() - wins,
                            rate(wins, playerGames.size()),
                            ratio(kills + assists, Math.max(deaths, 1)),
                            average(playerRows, TeamPlayerFact::goldPerMinute),
                            average(playerRows, TeamPlayerFact::experiencePerMinute),
                            heroes.size(),
                            first,
                            last);
                })
                .sorted(Comparator.comparingInt(TeamAnalyticsResponse.Player::games).reversed()
                        .thenComparing(TeamAnalyticsResponse.Player::displayName,
                                Comparator.nullsLast(Comparator.naturalOrder())))
                .toList();
    }

    private static List<TeamAnalyticsResponse.TournamentSplit> tournaments(
            List<TeamGameFact> games,
            List<SeriesTally> series
    ) {
        Map<UUID, List<TeamGameFact>> byTournament = group(games, TeamGameFact::tournamentId);
        return byTournament.values().stream()
                .map(tournamentGames -> {
                    TeamGameFact first = tournamentGames.get(0);
                    int wins = count(tournamentGames, game -> Boolean.TRUE.equals(game.won()));
                    List<SeriesTally> decided = series.stream()
                            .filter(tally -> first.tournamentId().equals(tally.tournamentId()) && tally.won() != null)
                            .toList();
                    OffsetDateTime latest = tournamentGames.stream().map(TeamGameFact::playedAt)
                            .filter(Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
                    return new SplitWithTime(latest, new TeamAnalyticsResponse.TournamentSplit(
                            first.tournamentId(),
                            first.tournamentName(),
                            tournamentGames.size(),
                            wins,
                            tournamentGames.size() - wins,
                            rate(wins, tournamentGames.size()),
                            decided.size(),
                            (int) decided.stream().filter(tally -> Boolean.TRUE.equals(tally.won())).count()));
                })
                .sorted(Comparator.comparing(SplitWithTime::latest, Comparator.nullsLast(Comparator.reverseOrder())))
                .map(SplitWithTime::split)
                .toList();
    }

    private static int countWins(Collection<UUID> gameIds, Map<UUID, TeamGameFact> gamesById) {
        return (int) gameIds.stream().filter(id -> Boolean.TRUE.equals(gamesById.get(id).won())).count();
    }

    private static <T> int count(List<T> items, java.util.function.Predicate<T> predicate) {
        return (int) items.stream().filter(predicate).count();
    }

    private static <T> Map<UUID, List<T>> group(List<T> items, Function<T, UUID> key) {
        Map<UUID, List<T>> groups = new LinkedHashMap<>();
        items.forEach(item -> groups.computeIfAbsent(key.apply(item), id -> new ArrayList<>()).add(item));
        return groups;
    }

    private static BigDecimal average(List<TeamPlayerFact> rows, Function<TeamPlayerFact, Integer> value) {
        long sum = 0;
        int present = 0;
        for (TeamPlayerFact row : rows) {
            Integer number = value.apply(row);
            if (number != null) {
                sum += number;
                present++;
            }
        }
        return present == 0 ? null : ratio(sum, present);
    }

    private static BigDecimal rate(long part, long whole) {
        return whole == 0 ? null : ratio(part * 100, whole);
    }

    private static BigDecimal ratio(long numerator, long denominator) {
        return BigDecimal.valueOf(numerator).divide(BigDecimal.valueOf(denominator), 2, RoundingMode.HALF_UP);
    }

    private record SplitWithTime(OffsetDateTime latest, TeamAnalyticsResponse.TournamentSplit split) {
    }

    /** One series (match) of the team, from the games of it that are in scope. */
    private static final class SeriesTally {

        private final TeamGameFact first;
        private int games;
        private int gamesWon;
        private OffsetDateTime playedAt;

        SeriesTally(TeamGameFact first) {
            this.first = first;
        }

        void add(TeamGameFact game) {
            games++;
            if (Boolean.TRUE.equals(game.won())) {
                gamesWon++;
            }
            if (game.playedAt() != null && (playedAt == null || game.playedAt().isBefore(playedAt))) {
                playedAt = game.playedAt();
            }
        }

        UUID tournamentId() {
            return first.tournamentId();
        }

        Boolean won() {
            return first.seriesWon();
        }

        OffsetDateTime playedAt() {
            return playedAt;
        }

        TeamAnalyticsResponse.Series toResponse() {
            return new TeamAnalyticsResponse.Series(
                    first.matchId(),
                    first.tournamentId(),
                    first.tournamentName(),
                    first.roundName(),
                    first.opponentId(),
                    first.opponentName(),
                    playedAt,
                    first.bestOf(),
                    games,
                    gamesWon,
                    first.seriesScoreFor(),
                    first.seriesScoreAgainst(),
                    first.seriesWon() == null ? "UNDECIDED" : first.seriesWon() ? "WON" : "LOST");
        }
    }
}

package si.um.feri.dotaops.backend.analytics.service;

import java.time.Clock;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.HashSet;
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
import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics;
import si.um.feri.dotaops.backend.analytics.domain.PublicTournamentAnalytics.Tournament;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.domain.TeamPlayerFact;
import si.um.feri.dotaops.backend.analytics.insight.InsightEngine;
import si.um.feri.dotaops.backend.analytics.insight.InsightFeed;
import si.um.feri.dotaops.backend.analytics.insight.MatchInsightRules;
import si.um.feri.dotaops.backend.analytics.insight.PersonalInsightRules;
import si.um.feri.dotaops.backend.analytics.insight.TeamInsightRules;
import si.um.feri.dotaops.backend.analytics.insight.TournamentInsightRules;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesGameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesHeader;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesPlayerRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.GameRow;
import si.um.feri.dotaops.backend.analytics.repository.TeamAnalyticsRepository;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;

/**
 * The insight feeds (docs/reference/insights.md, 35. Implementiraj confidence-aware Insight Feed). Each feed reads exactly the
 * data and access rules of the analytics it comes from: the personal feed the player's own games like Hero Analytics
 * V2, the team feed the games of Team Analytics behind the same member or organizer check, and the tournament and
 * match feeds the public selections of the tournament tab and the series panel.
 */
@Service
public class InsightFeedService {

    static final String ACCESS_SELF = "self";
    static final String ACCESS_PUBLIC = "public";
    static final String PROFILE_LINKED = "profile-linked";
    static final String APPLICATION_LINKED = "application-linked";

    private final PersonalAnalyticsRepository personalRepository;
    private final TeamAnalyticsRepository teamAnalyticsRepository;
    private final TeamRepository teamRepository;
    private final TeamAnalyticsService teamAnalyticsService;
    private final PublicTournamentAnalyticsRepository tournamentRepository;
    private final PublicSeriesRepository seriesRepository;
    private final CurrentUserProvider currentUserProvider;
    private final Clock clock;

    @Autowired
    public InsightFeedService(
            PersonalAnalyticsRepository personalRepository,
            TeamAnalyticsRepository teamAnalyticsRepository,
            TeamRepository teamRepository,
            TeamAnalyticsService teamAnalyticsService,
            PublicTournamentAnalyticsRepository tournamentRepository,
            PublicSeriesRepository seriesRepository,
            CurrentUserProvider currentUserProvider
    ) {
        this(personalRepository, teamAnalyticsRepository, teamRepository, teamAnalyticsService, tournamentRepository,
                seriesRepository, currentUserProvider, Clock.systemUTC());
    }

    InsightFeedService(
            PersonalAnalyticsRepository personalRepository,
            TeamAnalyticsRepository teamAnalyticsRepository,
            TeamRepository teamRepository,
            TeamAnalyticsService teamAnalyticsService,
            PublicTournamentAnalyticsRepository tournamentRepository,
            PublicSeriesRepository seriesRepository,
            CurrentUserProvider currentUserProvider,
            Clock clock
    ) {
        this.personalRepository = personalRepository;
        this.teamAnalyticsRepository = teamAnalyticsRepository;
        this.teamRepository = teamRepository;
        this.teamAnalyticsService = teamAnalyticsService;
        this.tournamentRepository = tournamentRepository;
        this.seriesRepository = seriesRepository;
        this.currentUserProvider = currentUserProvider;
        this.clock = clock;
    }

    /** The signed-in player's own games, standalone ones included unless a team or tournament filter is set. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public InsightFeed personal(AnalyticsFilters requestedFilters) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (actor.role() != ProfileRole.PLAYER) {
            throw new AccessDeniedException("Player profile role is required.");
        }
        AnalyticsFilters filters = PersonalAnalyticsService.ownFilters(requestedFilters.withHeroId(null),
                actor.profileId());
        PersonalInsightRules.Population population = PersonalInsightRules.population(
                personalRepository.findHeroGameFacts(actor.profileId(), filters), filters);
        List<HeroGameFact> games = population.games();

        return InsightEngine.feed(
                OffsetDateTime.now(clock),
                new InsightFeed.Scope(InsightFeed.ScopeType.PERSONAL, actor.profileId(), null, null, ACCESS_SELF,
                        PROFILE_LINKED, new InsightFeed.Filters(filters.teamId(), filters.tournamentId(), null, null,
                        null, filters.from(), filters.to())),
                new InsightFeed.Population(
                        games.size(),
                        (int) games.stream().filter(HeroGameFact::standalone).count(),
                        population.excluded(),
                        first(games, HeroGameFact::playedAt),
                        last(games, HeroGameFact::playedAt)),
                PersonalInsightRules.evaluate(games));
    }

    /** A team's games behind the Team Analytics check: a member, or an organizer inside one tournament. */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public InsightFeed team(UUID teamId, AnalyticsFilters requestedFilters) {
        AnalyticsFilters filters = requestedFilters.withHeroId(null).withProfileId(null);
        if (filters.from() != null && filters.to() != null && !filters.from().isBefore(filters.to())) {
            throw new BadRequestException("Analytics time range is invalid.");
        }
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
        String access = teamAnalyticsService.authorize(team, filters);

        boolean timeFiltered = filters.from() != null || filters.to() != null;
        List<TeamGameFact> inScope = teamAnalyticsRepository.findGames(teamId, filters).stream()
                .filter(game -> !timeFiltered || inRange(game.playedAt(), filters))
                .toList();
        // As in Team Analytics: a winner and all ten player rows.
        List<TeamGameFact> games = inScope.stream()
                .filter(game -> game.won() != null && game.complete())
                .toList();
        Set<UUID> gameIds = new HashSet<>();
        games.forEach(game -> gameIds.add(game.matchGameId()));
        List<TeamPlayerFact> rows = teamAnalyticsRepository.findPlayers(teamId, filters).stream()
                .filter(row -> gameIds.contains(row.matchGameId()))
                .toList();

        InsightFeed.Subject subject = new InsightFeed.Subject(InsightFeed.SubjectType.TEAM, team.id(), team.name(),
                team.slug(), team.logoUrl());
        return InsightEngine.feed(
                OffsetDateTime.now(clock),
                new InsightFeed.Scope(InsightFeed.ScopeType.TEAM, team.id(), team.name(), team.slug(), access,
                        APPLICATION_LINKED, new InsightFeed.Filters(null, filters.tournamentId(), null, null,
                        null, filters.from(), filters.to())),
                new InsightFeed.Population(
                        games.size(),
                        null,
                        inScope.size() - games.size(),
                        first(games, TeamGameFact::playedAt),
                        last(games, TeamGameFact::playedAt)),
                TeamInsightRules.evaluate(subject, games, rows));
    }

    /** A public tournament under the Tournament Analytics filters; 404 when it is not public. */
    @Transactional(readOnly = true)
    public InsightFeed tournament(UUID tournamentId, PublicTournamentAnalyticsService.Request request) {
        request.validate();
        Tournament tournament = tournamentRepository.findTournament(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
        PublicTournamentAnalyticsService.Selection selection = PublicTournamentAnalyticsService.select(
                request,
                tournamentRepository.findSeries(tournamentId),
                tournamentRepository.findGames(tournamentId),
                tournamentRepository.findPlayerRows(tournamentId));
        List<GameRow> sample = selection.sample();

        return InsightEngine.feed(
                OffsetDateTime.now(clock),
                new InsightFeed.Scope(InsightFeed.ScopeType.TOURNAMENT, tournament.id(), tournament.title(),
                        tournament.slug(), ACCESS_PUBLIC, APPLICATION_LINKED, new InsightFeed.Filters(
                        request.teamId(), tournament.id(), request.stage(), request.groupId(), request.heroId(),
                        request.from(), request.to())),
                new InsightFeed.Population(
                        sample.size(),
                        null,
                        selection.played().size() - sample.size(),
                        first(sample, GameRow::playedAt),
                        last(sample, GameRow::playedAt)),
                TournamentInsightRules.evaluate(
                        new InsightFeed.Link(InsightFeed.LinkTarget.TOURNAMENT_ANALYTICS, tournament.id(),
                                tournament.slug()),
                        sample,
                        selection.rowsByGame(),
                        selection.played().size()));
    }

    /** One public series: its imported games with all ten player rows; 404 when it is not public. */
    @Transactional(readOnly = true)
    public InsightFeed match(UUID matchId) {
        SeriesHeader header = seriesRepository.findSeries(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
        List<SeriesGameRow> gameRows = seriesRepository.findGames(matchId);
        List<SeriesPlayerRow> playerRows = seriesRepository.findPlayerRows(matchId);
        Map<UUID, List<SeriesPlayerRow>> rowsByGame = new java.util.HashMap<>();
        for (SeriesPlayerRow row : playerRows) {
            rowsByGame.computeIfAbsent(row.gameId(), ignored -> new ArrayList<>()).add(row);
        }
        PublicSeriesAnalytics analytics = PublicSeriesService.assemble(header, gameRows, playerRows);
        List<SeriesGameRow> games = gameRows.stream()
                .filter(game -> PublicSeriesService.imported(game, rowsByGame.get(game.id()))
                        && PublicSeriesService.complete(game)
                        && rowsByGame.get(game.id()).size() >= TeamGameFact.FULL_LINEUP)
                .toList();
        int played = Math.max(analytics.coverage().gamesPlayed(), games.size());

        PublicSeriesAnalytics.Series series = header.series();
        return InsightEngine.feed(
                OffsetDateTime.now(clock),
                new InsightFeed.Scope(InsightFeed.ScopeType.MATCH, series.id(), title(series), null, ACCESS_PUBLIC,
                        APPLICATION_LINKED, new InsightFeed.Filters(null,
                        header.tournament() == null ? null : header.tournament().id(), null, null, null, null, null)),
                new InsightFeed.Population(
                        games.size(),
                        null,
                        played - games.size(),
                        first(games, SeriesGameRow::startedAt),
                        last(games, SeriesGameRow::startedAt)),
                MatchInsightRules.evaluate(series, games, rowsByGame, played));
    }

    private static String title(PublicSeriesAnalytics.Series series) {
        return name(series.teamA()) + " vs " + name(series.teamB());
    }

    private static String name(TeamRef team) {
        return team == null || team.name() == null ? "TBD" : team.name();
    }

    private static <T> OffsetDateTime first(List<T> games, Function<T, OffsetDateTime> playedAt) {
        return games.stream().map(playedAt).filter(Objects::nonNull).min(OffsetDateTime::compareTo).orElse(null);
    }

    private static <T> OffsetDateTime last(List<T> games, Function<T, OffsetDateTime> playedAt) {
        return games.stream().map(playedAt).filter(Objects::nonNull).max(OffsetDateTime::compareTo).orElse(null);
    }

    private static boolean inRange(OffsetDateTime playedAt, AnalyticsFilters filters) {
        return playedAt != null
                && (filters.from() == null || !playedAt.isBefore(filters.from()))
                && (filters.to() == null || playedAt.isBefore(filters.to()));
    }
}

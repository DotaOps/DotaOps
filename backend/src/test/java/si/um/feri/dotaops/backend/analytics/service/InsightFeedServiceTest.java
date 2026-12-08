package si.um.feri.dotaops.backend.analytics.service;

import java.time.Clock;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.insight.InsightFeed;
import si.um.feri.dotaops.backend.analytics.insight.InsightFixtures;
import si.um.feri.dotaops.backend.analytics.repository.PersonalAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository;
import si.um.feri.dotaops.backend.analytics.repository.TeamAnalyticsRepository;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamMemberRepository;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** The insight feeds read the data and follow the access rules of the analytics they come from. */
class InsightFeedServiceTest {

    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final UUID TEAM_ID = UUID.randomUUID();

    private final PersonalAnalyticsRepository personalRepository = mock(PersonalAnalyticsRepository.class);
    private final TeamAnalyticsRepository teamAnalyticsRepository = mock(TeamAnalyticsRepository.class);
    private final TeamRepository teamRepository = mock(TeamRepository.class);
    private final TeamMemberRepository teamMemberRepository = mock(TeamMemberRepository.class);
    private final PublicTournamentAnalyticsRepository tournamentRepository =
            mock(PublicTournamentAnalyticsRepository.class);
    private final PublicSeriesRepository seriesRepository = mock(PublicSeriesRepository.class);
    private final CurrentUserProvider currentUserProvider = mock(CurrentUserProvider.class);
    private final Clock clock = Clock.fixed(InsightFixtures.NOW.toInstant(), ZoneOffset.UTC);
    private final InsightFeedService service = new InsightFeedService(
            personalRepository,
            teamAnalyticsRepository,
            teamRepository,
            new TeamAnalyticsService(teamAnalyticsRepository, teamRepository, teamMemberRepository,
                    mock(TournamentRepository.class), currentUserProvider, clock),
            tournamentRepository,
            seriesRepository,
            currentUserProvider,
            clock);

    @BeforeEach
    void setUp() {
        Team team = mock(Team.class);
        when(team.id()).thenReturn(TEAM_ID);
        when(team.name()).thenReturn("Alpha");
        when(team.slug()).thenReturn("alpha");
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
    }

    @Test
    void personalFeedIsTheActorsOwnGamesWithStandaloneOnesCounted() {
        actAs(ProfileRole.PLAYER);
        List<HeroGameFact> facts = new ArrayList<>();
        for (int index = 0; index < 12; index++) {
            facts.add(InsightFixtures.personalGame(index + 1, index % 2 == 0, 5, 5, 5, 500, null, index < 4));
        }
        facts.add(InsightFixtures.personalGame(30, null, 5, 5, 5, 500, null, false));
        when(personalRepository.findHeroGameFacts(eq(PROFILE_ID), any())).thenReturn(facts);

        InsightFeed feed = service.personal(new AnalyticsFilters(null, null, null, UUID.randomUUID(), 10));

        ArgumentCaptor<AnalyticsFilters> filters = ArgumentCaptor.forClass(AnalyticsFilters.class);
        verify(personalRepository).findHeroGameFacts(eq(PROFILE_ID), filters.capture());
        assertThat(filters.getValue().profileId()).isEqualTo(PROFILE_ID);
        // A hero filter does not narrow the personal feed.
        assertThat(filters.getValue().heroId()).isNull();
        assertThat(feed.asOf()).isEqualTo(InsightFixtures.NOW);
        assertThat(feed.scope().type()).isEqualTo(InsightFeed.ScopeType.PERSONAL);
        assertThat(feed.scope().access()).isEqualTo("self");
        assertThat(feed.scope().linkage()).isEqualTo("profile-linked");
        assertThat(feed.population().games()).isEqualTo(12);
        assertThat(feed.population().standaloneGames()).isEqualTo(4);
        assertThat(feed.population().excludedGames()).isEqualTo(1);
        InsightFixtures.assertDescriptive(feed);
    }

    @Test
    void personalFeedIsForPlayersAndOnlyTheirOwnProfile() {
        actAs(ProfileRole.ADMIN);
        assertThatThrownBy(() -> service.personal(new AnalyticsFilters(null, null, null, null, 10)))
                .isInstanceOf(AccessDeniedException.class);

        actAs(ProfileRole.PLAYER);
        assertThatThrownBy(() -> service.personal(new AnalyticsFilters(null, null, UUID.randomUUID(), null, 10)))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(personalRepository);
    }

    @Test
    void teamFeedFollowsTheTeamAnalyticsCheck() {
        actAs(ProfileRole.PLAYER);
        when(teamMemberRepository.existsActive(TEAM_ID, PROFILE_ID)).thenReturn(false);
        assertThatThrownBy(() -> service.team(TEAM_ID, new AnalyticsFilters(null, TEAM_ID, null, null, 10)))
                .isInstanceOf(AccessDeniedException.class);

        actAs(ProfileRole.ADMIN);
        assertThatThrownBy(() -> service.team(TEAM_ID, new AnalyticsFilters(null, TEAM_ID, null, null, 10)))
                .isInstanceOf(BadRequestException.class);

        actAs(ProfileRole.ORGANIZER);
        assertThatThrownBy(() -> service.team(TEAM_ID, new AnalyticsFilters(UUID.randomUUID(), TEAM_ID, null, null,
                10))).isInstanceOf(AccessDeniedException.class);

        assertThatThrownBy(() -> service.team(UUID.randomUUID(), new AnalyticsFilters(null, null, null, null, 10)))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(teamAnalyticsRepository, never()).findGames(any(), any());
    }

    @Test
    void teamFeedCountsDecidedCompleteGamesOnly() {
        actAs(ProfileRole.PLAYER);
        when(teamMemberRepository.existsActive(TEAM_ID, PROFILE_ID)).thenReturn(true);
        List<TeamGameFact> games = new ArrayList<>();
        for (int index = 0; index < 6; index++) {
            games.add(InsightFixtures.teamGame(index + 1, true, 2000, 10));
        }
        games.add(InsightFixtures.teamGame(20, null, 2000, 10));
        games.add(InsightFixtures.teamGame(21, true, 2000, 9));
        when(teamAnalyticsRepository.findGames(eq(TEAM_ID), any())).thenReturn(games);

        InsightFeed feed = service.team(TEAM_ID, new AnalyticsFilters(null, TEAM_ID, null, null, 10));

        assertThat(feed.scope().type()).isEqualTo(InsightFeed.ScopeType.TEAM);
        assertThat(feed.scope().access()).isEqualTo("member");
        assertThat(feed.scope().linkage()).isEqualTo("application-linked");
        assertThat(feed.population().games()).isEqualTo(6);
        assertThat(feed.population().standaloneGames()).isNull();
        assertThat(feed.population().excludedGames()).isEqualTo(2);
        assertThat(feed.notEvaluated()).isNotEmpty();
        InsightFixtures.assertDescriptive(feed);
    }

    @Test
    void publicFeedsOfHiddenTournamentsAndSeriesAreNotFound() {
        UUID hidden = UUID.randomUUID();
        when(tournamentRepository.findTournament(hidden)).thenReturn(Optional.empty());
        when(seriesRepository.findSeries(hidden)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.tournament(hidden,
                new PublicTournamentAnalyticsService.Request(null, null, null, null, null, null)))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.match(hidden)).isInstanceOf(ResourceNotFoundException.class);
        verify(tournamentRepository, never()).findGames(any());
        verify(seriesRepository, never()).findPlayerRows(any());
    }

    private void actAs(ProfileRole role) {
        when(currentUserProvider.requireActor()).thenReturn(
                new AuthenticatedActor(UUID.randomUUID(), PROFILE_ID, "p@dotaops.local", null, role));
    }
}

package si.um.feri.dotaops.backend.analytics.service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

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
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamMemberRepository;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

class TeamAnalyticsServiceTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 4, 17, 0, 0, 0, ZoneOffset.UTC);
    private static final UUID TEAM_ID = UUID.randomUUID();
    private static final UUID PROFILE_ID = UUID.randomUUID();
    private static final UUID TOURNAMENT_ID = UUID.randomUUID();

    private final TeamAnalyticsRepository repository = mock(TeamAnalyticsRepository.class);
    private final TeamRepository teamRepository = mock(TeamRepository.class);
    private final TeamMemberRepository teamMemberRepository = mock(TeamMemberRepository.class);
    private final CurrentUserProvider currentUserProvider = mock(CurrentUserProvider.class);
    private final TeamAnalyticsService service = new TeamAnalyticsService(
            repository,
            teamRepository,
            teamMemberRepository,
            mock(TournamentRepository.class),
            currentUserProvider,
            Clock.fixed(Instant.from(NOW), ZoneOffset.UTC));

    private final List<TeamGameFact> games = new ArrayList<>();

    @BeforeEach
    void setUp() {
        Team team = mock(Team.class);
        when(team.id()).thenReturn(TEAM_ID);
        when(team.name()).thenReturn("Team");
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team));
        when(teamMemberRepository.existsActive(TEAM_ID, PROFILE_ID)).thenReturn(true);
        when(currentUserProvider.requireActor()).thenReturn(
                new AuthenticatedActor(UUID.randomUUID(), PROFILE_ID, "p@dotaops.local", null, ProfileRole.PLAYER));
        when(repository.findGames(eq(TEAM_ID), any())).thenAnswer(invocation -> List.copyOf(games));
        when(repository.findPlayers(eq(TEAM_ID), any())).thenReturn(List.<TeamPlayerFact>of());
        when(repository.findCurrentMemberIds(TEAM_ID)).thenReturn(Set.of(PROFILE_ID));
    }

    @Test
    void unfinishedSeriesIsUndecidedAndUnknownGamesMakeThePicturePartial() {
        UUID open = UUID.randomUUID();
        for (int index = 0; index < 5; index++) {
            games.add(game(UUID.randomUUID(), index + 1, true, true));
        }
        games.add(game(open, 30, true, null));
        games.add(game(open, 31, null, null)); // not decided yet

        TeamAnalyticsResponse response = service.teamAnalytics(TEAM_ID, noFilters());

        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.PARTIAL);
        assertThat(response.coverage().unknownOutcome()).isEqualTo(1);
        assertThat(response.summary().games()).isEqualTo(6);
        assertThat(response.summary().seriesPlayed()).isEqualTo(5);
        assertThat(response.summary().seriesWinRate()).isEqualByComparingTo("100.00");
        assertThat(response.series()).filteredOn(series -> series.matchId().equals(open))
                .singleElement()
                .satisfies(series -> {
                    assertThat(series.result()).isEqualTo("UNDECIDED");
                    assertThat(series.gamesInScope()).isEqualTo(2);
                    assertThat(series.gamesWon()).isEqualTo(1);
                });
        assertThat(response.form().results()).hasSize(6).first().isEqualTo("W");
    }

    @Test
    void decidedGameWithoutTenPlayerRowsIsLeftOutAndReported() {
        for (int index = 0; index < 5; index++) {
            games.add(game(UUID.randomUUID(), index + 1, true, true));
        }
        games.add(game(UUID.randomUUID(), 20, false, false, 9));

        TeamAnalyticsResponse response = service.teamAnalytics(TEAM_ID, noFilters());

        assertThat(response.summary().games()).isEqualTo(5);
        assertThat(response.summary().losses()).isZero();
        assertThat(response.coverage().games()).isEqualTo(5);
        assertThat(response.coverage().incompleteGames()).isEqualTo(1);
        assertThat(response.coverage().unknownOutcome()).isZero();
        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.PARTIAL);
        assertThat(response.form().results()).hasSize(5).containsOnly("W");
    }

    @Test
    void noGamesIsEmptyWithNullRates() {
        TeamAnalyticsResponse response = service.teamAnalytics(TEAM_ID, noFilters());

        assertThat(response.state()).isEqualTo(PersonalAnalyticsState.EMPTY);
        assertThat(response.summary().winRate()).isNull();
        assertThat(response.summary().avgTeamKills()).isNull();
        assertThat(response.summary().avgDurationSeconds()).isNull();
        assertThat(response.form().results()).isEmpty();
    }

    @Test
    void emptyTimeRangeIsRejected() {
        AnalyticsFilters filters = new AnalyticsFilters(null, TEAM_ID, null, null, NOW, NOW, 10);

        assertThatThrownBy(() -> service.teamAnalytics(TEAM_ID, filters)).isInstanceOf(BadRequestException.class);
    }

    private static AnalyticsFilters noFilters() {
        return new AnalyticsFilters(null, TEAM_ID, null, null, 10);
    }

    private static TeamGameFact game(UUID matchId, int hoursAgo, Boolean won, Boolean seriesWon) {
        return game(matchId, hoursAgo, won, seriesWon, TeamGameFact.FULL_LINEUP);
    }

    private static TeamGameFact game(UUID matchId, int hoursAgo, Boolean won, Boolean seriesWon, int playerRows) {
        return new TeamGameFact(
                UUID.randomUUID(), matchId, TOURNAMENT_ID, "Cup", "Final", NOW.minusHours(hoursAgo), 2000, won,
                UUID.randomUUID(), "Opponent", 3, null, null, seriesWon, playerRows);
    }
}

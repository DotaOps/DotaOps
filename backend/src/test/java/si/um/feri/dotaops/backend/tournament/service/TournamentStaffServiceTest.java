package si.um.feri.dotaops.backend.tournament.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.profile.domain.Profile;
import si.um.feri.dotaops.backend.profile.repository.ProfileRepository;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.dto.AddTournamentStaffRequest;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentStaffRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentStaffRepository.StaffMember;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TournamentStaffServiceTest {

    private static final UUID TOURNAMENT = UUID.randomUUID();
    private static final UUID OTHER_TOURNAMENT = UUID.randomUUID();
    private static final UUID OWNER = UUID.randomUUID();
    private static final UUID TARGET = UUID.randomUUID();
    private static final AuthenticatedActor ACTOR =
            new AuthenticatedActor(UUID.randomUUID(), OWNER, "owner@example.test", null, ProfileRole.ORGANIZER);

    private final TournamentRepository tournaments = mock(TournamentRepository.class);
    private final TournamentStaffRepository assignments = mock(TournamentStaffRepository.class);
    private final ProfileRepository profiles = mock(ProfileRepository.class);
    private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
    private final DatabaseActorContext audit = mock(DatabaseActorContext.class);
    private final TournamentStaffService service = new TournamentStaffService(tournaments, assignments, profiles, currentUser, audit);

    @Test
    void managerCanAssignAndRevokeARefereeOnlyWithinTheirTournament() {
        managedTournament();
        eligibleTarget();
        when(assignments.add(TOURNAMENT, TARGET, TournamentStaffRole.REFEREE)).thenReturn(true);
        when(assignments.remove(TOURNAMENT, TARGET)).thenReturn(true);

        assertThat(service.add(TOURNAMENT, new AddTournamentStaffRequest(" Ref ", TournamentStaffRole.REFEREE)).role())
                .isEqualTo("referee");
        service.remove(TOURNAMENT, TARGET);
        assertThatThrownBy(() -> service.remove(OTHER_TOURNAMENT, TARGET)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> service.list(OTHER_TOURNAMENT)).isInstanceOf(AccessDeniedException.class);

        verify(audit, org.mockito.Mockito.times(2)).apply(ACTOR);
        verify(assignments, never()).remove(OTHER_TOURNAMENT, TARGET);
    }

    @Test
    void tournamentOwnerCannotBeGrantedOrRemovedThroughStaffEndpoint() {
        managedTournament();
        when(assignments.findByTournamentId(TOURNAMENT, OWNER)).thenReturn(List.of(new StaffMember(OWNER, "Owner", "owner")));
        assertThat(service.list(TOURNAMENT).getFirst().removable()).isFalse();
        assertThatThrownBy(() -> service.add(TOURNAMENT, new AddTournamentStaffRequest("Ref", TournamentStaffRole.OWNER)))
                .isInstanceOf(BadRequestException.class);
        assertThatThrownBy(() -> service.remove(TOURNAMENT, OWNER)).isInstanceOf(ConflictException.class);
        verify(assignments, never()).add(any(), any(), any());
        verify(assignments, never()).remove(any(), any());
    }

    private void managedTournament() {
        Tournament tournament = mock(Tournament.class);
        when(tournament.organizerProfileId()).thenReturn(OWNER);
        when(tournament.status()).thenReturn(TournamentStatus.PUBLISHED);
        when(currentUser.requireActor()).thenReturn(ACTOR);
        when(tournaments.findById(TOURNAMENT)).thenReturn(Optional.of(tournament));
        when(tournaments.canManage(TOURNAMENT, OWNER, false)).thenReturn(true);
    }

    private void eligibleTarget() {
        Profile target = mock(Profile.class);
        when(target.id()).thenReturn(TARGET);
        when(target.nickname()).thenReturn("Ref");
        when(target.role()).thenReturn(ProfileRole.ORGANIZER);
        when(profiles.findByNickname("Ref")).thenReturn(Optional.of(target));
    }
}

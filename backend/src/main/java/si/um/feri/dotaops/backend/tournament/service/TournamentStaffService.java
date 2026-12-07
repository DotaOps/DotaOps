package si.um.feri.dotaops.backend.tournament.service;

import java.util.List;
import java.util.UUID;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.profile.repository.ProfileRepository;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.dto.AddTournamentStaffRequest;
import si.um.feri.dotaops.backend.tournament.dto.TournamentStaffResponse;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentStaffRepository;

@Service
public class TournamentStaffService {

    private final TournamentRepository tournamentRepository;
    private final TournamentStaffRepository staffRepository;
    private final ProfileRepository profileRepository;
    private final CurrentUserProvider currentUserProvider;
    private final DatabaseActorContext databaseActorContext;

    public TournamentStaffService(
            TournamentRepository tournamentRepository,
            TournamentStaffRepository staffRepository,
            ProfileRepository profileRepository,
            CurrentUserProvider currentUserProvider,
            DatabaseActorContext databaseActorContext
    ) {
        this.tournamentRepository = tournamentRepository;
        this.staffRepository = staffRepository;
        this.profileRepository = profileRepository;
        this.currentUserProvider = currentUserProvider;
        this.databaseActorContext = databaseActorContext;
    }

    @Transactional(readOnly = true)
    public List<TournamentStaffResponse> list(UUID tournamentId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        Tournament tournament = findManagedTournament(actor, tournamentId);
        return staffRepository.findByTournamentId(tournamentId, tournament.organizerProfileId()).stream()
                .map(staff -> new TournamentStaffResponse(
                        staff.profileId(), staff.nickname(), staff.role(),
                        tournament.status() != TournamentStatus.ARCHIVED
                                && !"owner".equals(staff.role()) && !actor.requireProfileId().equals(staff.profileId())))
                .toList();
    }

    @Transactional
    public TournamentStaffResponse add(UUID tournamentId, AddTournamentStaffRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        Tournament tournament = lockEditableTournament(actor, tournamentId);
        TournamentStaffRole role = request.role();
        if (role == null || role == TournamentStaffRole.OWNER) {
            throw new BadRequestException("Select organizer, referee or analyst.");
        }
        var target = profileRepository.findByNickname(request.nickname().trim())
                .filter(profile -> profile.role() == ProfileRole.ORGANIZER)
                .orElseThrow(() -> new BadRequestException("Enter the nickname of an organizer account."));
        if (target.id().equals(tournament.organizerProfileId())) {
            throw new ConflictException("This organizer already owns the tournament.");
        }

        databaseActorContext.apply(actor);
        if (!staffRepository.add(tournamentId, target.id(), role)) {
            throw new ConflictException("This organizer already has a staff assignment for the tournament.");
        }
        return new TournamentStaffResponse(target.id(), target.nickname(), role.databaseValue(), true);
    }

    @Transactional
    public void remove(UUID tournamentId, UUID profileId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        Tournament tournament = lockEditableTournament(actor, tournamentId);
        if (profileId.equals(tournament.organizerProfileId()) || profileId.equals(actor.requireProfileId())) {
            throw new ConflictException("You cannot remove the tournament owner or your own assignment.");
        }

        databaseActorContext.apply(actor);
        if (!staffRepository.remove(tournamentId, profileId)) {
            throw new ResourceNotFoundException("Removable tournament staff", "profileId", profileId);
        }
    }

    private Tournament lockEditableTournament(AuthenticatedActor actor, UUID tournamentId) {
        tournamentRepository.lockForUpdate(tournamentId);
        Tournament tournament = findManagedTournament(actor, tournamentId);
        if (tournament.status() == TournamentStatus.ARCHIVED) {
            throw new ConflictException("Staff cannot be changed for an archived tournament.");
        }
        return tournament;
    }

    private Tournament findManagedTournament(AuthenticatedActor actor, UUID tournamentId) {
        UUID profileId = actor.requireProfileId();
        if (!actor.isAdmin() && (actor.role() != ProfileRole.ORGANIZER
                || !tournamentRepository.canManage(tournamentId, profileId, false))) {
            throw new AccessDeniedException("Only a manager of this tournament can access its staff.");
        }
        return tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
    }
}

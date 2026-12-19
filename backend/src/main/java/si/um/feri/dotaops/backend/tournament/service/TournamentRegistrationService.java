package si.um.feri.dotaops.backend.tournament.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.ApiException;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.error.StaleStateException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxService;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamMemberRepository;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistration;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistrationStatus;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.dto.CreateTournamentRegistrationRequest;
import si.um.feri.dotaops.backend.tournament.dto.ReviewTournamentRegistrationRequest;
import si.um.feri.dotaops.backend.tournament.dto.TournamentRegistrationResponse;
import si.um.feri.dotaops.backend.tournament.repository.CreateTournamentRegistrationCommand;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRegistrationRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

@Service
public class TournamentRegistrationService {

    private final TournamentRegistrationRepository registrationRepository;
    private final TournamentRepository tournamentRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final CurrentUserProvider currentUserProvider;
    private final DatabaseActorContext databaseActorContext;
    private final NotificationOutboxService notificationOutboxService;

    public TournamentRegistrationService(
            TournamentRegistrationRepository registrationRepository,
            TournamentRepository tournamentRepository,
            TeamRepository teamRepository,
            TeamMemberRepository teamMemberRepository,
            CurrentUserProvider currentUserProvider,
            DatabaseActorContext databaseActorContext,
            NotificationOutboxService notificationOutboxService
    ) {
        this.registrationRepository = registrationRepository;
        this.tournamentRepository = tournamentRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.currentUserProvider = currentUserProvider;
        this.databaseActorContext = databaseActorContext;
        this.notificationOutboxService = notificationOutboxService;
    }

    @Transactional(readOnly = true)
    public List<TournamentRegistrationResponse> listOrganizerRegistrations(UUID tournamentId, String requestedStatus) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        ensureTournamentExists(tournamentId);
        ensureCanManage(actor, tournamentId);

        return registrationRepository.findByTournamentId(tournamentId, parseOptionalStatus(requestedStatus))
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TournamentRegistrationResponse> listTeamRegistrations(UUID teamId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
        ensureCanViewTeamRegistrations(actor, team);

        return registrationRepository.findByTeamId(teamId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public TournamentRegistrationResponse registerTeam(UUID tournamentId, CreateTournamentRegistrationRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        UUID profileId = actor.requireProfileId();
        tournamentRepository.lockForUpdate(tournamentId);
        Tournament tournament = ensureTournamentExists(tournamentId);
        Team team = teamRepository.findByIdForUpdate(request.teamId())
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", request.teamId()));

        ensureCanRegisterTeam(actor, team);
        ensureRegistrationWindowOpen(tournament);
        int rosterSize = tournament.settings().teamSize();
        boolean retry = checkPreviousApplication(tournament.id(), team.id());
        ensureRosterReady(team.id(), rosterSize);
        databaseActorContext.apply(actor);

        try {
            var command = new CreateTournamentRegistrationCommand(
                    tournament.id(), team.id(), profileId,
                    normalizeOptional(request.message()), normalizeEmail(request.contactEmail()));
            TournamentRegistration registration = retry
                    ? registrationRepository.reapply(command, rosterSize)
                    : registrationRepository.create(command, rosterSize);

            notificationOutboxService.createTeamApplicationSubmittedNotification(tournament, registration);
            return toResponse(registration);
        } catch (DataIntegrityViolationException exception) {
            throw registrationConstraintException(exception);
        }
    }

    @Transactional
    public TournamentRegistrationResponse approveRegistration(
            UUID tournamentId,
            UUID registrationId,
            ReviewTournamentRegistrationRequest request
    ) {
        return reviewRegistration(tournamentId, registrationId, TournamentRegistrationStatus.APPROVED, request);
    }

    @Transactional
    public TournamentRegistrationResponse rejectRegistration(
            UUID tournamentId,
            UUID registrationId,
            ReviewTournamentRegistrationRequest request
    ) {
        return reviewRegistration(tournamentId, registrationId, TournamentRegistrationStatus.REJECTED, request);
    }

    @Transactional
    public TournamentRegistrationResponse waitlistRegistration(
            UUID tournamentId,
            UUID registrationId,
            ReviewTournamentRegistrationRequest request
    ) {
        return reviewRegistration(tournamentId, registrationId, TournamentRegistrationStatus.WAITLISTED, request);
    }

    @Transactional
    public TournamentRegistrationResponse checkInRegistration(UUID tournamentId, UUID registrationId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        tournamentRepository.lockForUpdate(tournamentId);
        Tournament tournament = ensureTournamentExists(tournamentId);
        TournamentRegistration registration = findRegistration(tournamentId, registrationId);
        ensureCanCheckIn(actor, registration, tournamentId);
        if (registration.checkedInAt() != null) {
            return toResponse(registration);
        }
        ensureCheckInAllowed(tournament, registration);
        databaseActorContext.apply(actor);

        return registrationRepository.checkIn(registrationId, tournamentId)
                .map(this::toResponse)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament registration", "id", registrationId));
    }

    private TournamentRegistrationResponse reviewRegistration(
            UUID tournamentId,
            UUID registrationId,
            TournamentRegistrationStatus status,
            ReviewTournamentRegistrationRequest request
    ) {
        Integer seedNumber = request == null ? null : request.seedNumber();
        TournamentRegistrationStatus expectedStatus = request == null ? null : request.expectedStatus();
        AuthenticatedActor actor = currentUserProvider.requireActor();
        tournamentRepository.lockForUpdate(tournamentId);
        Tournament tournament = ensureTournamentExists(tournamentId);
        TournamentRegistration existing = findRegistration(tournamentId, registrationId);
        ensureCanManage(actor, tournamentId);
        if (request != null && request.expectedAttempt() != null && request.expectedAttempt() != existing.attempt()) {
            throw new StaleStateException("This team has reapplied. Reload the new application before reviewing it.");
        }
        if (existing.status() == status && (seedNumber == null || Objects.equals(existing.seedNumber(), seedNumber))) {
            // The same decision twice, or two organizers making it at once: the second one changes nothing.
            return toResponse(existing);
        }
        if (expectedStatus != null && expectedStatus != existing.status()) {
            throw new StaleStateException("This registration is now %s; reload it before reviewing it again."
                    .formatted(existing.status().databaseValue()));
        }
        if (existing.status() != status && !existing.status().canBeReviewedTo(status)) {
            throw new ConflictException("A registration cannot move from %s to %s."
                    .formatted(existing.status().databaseValue(), status.databaseValue()));
        }
        validateReview(status, seedNumber, tournament, existing);
        databaseActorContext.apply(actor);

        try {
            TournamentRegistration updated = registrationRepository.updateStatus(
                            registrationId,
                            tournamentId,
                            status,
                            actor.requireProfileId(),
                            seedNumber)
                    .orElseThrow(() -> new ResourceNotFoundException("Tournament registration", "id", registrationId));

            if (existing.status() != status) {
                notificationOutboxService.resolveTeamApplication(tournament, updated);
                notifyReviewResult(status, updated);
            }
            return toResponse(updated);
        } catch (DataIntegrityViolationException exception) {
            throw registrationConstraintException(exception);
        }
    }

    private void notifyReviewResult(TournamentRegistrationStatus status, TournamentRegistration registration) {
        if (status == TournamentRegistrationStatus.APPROVED) {
            notificationOutboxService.createTeamApplicationApprovedNotification(registration);
        } else if (status == TournamentRegistrationStatus.REJECTED) {
            notificationOutboxService.createTeamApplicationRejectedNotification(registration);
        }
    }

    private Tournament ensureTournamentExists(UUID tournamentId) {
        return tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
    }

    private TournamentRegistration findRegistration(UUID tournamentId, UUID registrationId) {
        return registrationRepository.findByIdAndTournamentId(registrationId, tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament registration", "id", registrationId));
    }

    private void ensureCanRegisterTeam(AuthenticatedActor actor, Team team) {
        UUID profileId = actor.requireProfileId();
        if (actor.role() == ProfileRole.PLAYER
                && profileId.equals(team.captainProfileId())
                && teamMemberRepository.existsActive(team.id(), profileId)) {
            return;
        }

        throw new AccessDeniedException("Only the team captain can register this team for a tournament.");
    }

    private void ensureCanViewTeamRegistrations(AuthenticatedActor actor, Team team) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()
                || (actor.role() == ProfileRole.PLAYER
                && teamMemberRepository.existsActive(team.id(), profileId))) {
            return;
        }

        throw new AccessDeniedException("Only active team members can view this team's tournament registrations.");
    }

    private boolean checkPreviousApplication(UUID tournamentId, UUID teamId) {
        var existing = registrationRepository.findByTournamentIdAndTeamId(tournamentId, teamId);
        if (existing.isEmpty()) {
            return false;
        }
        if (existing.get().status() != TournamentRegistrationStatus.REJECTED) {
            throw new ConflictException("Team is already registered for this tournament.");
        }
        if (existing.get().attempt() >= 2) {
            throw new ConflictException("This team has used both registration attempts for this tournament.");
        }
        return true;
    }

    private void ensureCanManage(AuthenticatedActor actor, UUID tournamentId) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()) {
            return;
        }

        if (actor.role() == ProfileRole.ORGANIZER
                && tournamentRepository.canManage(tournamentId, profileId, false)) {
            return;
        }

        throw new AccessDeniedException("Only the tournament owner, tournament organizers, or admins can manage registrations.");
    }

    private void ensureCanCheckIn(AuthenticatedActor actor, TournamentRegistration registration, UUID tournamentId) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()) {
            return;
        }

        if (actor.role() == ProfileRole.ORGANIZER
                && tournamentRepository.canManage(tournamentId, profileId, false)) {
            return;
        }

        Team team = teamRepository.findByIdForUpdate(registration.teamId())
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", registration.teamId()));
        if (actor.role() == ProfileRole.PLAYER
                && profileId.equals(team.captainProfileId())
                && teamMemberRepository.existsActive(team.id(), profileId)) {
            return;
        }

        throw new AccessDeniedException("Only the current active team captain or tournament organizer can check in this team.");
    }

    private void ensureRegistrationWindowOpen(Tournament tournament) {
        if (tournament.status() == TournamentStatus.FINISHED) {
            throw new ConflictException("Finished tournaments do not accept registrations.");
        }
        if (!tournament.status().acceptsRegistrationChanges() || !tournament.publicVisible()) {
            throw new ConflictException("Tournament is not open for registrations.");
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (tournament.registrationOpensAt() != null && now.isBefore(tournament.registrationOpensAt())) {
            throw new BadRequestException("Tournament registration is not open yet.");
        }

        if (tournament.registrationClosesAt() != null && now.isAfter(tournament.registrationClosesAt())) {
            throw new BadRequestException("Tournament registration is closed.");
        }
    }

    private void ensureRosterReady(UUID teamId, int requiredRosterSize) {
        int activeRosterMembers = registrationRepository.countActiveRosterMembers(teamId);
        if (activeRosterMembers < requiredRosterSize) {
            throw new BadRequestException("Team must have at least %d active roster participants before registration."
                    .formatted(requiredRosterSize));
        }

        if (activeRosterMembers > requiredRosterSize) {
            throw new BadRequestException("Team cannot have more than %d active roster participants for this tournament."
                    .formatted(requiredRosterSize));
        }
    }

    private void validateReview(
            TournamentRegistrationStatus status,
            Integer seedNumber,
            Tournament tournament,
            TournamentRegistration registration
    ) {
        if (!tournament.status().acceptsRegistrationChanges()) {
            throw new ConflictException("Registration decisions are closed for this tournament.");
        }
        if (registration.checkedInAt() != null) {
            throw new ConflictException("Checked-in registrations can no longer be reviewed.");
        }

        if (status == TournamentRegistrationStatus.APPROVED) {
            long approvedCount = registrationRepository.countApprovedRegistrations(tournament.id(), registration.id());
            if (approvedCount >= tournament.maxTeams()) {
                throw new ConflictException("Tournament already has the maximum number of approved teams.");
            }

            if (seedNumber != null && seedNumber < 1) {
                throw new BadRequestException("Registration seed number must be positive.");
            }
            return;
        }

        if (seedNumber != null) {
            throw new BadRequestException("Seed number is only allowed when approving a registration.");
        }
    }

    private void ensureCheckInAllowed(Tournament tournament, TournamentRegistration registration) {
        if (!tournament.status().acceptsRegistrationChanges()) {
            throw new ConflictException("Check-in is closed for this tournament.");
        }
        if (registration.status() != TournamentRegistrationStatus.APPROVED) {
            throw new ConflictException("Only approved registrations can check in.");
        }

        if (!tournament.settings().checkInEnabled()) {
            throw new ConflictException("Check-in is not enabled for this tournament.");
        }

        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        if (tournament.checkInOpensAt() != null && now.isBefore(tournament.checkInOpensAt())) {
            throw new BadRequestException("Tournament check-in is not open yet.");
        }

        if (tournament.checkInClosesAt() != null && now.isAfter(tournament.checkInClosesAt())) {
            throw new BadRequestException("Tournament check-in is closed.");
        }
    }

    private TournamentRegistrationResponse toResponse(TournamentRegistration registration) {
        return TournamentRegistrationResponse.from(
                registration,
                registrationRepository.findMembers(registration.id()));
    }

    private TournamentRegistrationStatus parseOptionalStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return TournamentRegistrationStatus.fromDatabaseValue(value);
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("Unsupported tournament registration status.");
        }
    }

    private String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }

    private String normalizeEmail(String value) {
        String normalized = normalizeOptional(value);
        return normalized == null ? null : normalized.toLowerCase(Locale.ROOT);
    }

    private ApiException registrationConstraintException(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();

        if (message != null && message.contains("tournament_registrations_tournament_id_team_id_key")) {
            return new ConflictException("Team is already registered for this tournament.");
        }

        if (message != null && message.contains("tournament_registrations_seed_idx")) {
            return new BadRequestException("Registration seed number is already in use for this tournament.");
        }

        if (message != null && message.contains("tournament_registration_members_validate_starters")) {
            return new BadRequestException("A tournament registration has too many starters for the tournament team size.");
        }

        return new BadRequestException("Tournament registration data violates a database constraint.");
    }
}

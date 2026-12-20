package si.um.feri.dotaops.backend.team.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Collections;
import java.util.List;
import java.util.Locale;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.analytics.domain.AnalyticsFilters;
import si.um.feri.dotaops.backend.analytics.service.AnalyticsQueryService;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedProfile;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.auth.service.SupabasePrincipal;
import si.um.feri.dotaops.backend.common.error.ActiveTeamConflictException;
import si.um.feri.dotaops.backend.common.error.ApiException;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.profile.repository.ProfileRepository;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.domain.TeamInvitation;
import si.um.feri.dotaops.backend.team.domain.TeamInvitationStatus;
import si.um.feri.dotaops.backend.team.domain.TeamManualPlayer;
import si.um.feri.dotaops.backend.team.domain.TeamMemberRole;
import si.um.feri.dotaops.backend.team.repository.CreateTeamInvitationCommand;
import si.um.feri.dotaops.backend.team.repository.CreateTeamMemberCommand;
import si.um.feri.dotaops.backend.team.repository.CreateTeamManualPlayerCommand;
import si.um.feri.dotaops.backend.team.repository.TeamInvitationRepository;
import si.um.feri.dotaops.backend.team.repository.TeamJoinRequestRepository;
import si.um.feri.dotaops.backend.team.repository.TeamManualPlayerRepository;
import si.um.feri.dotaops.backend.team.repository.TeamMemberRepository;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.team.repository.UpdateTeamManualPlayerCommand;
import si.um.feri.dotaops.backend.team.web.AddTeamMemberRequest;
import si.um.feri.dotaops.backend.team.web.CreateTeamInvitationRequest;
import si.um.feri.dotaops.backend.team.web.CreateTeamManualPlayerRequest;
import si.um.feri.dotaops.backend.team.web.CurrentTeamResponse;
import si.um.feri.dotaops.backend.team.web.DisbandTeamResponse;
import si.um.feri.dotaops.backend.team.web.TeamInvitationResponse;
import si.um.feri.dotaops.backend.team.web.TeamManualPlayerResponse;
import si.um.feri.dotaops.backend.team.web.TeamMemberResponse;
import si.um.feri.dotaops.backend.team.web.TeamResponse;
import si.um.feri.dotaops.backend.team.web.TeamRosterPlayerStatsResponse;
import si.um.feri.dotaops.backend.team.web.TeamRosterProfileResponse;
import si.um.feri.dotaops.backend.team.web.TransferTeamOwnershipRequest;
import si.um.feri.dotaops.backend.team.web.UpdateTeamMemberRequest;
import si.um.feri.dotaops.backend.team.web.UpdateTeamManualPlayerRequest;

@Service
public class TeamRosterService {

    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final TeamManualPlayerRepository teamManualPlayerRepository;
    private final TeamInvitationRepository teamInvitationRepository;
    private final TeamJoinRequestRepository teamJoinRequestRepository;
    private final TeamRosterCapacityService teamRosterCapacityService;
    private final AnalyticsQueryService analyticsQueryService;
    private final ProfileRepository profileRepository;
    private final CurrentUserProvider currentUserProvider;
    private final DatabaseActorContext databaseActorContext;

    public TeamRosterService(
            TeamRepository teamRepository,
            TeamMemberRepository teamMemberRepository,
            TeamManualPlayerRepository teamManualPlayerRepository,
            TeamInvitationRepository teamInvitationRepository,
            TeamJoinRequestRepository teamJoinRequestRepository,
            TeamRosterCapacityService teamRosterCapacityService,
            AnalyticsQueryService analyticsQueryService,
            ProfileRepository profileRepository,
            CurrentUserProvider currentUserProvider,
            DatabaseActorContext databaseActorContext
    ) {
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.teamManualPlayerRepository = teamManualPlayerRepository;
        this.teamInvitationRepository = teamInvitationRepository;
        this.teamJoinRequestRepository = teamJoinRequestRepository;
        this.teamRosterCapacityService = teamRosterCapacityService;
        this.analyticsQueryService = analyticsQueryService;
        this.profileRepository = profileRepository;
        this.currentUserProvider = currentUserProvider;
        this.databaseActorContext = databaseActorContext;
    }

    @Transactional(readOnly = true)
    public List<TeamMemberResponse> listActiveMembers(UUID teamId) {
        Team team = ensureTeamExists(teamId);

        return teamMemberRepository.findActiveByTeamId(teamId)
                .stream()
                .map(member -> TeamMemberResponse.from(member, team.captainProfileId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TeamMemberResponse> listActiveMembersByTeamSlug(String slug) {
        String normalizedSlug = normalizeSlug(slug);
        Team team = teamRepository.findBySlug(normalizedSlug)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "slug", normalizedSlug));

        return teamMemberRepository.findActiveByTeamId(team.id())
                .stream()
                .map(member -> TeamMemberResponse.from(member, team.captainProfileId()))
                .toList();
    }

    @Transactional(readOnly = true)
    public CurrentTeamResponse getCurrentTeam() {
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();

        return teamRepository.findCurrentTeamForProfile(currentProfile.profileId())
                .map(team -> currentTeamResponse(currentProfile, team))
                .orElseGet(() -> CurrentTeamResponse.none(currentProfile.role() == ProfileRole.PLAYER));
    }

    @Transactional(readOnly = true)
    public TeamRosterProfileResponse getRosterProfile(UUID teamId, UUID profileId) {
        Team team = ensureTeamExists(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensurePlayerTeamFlow(currentProfile);
        if (!teamMemberRepository.existsActive(teamId, currentProfile.profileId())) {
            throw new AccessDeniedException("Only active team members can view private roster profiles.");
        }

        var member = teamMemberRepository.findActiveByTeamAndProfile(teamId, profileId)
                .orElseThrow(() -> new ResourceNotFoundException("Active team member", "profileId", profileId));
        AnalyticsFilters filters = new AnalyticsFilters(null, teamId, profileId, null, 100);
        var playerMetrics = analyticsQueryService.protectedPlayerMetrics(filters);

        return new TeamRosterProfileResponse(
                member.profileId(),
                member.nickname(),
                member.displayName(),
                member.avatarUrl(),
                member.role(),
                member.profileId().equals(team.captainProfileId()),
                member.joinedAt(),
                TeamRosterPlayerStatsResponse.from(playerMetrics),
                analyticsQueryService.protectedHeroTotals(new AnalyticsFilters(null, teamId, profileId, null, 5)),
                List.of());
    }

    @Transactional
    public CurrentTeamResponse leaveCurrentTeam() {
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensurePlayerTeamFlow(currentProfile);
        Team currentTeam = teamRepository.findCurrentTeamForProfile(currentProfile.profileId())
                .orElseThrow(() -> new ResourceNotFoundException("Active team membership", "profileId",
                        currentProfile.profileId()));
        Team lockedTeam = ensureTeamExistsForUpdate(currentTeam.id());
        if (isActiveCaptain(currentProfile, lockedTeam)) {
            throw new BadRequestException("Team owner must transfer ownership or disband the team before leaving.");
        }

        var membership = teamMemberRepository.findActiveByTeamAndProfile(lockedTeam.id(), currentProfile.profileId())
                .orElseThrow(() -> new ResourceNotFoundException("Active team membership", "profileId",
                        currentProfile.profileId()));
        applyDatabaseActor(currentProfile);
        teamMemberRepository.deactivate(lockedTeam.id(), membership.id())
                .orElseThrow(() -> new ResourceNotFoundException("Active team membership", "profileId",
                        currentProfile.profileId()));

        return CurrentTeamResponse.none(true);
    }

    @Transactional
    public DisbandTeamResponse disbandTeam(UUID teamId) {
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensurePlayerTeamFlow(currentProfile);
        Team team = ensureTeamExistsForUpdate(teamId);
        ensureActiveCaptain(currentProfile, team, "Only the current active team owner can disband this team.");

        applyDatabaseActor(currentProfile);
        teamMemberRepository.deactivateAllActiveByTeamId(teamId);
        teamInvitationRepository.cancelPendingByTeamId(teamId);
        teamJoinRequestRepository.cancelPendingByTeamId(teamId, currentProfile.profileId());
        OffsetDateTime disbandedAt = teamRepository.disband(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));

        return new DisbandTeamResponse(teamId, "disbanded", disbandedAt);
    }

    @Transactional(readOnly = true)
    public List<TeamManualPlayerResponse> listManualPlayers(UUID teamId) {
        ensureTeamExists(teamId);

        return manualPlayersForTeam(teamId);
    }

    @Transactional(readOnly = true)
    public List<TeamManualPlayerResponse> listManualPlayersByTeamSlug(String slug) {
        String normalizedSlug = normalizeSlug(slug);
        Team team = teamRepository.findBySlug(normalizedSlug)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "slug", normalizedSlug));

        return manualPlayersForTeam(team.id());
    }

    @Transactional
    public TeamMemberResponse addMember(UUID teamId, AddTeamMemberRequest request) {
        Team team = ensureTeamExistsForUpdate(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        if (currentProfile.role() != ProfileRole.ADMIN) {
            throw new AccessDeniedException(
                    "Direct team membership creation is not allowed; use an invitation or join request.");
        }

        UUID targetProfileId = request.profileId();
        profileRepository.findById(targetProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Profile", "id", targetProfileId));

        teamMemberRepository.lockProfileForMembership(targetProfileId);
        if (targetProfileId.equals(team.captainProfileId())
                || teamMemberRepository.existsActive(teamId, targetProfileId)) {
            throw new BadRequestException("Profile is already an active team member.");
        }
        ensureNoOtherActiveTeam(targetProfileId, teamId);
        teamRosterCapacityService.ensureCanAdd(team, 1);

        try {
            return TeamMemberResponse.from(teamMemberRepository.create(new CreateTeamMemberCommand(
                    teamId,
                    targetProfileId,
                    resolveMemberRole(request.role()))), team.captainProfileId());
        } catch (DataIntegrityViolationException exception) {
            throw membershipConstraintException(exception);
        }
    }

    @Transactional
    public TeamMemberResponse updateMemberRole(UUID teamId, UUID memberId, UpdateTeamMemberRequest request) {
        Team team = ensureTeamExists(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);

        return teamMemberRepository.updateRole(teamId, memberId, request.role())
                .map(member -> TeamMemberResponse.from(member, team.captainProfileId()))
                .orElseThrow(() -> new ResourceNotFoundException("Active team member", "id", memberId));
    }

    @Transactional
    public TeamMemberResponse deactivateMember(UUID teamId, UUID memberId) {
        Team team = ensureTeamExistsForUpdate(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);
        var member = teamMemberRepository.findById(memberId)
                .filter(existing -> existing.teamId().equals(teamId) && existing.active())
                .orElseThrow(() -> new ResourceNotFoundException("Active team member", "id", memberId));
        if (member.profileId().equals(team.captainProfileId())) {
            throw new BadRequestException("Transfer ownership before removing the current team owner.");
        }

        return teamMemberRepository.deactivate(teamId, memberId)
                .map(deactivated -> TeamMemberResponse.from(deactivated, team.captainProfileId()))
                .orElseThrow(() -> new ResourceNotFoundException("Active team member", "id", memberId));
    }

    @Transactional
    public TeamManualPlayerResponse createManualPlayer(UUID teamId, CreateTeamManualPlayerRequest request) {
        Team team = ensureTeamExistsForUpdate(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);
        teamRosterCapacityService.ensureCanAdd(team, 1);

        try {
            return TeamManualPlayerResponse.from(teamManualPlayerRepository.create(new CreateTeamManualPlayerCommand(
                    teamId,
                    normalizeRequired(request.displayName(), "Manual player display name is required."),
                    normalizeOptional(request.nickname()),
                    normalizeOptional(request.note()),
                    request.role())));
        } catch (DataIntegrityViolationException exception) {
            throw manualPlayerConstraintException(exception);
        }
    }

    @Transactional
    public TeamManualPlayerResponse updateManualPlayer(
            UUID teamId,
            UUID manualPlayerId,
            UpdateTeamManualPlayerRequest request
    ) {
        if (!request.hasChanges()) {
            throw new BadRequestException("At least one manual player field must be provided.");
        }

        Team team = ensureTeamExists(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);

        try {
            return teamManualPlayerRepository.update(
                            teamId,
                            manualPlayerId,
                            new UpdateTeamManualPlayerCommand(
                                    request.hasDisplayName(),
                                    request.hasDisplayName()
                                            ? normalizeRequired(
                                                    request.displayName(),
                                                    "Manual player display name is required.")
                                            : null,
                                    request.hasNickname(),
                                    request.hasNickname() ? normalizeOptional(request.nickname()) : null,
                                    request.hasNote(),
                                    request.hasNote() ? normalizeOptional(request.note()) : null,
                                    request.role()))
                    .map(TeamManualPlayerResponse::from)
                    .orElseThrow(() -> new ResourceNotFoundException("Manual player", "id", manualPlayerId));
        } catch (DataIntegrityViolationException exception) {
            throw manualPlayerConstraintException(exception);
        }
    }

    @Transactional
    public TeamManualPlayerResponse deleteManualPlayer(UUID teamId, UUID manualPlayerId) {
        Team team = ensureTeamExists(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);

        return teamManualPlayerRepository.delete(teamId, manualPlayerId)
                .map(TeamManualPlayerResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Manual player", "id", manualPlayerId));
    }

    @Transactional(readOnly = true)
    public List<TeamInvitationResponse> listTeamInvitations(UUID teamId, String requestedStatus) {
        Team team = ensureTeamExists(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);

        return teamInvitationRepository.findByTeamId(teamId, parseOptionalStatus(requestedStatus))
                .stream()
                .map(TeamInvitationResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TeamInvitationResponse> listCurrentUserInvitations(String requestedStatus) {
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        String email = normalizedCurrentUserEmail();

        return teamInvitationRepository.findForInvitee(
                        currentProfile.profileId(),
                        email,
                        parseOptionalStatus(requestedStatus))
                .stream()
                .map(TeamInvitationResponse::from)
                .toList();
    }

    @Transactional
    public TeamInvitationResponse createInvitation(UUID teamId, CreateTeamInvitationRequest request) {
        Team team = ensureTeamExistsForUpdate(teamId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);
        teamRosterCapacityService.ensureHasOpenSlot(team);

        UUID inviteeProfileId = request.inviteeProfileId();
        String inviteeEmail = normalizeEmail(request.inviteeEmail());
        if (inviteeProfileId == null && inviteeEmail == null) {
            throw new BadRequestException("Invitee profile id or invitee email is required.");
        }

        if (inviteeProfileId != null) {
            profileRepository.findById(inviteeProfileId)
                    .orElseThrow(() -> new ResourceNotFoundException("Profile", "id", inviteeProfileId));

            if (inviteeEmail != null && !profileRepository.emailMatchesProfileAuthUser(inviteeProfileId, inviteeEmail)) {
                throw new BadRequestException("Invitee profile id and invitee email must reference the same user.");
            }

            if (inviteeProfileId.equals(team.captainProfileId())
                    || teamMemberRepository.existsActive(teamId, inviteeProfileId)) {
                throw new BadRequestException("Profile is already an active team member.");
            }
            ensureNoOtherActiveTeam(inviteeProfileId, teamId);

            if (teamInvitationRepository.findPendingByTeamAndInviteeProfile(teamId, inviteeProfileId).isPresent()) {
                throw new BadRequestException("Pending invitation already exists for this team and profile.");
            }
        }

        if (inviteeEmail != null
                && teamInvitationRepository.findPendingByTeamAndInviteeEmail(teamId, inviteeEmail).isPresent()) {
            throw new BadRequestException("Pending invitation already exists for this team and email.");
        }

        try {
            return TeamInvitationResponse.from(teamInvitationRepository.create(new CreateTeamInvitationCommand(
                    teamId,
                    currentProfile.profileId(),
                    inviteeProfileId,
                    inviteeEmail,
                    resolveMemberRole(request.proposedRole()),
                    request.expiresAt())));
        } catch (DataIntegrityViolationException exception) {
            throw invitationConstraintException(exception);
        }
    }

    @Transactional
    public TeamInvitationResponse acceptInvitation(UUID invitationId) {
        TeamInvitation invitation = findInvitation(invitationId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensurePlayerInvitationFlow(currentProfile);
        ensureCanRespondToInvitation(currentProfile, invitation);
        ensurePendingAndNotExpired(invitation);
        Team team = ensureTeamExistsForUpdate(invitation.teamId());
        teamMemberRepository.lockProfileForMembership(currentProfile.profileId());
        if (teamMemberRepository.existsActive(invitation.teamId(), currentProfile.profileId())) {
            throw new BadRequestException("Profile is already an active team member.");
        }
        ensureNoOtherActiveTeam(currentProfile.profileId(), invitation.teamId());
        teamRosterCapacityService.ensureCanAdd(team, 1);

        try {
            TeamInvitation accepted = teamInvitationRepository.accept(invitationId, currentProfile.profileId())
                    .orElseThrow(() -> new BadRequestException("Only pending invitations can be accepted."));

            teamMemberRepository.create(new CreateTeamMemberCommand(
                    invitation.teamId(),
                    currentProfile.profileId(),
                    accepted.proposedRole()));

            return TeamInvitationResponse.from(accepted);
        } catch (DataIntegrityViolationException exception) {
            throw membershipConstraintException(exception);
        }
    }

    @Transactional
    public TeamInvitationResponse declineInvitation(UUID invitationId) {
        TeamInvitation invitation = findInvitation(invitationId);
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensurePlayerInvitationFlow(currentProfile);
        ensureCanRespondToInvitation(currentProfile, invitation);
        ensurePendingAndNotExpired(invitation);

        return teamInvitationRepository.decline(invitationId)
                .map(TeamInvitationResponse::from)
                .orElseThrow(() -> new BadRequestException("Only pending invitations can be declined."));
    }

    @Transactional
    public TeamInvitationResponse cancelInvitation(UUID invitationId) {
        TeamInvitation invitation = findInvitation(invitationId);
        Team team = ensureTeamExists(invitation.teamId());
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        ensureCanManageTeam(currentProfile, team);
        ensurePendingAndNotExpired(invitation);

        return teamInvitationRepository.cancel(invitationId)
                .map(TeamInvitationResponse::from)
                .orElseThrow(() -> new BadRequestException("Only pending invitations can be cancelled."));
    }

    @Transactional
    public CurrentTeamResponse transferOwnership(UUID teamId, TransferTeamOwnershipRequest request) {
        AuthenticatedProfile currentProfile = currentUserProvider.requireProfile();
        Team team = ensureTeamExistsForUpdate(teamId);
        ensureActiveCaptain(currentProfile, team, "Only the current active team owner can transfer ownership.");

        UUID newOwnerProfileId = request.newOwnerProfileId();
        if (newOwnerProfileId.equals(team.captainProfileId())) {
            throw new BadRequestException("Profile is already the team owner.");
        }

        var newOwner = profileRepository.findById(newOwnerProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Profile", "id", newOwnerProfileId));
        if (newOwner.role() != ProfileRole.PLAYER) {
            throw new BadRequestException("Team owner must be a player.");
        }
        if (!teamMemberRepository.existsActive(teamId, newOwnerProfileId)) {
            throw new BadRequestException("New team owner must be an active member of this team.");
        }

        databaseActorContext.apply(new AuthenticatedActor(
                currentProfile.authUserId(),
                currentProfile.profileId(),
                null,
                null,
                currentProfile.role()));
        Team updatedTeam = teamRepository.transferOwnership(teamId, newOwnerProfileId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));

        return currentTeamResponse(currentProfile, updatedTeam);
    }

    private Team ensureTeamExists(UUID teamId) {
        return teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
    }

    private TeamInvitation findInvitation(UUID invitationId) {
        return teamInvitationRepository.findById(invitationId)
                .orElseThrow(() -> new ResourceNotFoundException("Team invitation", "id", invitationId));
    }

    private void ensureCanManageTeam(AuthenticatedProfile profile, Team team) {
        if (canManageTeam(profile, team)) {
            return;
        }

        throw new AccessDeniedException("Only the team captain or an admin can manage this team.");
    }

    private CurrentTeamResponse currentTeamResponse(AuthenticatedProfile profile, Team team) {
        List<TeamMemberResponse> members = teamMemberRepository.findActiveByTeamId(team.id())
                .stream()
                .map(member -> TeamMemberResponse.from(member, team.captainProfileId()))
                .toList();
        List<TeamManualPlayerResponse> manualPlayers = manualPlayersForTeam(team.id());
        var rosterCapacity = teamRosterCapacityService.resolve(team);
        boolean captain = profile.role() == ProfileRole.PLAYER
                && profile.profileId().equals(team.captainProfileId())
                && members.stream().anyMatch(member -> member.profileId().equals(profile.profileId()));
        boolean canManageTeam = canManageTeam(profile, team);
        boolean player = profile.role() == ProfileRole.PLAYER;
        boolean canTransferOwnership = captain
                && player
                && members.stream().anyMatch(member -> !member.profileId().equals(profile.profileId()));

        return new CurrentTeamResponse(
                TeamResponse.from(team, manualPlayers),
                members,
                manualPlayers,
                captain,
                captain,
                captain ? "owner" : "member",
                false,
                canManageTeam,
                canManageTeam,
                canManageTeam,
                canTransferOwnership,
                !captain && player,
                captain && player,
                player,
                rosterCapacity.participantsCount(),
                rosterCapacity.capacity(),
                rosterCapacity.slotsFilled(),
                rosterCapacity.slotsRemaining(),
                rosterCapacity.isFull(),
                captain ? "Resolved from current captain ownership." : "Resolved from active team membership.");
    }

    private Team ensureTeamExistsForUpdate(UUID teamId) {
        return teamRepository.findByIdForUpdate(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
    }

    private boolean canManageTeam(AuthenticatedProfile profile, Team team) {
        return profile.role() == ProfileRole.ADMIN
                || isActiveCaptain(profile, team);
    }

    private boolean isActiveCaptain(AuthenticatedProfile profile, Team team) {
        return profile.role() == ProfileRole.PLAYER
                && profile.profileId().equals(team.captainProfileId())
                && teamMemberRepository.existsActive(team.id(), profile.profileId());
    }

    private void ensureActiveCaptain(AuthenticatedProfile profile, Team team, String message) {
        if (!isActiveCaptain(profile, team)) {
            throw new AccessDeniedException(message);
        }
    }

    private void ensurePlayerInvitationFlow(AuthenticatedProfile profile) {
        if (profile.role() != ProfileRole.PLAYER) {
            throw new AccessDeniedException("Only players can respond to team invitations.");
        }
    }

    private void ensurePlayerTeamFlow(AuthenticatedProfile profile) {
        if (profile.role() != ProfileRole.PLAYER) {
            throw new AccessDeniedException("Only players can use this team flow.");
        }
    }

    private void applyDatabaseActor(AuthenticatedProfile profile) {
        databaseActorContext.apply(new AuthenticatedActor(
                profile.authUserId(),
                profile.profileId(),
                null,
                null,
                profile.role()));
    }

    private void ensureNoOtherActiveTeam(UUID profileId, UUID targetTeamId) {
        if (teamRepository.existsCurrentTeamForProfileExcluding(profileId, targetTeamId)) {
            throw new ActiveTeamConflictException();
        }
    }

    private void ensureCanRespondToInvitation(AuthenticatedProfile profile, TeamInvitation invitation) {
        boolean profileMatches = profile.profileId().equals(invitation.inviteeProfileId());
        String currentEmail = normalizedCurrentUserEmail();
        boolean emailMatches = currentEmail != null
                && invitation.inviteeEmail() != null
                && currentEmail.equals(invitation.inviteeEmail().trim().toLowerCase(Locale.ROOT));

        if (invitation.inviteeProfileId() != null && invitation.inviteeEmail() != null) {
            if (!profileMatches || !emailMatches) {
                throw new AccessDeniedException("Only the invited user can respond to this invitation.");
            }

            return;
        }

        if (!profileMatches && !emailMatches) {
            throw new AccessDeniedException("Only the invited user can respond to this invitation.");
        }
    }

    private void ensurePendingAndNotExpired(TeamInvitation invitation) {
        if (invitation.status() != TeamInvitationStatus.PENDING) {
            throw new BadRequestException("Only pending invitations can be changed.");
        }

        OffsetDateTime expiresAt = invitation.expiresAt();
        if (expiresAt != null && expiresAt.isBefore(OffsetDateTime.now(ZoneOffset.UTC))) {
            teamInvitationRepository.expire(invitation.id());
            throw new BadRequestException("Team invitation has expired.");
        }
    }

    private TeamInvitationStatus parseOptionalStatus(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        try {
            return TeamInvitationStatus.fromDatabaseValue(value);
        } catch (IllegalArgumentException exception) {
            throw new BadRequestException("Unsupported team invitation status.");
        }
    }

    private TeamMemberRole resolveMemberRole(TeamMemberRole role) {
        return role == null ? TeamMemberRole.SUPPORT : role;
    }

    private List<TeamManualPlayerResponse> manualPlayersForTeam(UUID teamId) {
        List<TeamManualPlayer> manualPlayers = teamManualPlayerRepository.findByTeamId(teamId);
        return (manualPlayers == null ? Collections.<TeamManualPlayer>emptyList() : manualPlayers)
                .stream()
                .map(TeamManualPlayerResponse::from)
                .toList();
    }

    private String normalizeEmail(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizeRequired(String value, String message) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException(message);
        }

        return value.trim();
    }

    private String normalizeOptional(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }

    private String normalizeSlug(String value) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException("Team slug is required.");
        }

        return value.trim().toLowerCase(Locale.ROOT);
    }

    private String normalizedCurrentUserEmail() {
        return currentUserProvider.currentUser()
                .map(SupabasePrincipal::email)
                .map(this::normalizeEmail)
                .orElse(null);
    }

    private ApiException membershipConstraintException(DataIntegrityViolationException exception) {
        if (ActiveTeamConflictException.isCausedBy(exception)) {
            return new ActiveTeamConflictException();
        }
        String message = exception.getMostSpecificCause().getMessage();
        if (message != null && message.contains("team_members_one_active_profile_per_team_idx")) {
            return new BadRequestException("Profile is already an active team member.");
        }

        return new BadRequestException("Team member data violates a database constraint.");
    }

    private BadRequestException invitationConstraintException(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
        if (message != null && message.contains("team_invitations_pending_profile_idx")) {
            return new BadRequestException("Pending invitation already exists for this team and profile.");
        }

        if (message != null && message.contains("team_invitations_pending_email_idx")) {
            return new BadRequestException("Pending invitation already exists for this team and email.");
        }

        return new BadRequestException("Team invitation data violates a database constraint.");
    }

    private BadRequestException manualPlayerConstraintException(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
        if (message != null && message.contains("team_manual_players_display_name_length")) {
            return new BadRequestException("Manual player display name must be between 1 and 80 characters.");
        }

        return new BadRequestException("Manual player data violates a database constraint.");
    }
}

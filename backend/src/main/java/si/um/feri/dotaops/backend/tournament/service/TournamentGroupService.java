package si.um.feri.dotaops.backend.tournament.service;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.ApiException;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.tournament.domain.BracketParticipant;
import si.um.feri.dotaops.backend.tournament.domain.GroupMatchPairing;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentFormat;
import si.um.feri.dotaops.backend.tournament.domain.TournamentGroup;
import si.um.feri.dotaops.backend.tournament.domain.TournamentGroupTeam;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.dto.AddTeamToGroupRequest;
import si.um.feri.dotaops.backend.tournament.dto.CreateTournamentGroupRequest;
import si.um.feri.dotaops.backend.tournament.dto.GroupStageRequest;
import si.um.feri.dotaops.backend.tournament.dto.GroupStageResponse;
import si.um.feri.dotaops.backend.tournament.dto.GroupStandingResponse;
import si.um.feri.dotaops.backend.tournament.dto.TournamentGroupResponse;
import si.um.feri.dotaops.backend.tournament.dto.TournamentGroupTeamResponse;
import si.um.feri.dotaops.backend.tournament.repository.AddTournamentGroupTeamCommand;
import si.um.feri.dotaops.backend.tournament.repository.CreateTournamentGroupCommand;
import si.um.feri.dotaops.backend.tournament.repository.TournamentGroupRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

@Service
public class TournamentGroupService {

    private final TournamentBracketService bracketService;
    private final TournamentGroupRepository groupRepository;
    private final TournamentRepository tournamentRepository;
    private final TeamRepository teamRepository;
    private final CurrentUserProvider currentUserProvider;
    private final DatabaseActorContext databaseActorContext;

    public TournamentGroupService(
            TournamentBracketService bracketService,
            TournamentGroupRepository groupRepository,
            TournamentRepository tournamentRepository,
            TeamRepository teamRepository,
            CurrentUserProvider currentUserProvider,
            DatabaseActorContext databaseActorContext
    ) {
        this.bracketService = bracketService;
        this.groupRepository = groupRepository;
        this.tournamentRepository = tournamentRepository;
        this.teamRepository = teamRepository;
        this.currentUserProvider = currentUserProvider;
        this.databaseActorContext = databaseActorContext;
    }

    @Transactional(readOnly = true)
    public List<TournamentGroupResponse> listPublicGroups(UUID tournamentId) {
        ensurePublicTournamentExists(tournamentId);

        return groupRepository.findPublicByTournamentId(tournamentId)
                .stream()
                .map(TournamentGroupResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TournamentGroupResponse> listOrganizerGroups(UUID tournamentId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        ensureTournamentExists(tournamentId);
        ensureCanManage(actor, tournamentId);

        return groupRepository.findByTournamentId(tournamentId)
                .stream()
                .map(TournamentGroupResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<GroupStandingResponse> listOrganizerStandings(UUID tournamentId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        ensureTournamentExists(tournamentId);
        ensureCanManage(actor, tournamentId);

        return groupRepository.findOrganizerStandingsByTournamentId(tournamentId)
                .stream()
                .map(GroupStandingResponse::from)
                .toList();
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public GroupStageResponse getStage(UUID tournamentId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        ensureTournamentExists(tournamentId);
        ensureCanManage(actor, tournamentId);
        return stage(tournamentId);
    }

    private GroupStageResponse stage(UUID tournamentId) {
        var progress = groupRepository.progress(tournamentId);
        var brackets = bracketService.groupBrackets(tournamentId);
        return new GroupStageResponse(progress.revision(),
                groupRepository.findByTournamentId(tournamentId).stream().map(TournamentGroupResponse::from).toList(),
                groupRepository.findAssignments(tournamentId).stream().map(TournamentGroupTeamResponse::from).toList(),
                brackets.isEmpty() ? groupRepository.findOrganizerStandingsByTournamentId(tournamentId).stream()
                        .map(GroupStandingResponse::from).toList() : List.of(),
                brackets,
                progress.matches(), progress.finished(), progress.locked(), groupRepository.hasPlayoffMatches(tournamentId));
    }

    @Transactional
    public GroupStageResponse saveStage(UUID tournamentId, GroupStageRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        Tournament tournament = lockManagedTournament(actor, tournamentId);
        var progress = groupRepository.progress(tournamentId);
        if (!progress.revision().equals(request.expectedRevision())) {
            throw new ConflictException("The groups or matches have changed. Reload the stage before saving.");
        }
        boolean completing = progress.locked() && !request.replaceFixtures() && request.generateMatches();
        if (progress.locked() && !completing) {
            throw new ConflictException("A started, cancelled or imported group match prevents replacing the schedule.");
        }
        if (progress.matches() > 0 && !request.replaceFixtures() && !completing) {
            throw new ConflictException("Confirm replacement of the existing group schedule first.");
        }
        Map<UUID, UUID> registrations = groupRepository.eligibleRegistrations(tournamentId, false);
        validateStage(tournament, request, registrations.keySet());
        databaseActorContext.apply(actor);
        try {
            Map<Integer, TournamentGroup> retained = new HashMap<>();
            if (completing) {
                retainScheduledGroups(tournamentId, request, retained);
            } else {
                groupRepository.clearStage(tournamentId);
            }
            boolean knockout = request.generateMatches() && tournament.format() == TournamentFormat.GROUPS_PLAYOFF
                    && !groupRepository.hasLeagueFixtures(tournamentId);
            Map<UUID, BracketParticipant> participants = knockout
                    ? bracketService.approvedParticipants(tournamentId) : Map.of();
            Set<Integer> used = new HashSet<>();
            retained.values().forEach(group -> used.add(group.sortOrder()));
            int position = 0;
            for (var plan : request.groups()) {
                position++;
                if (retained.containsKey(position)) continue;
                int sort = position;
                while (used.contains(sort)) sort++;
                used.add(sort);
                var group = groupRepository.create(new CreateTournamentGroupCommand(
                        tournamentId, normalizeGroupName(plan.name()), sort));
                int seed = 1;
                for (UUID teamId : plan.teamIds()) {
                    groupRepository.addTeam(new AddTournamentGroupTeamCommand(
                            group.id(), teamId, registrations.get(teamId), seed++));
                }
                if (knockout) {
                    bracketService.generateGroupBracket(tournament, group, plan.teamIds(), participants, actor.profileId());
                } else if (request.generateMatches()) {
                    groupRepository.createRoundRobinMatches(group, tournament.settings().bestOf(),
                            GroupMatchPairing.roundRobin(plan.teamIds()));
                }
            }
        } catch (DataIntegrityViolationException exception) {
            throw groupConstraintException(exception);
        }
        return stage(tournamentId);
    }

    /** Older tournaments could generate one pool at a time. Never replace one of their scheduled pools. */
    private void retainScheduledGroups(UUID tournamentId, GroupStageRequest request, Map<Integer, TournamentGroup> retained) {
        var existing = groupRepository.findByTournamentId(tournamentId);
        if (existing.stream().allMatch(TournamentGroup::hasMatches) || request.groups().size() < existing.size()) {
            throw new ConflictException("The schedule is locked. Manage results in Matches.");
        }
        int index = 0;
        for (var group : existing) {
            var plan = request.groups().get(index++);
            if (group.hasMatches()) {
                var teamIds = groupRepository.findTeamsByGroupId(group.id()).stream().map(TournamentGroupTeam::teamId).toList();
                if (!plan.name().equals(group.name()) || !new HashSet<>(plan.teamIds()).equals(new HashSet<>(teamIds))) {
                    throw new ConflictException("Scheduled groups cannot be edited.");
                }
                retained.put(index, group);
            }
        }
        groupRepository.removeUnscheduledGroups(tournamentId);
    }

    private void validateStage(Tournament tournament, GroupStageRequest request, Set<UUID> approved) {
        boolean robin = tournament.format() == TournamentFormat.ROUND_ROBIN;
        if (!robin && tournament.format() != TournamentFormat.GROUPS_PLAYOFF) {
            throw new ConflictException("This format uses a knockout bracket.");
        }
        if (robin && request.groups().size() != 1) {
            throw new BadRequestException("Round robin uses one group.");
        }
        if (!robin && request.groups().size() < 2) {
            throw new BadRequestException("Create at least two groups for the playoffs.");
        }
        Set<String> names = new HashSet<>();
        Set<UUID> assigned = new HashSet<>();
        for (var group : request.groups()) {
            if (!names.add(normalizeGroupName(group.name()).toLowerCase(Locale.ROOT))) {
                throw new BadRequestException("Use a different name for each group.");
            }
            if (request.generateMatches() && group.teamIds().size() < 2) {
                throw new BadRequestException("Each group needs at least two teams.");
            }
            for (UUID teamId : group.teamIds()) {
                if (!assigned.add(teamId)) {
                    throw new BadRequestException("Each team can only appear once.");
                }
            }
        }
        if (!approved.containsAll(assigned)) {
            throw new ConflictException("Only active approved teams can be assigned. Refresh registrations.");
        }
        if (request.generateMatches()) {
            if (!assigned.equals(approved) || approved.size() < tournament.settings().minTeams()) {
                throw new ConflictException("Meet the tournament minimum and assign all approved teams first.");
            }
            if (tournament.settings().checkInEnabled()
                    && !groupRepository.eligibleRegistrations(tournament.id(), true).keySet().equals(approved)) {
                throw new ConflictException("Confirm attendance for all approved teams before generating matches.");
            }
        }
    }

    @Transactional
    public TournamentGroupResponse createGroup(UUID tournamentId, CreateTournamentGroupRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        Tournament tournament = lockManagedTournament(actor, tournamentId);
        if (tournament.format() == TournamentFormat.ROUND_ROBIN
                && !groupRepository.findByTournamentId(tournamentId).isEmpty()) {
            throw new ConflictException("Round robin uses one group so every team plays every opponent.");
        }
        databaseActorContext.apply(actor);

        int sortOrder = request.sortOrder() == null
                ? groupRepository.nextSortOrder(tournamentId)
                : request.sortOrder();

        try {
            TournamentGroup group = groupRepository.create(new CreateTournamentGroupCommand(
                    tournamentId,
                    normalizeGroupName(request.name()),
                    sortOrder));

            return TournamentGroupResponse.from(group);
        } catch (DataIntegrityViolationException exception) {
            throw groupConstraintException(exception);
        }
    }

    @Transactional(readOnly = true)
    public List<TournamentGroupTeamResponse> listPublicGroupTeams(UUID groupId) {
        ensurePublicGroupExists(groupId);

        return groupRepository.findTeamsByGroupId(groupId)
                .stream()
                .map(TournamentGroupTeamResponse::from)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<TournamentGroupTeamResponse> listOrganizerGroupTeams(UUID groupId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentGroup group = findGroup(groupId);
        ensureCanManage(actor, group.tournamentId());

        return groupRepository.findTeamsByGroupId(groupId)
                .stream()
                .map(TournamentGroupTeamResponse::from)
                .toList();
    }

    @Transactional
    public TournamentGroupTeamResponse addTeam(UUID groupId, AddTeamToGroupRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentGroup group = findGroup(groupId);
        lockManagedTournament(actor, group.tournamentId());
        ensureNoMatches(group.id());
        Team team = teamRepository.findById(request.teamId())
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", request.teamId()));
        Integer seedNumber = normalizeSeedNumber(request.seedNumber());
        UUID registrationId = groupRepository.findApprovedRegistrationId(group.tournamentId(), team.id())
                .orElseThrow(() -> new ConflictException(
                        "Team must have an approved registration for this tournament before it can be added to a group."));

        ensureTeamNotAssigned(group, team.id());
        databaseActorContext.apply(actor);

        try {
            TournamentGroupTeam assignment = groupRepository.addTeam(new AddTournamentGroupTeamCommand(
                    group.id(),
                    team.id(),
                    registrationId,
                    seedNumber));

            return TournamentGroupTeamResponse.from(assignment);
        } catch (DataIntegrityViolationException exception) {
            throw groupConstraintException(exception);
        }
    }

    @Transactional
    public void removeTeam(UUID groupId, UUID teamId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentGroup group = findGroup(groupId);
        lockManagedTournament(actor, group.tournamentId());
        ensureNoMatches(group.id());
        databaseActorContext.apply(actor);

        groupRepository.removeTeam(groupId, teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament group team", "teamId", teamId));
    }

    @Transactional
    public int generateMatches(UUID groupId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentGroup group = findGroup(groupId);
        Tournament tournament = lockManagedTournament(actor, group.tournamentId());
        if (tournament.format() != TournamentFormat.ROUND_ROBIN && tournament.format() != TournamentFormat.GROUPS_PLAYOFF) {
            throw new ConflictException("This tournament format does not use group matches.");
        }
        ensureNoMatches(groupId);
        if (tournament.format() == TournamentFormat.ROUND_ROBIN
                && groupRepository.hasUnassignedApprovedTeams(tournament.id(), groupId)) {
            throw new ConflictException("Assign all approved teams before generating round-robin matches.");
        }

        boolean checkInRequired = tournament.settings().checkInEnabled();
        List<UUID> teams = groupRepository.findEligibleGroupTeamIds(groupId, checkInRequired);
        if (teams.size() != groupRepository.findTeamsByGroupId(groupId).size()) {
            throw new ConflictException(checkInRequired
                    ? "Every group team must be active, approved and checked in."
                    : "Every group team must be active and approved.");
        }
        if (teams.size() < 2) {
            throw new ConflictException("Add at least two eligible teams before generating group matches.");
        }

        databaseActorContext.apply(actor);
        if (tournament.format() == TournamentFormat.GROUPS_PLAYOFF && !groupRepository.hasLeagueFixtures(tournament.id())) {
            return bracketService.generateGroupBracket(tournament, group, teams,
                    bracketService.approvedParticipants(tournament.id()), actor.profileId());
        }
        List<GroupMatchPairing> pairings = GroupMatchPairing.roundRobin(teams);
        groupRepository.createRoundRobinMatches(group, tournament.settings().bestOf(), pairings);
        return pairings.size();
    }

    @Transactional(readOnly = true)
    public List<GroupStandingResponse> getPublicStandings(UUID groupId) {
        ensurePublicGroupExists(groupId);

        return groupRepository.findStandingsByGroupId(groupId)
                .stream()
                .map(GroupStandingResponse::from)
                .toList();
    }

    private Tournament ensureTournamentExists(UUID tournamentId) {
        return tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
    }

    private Tournament lockManagedTournament(AuthenticatedActor actor, UUID tournamentId) {
        ensureCanManage(actor, tournamentId);
        tournamentRepository.lockForUpdate(tournamentId);
        Tournament tournament = ensureTournamentExists(tournamentId);
        ensureCanManage(actor, tournamentId);
        if (tournament.status() == TournamentStatus.FINISHED || tournament.status() == TournamentStatus.ARCHIVED) {
            throw new ConflictException("Groups cannot be changed after the tournament closes.");
        }
        if (tournament.format() == TournamentFormat.GROUPS_PLAYOFF && groupRepository.hasPlayoffMatches(tournamentId)) {
            throw new ConflictException("Groups cannot be changed after the playoffs have been generated.");
        }
        return tournament;
    }

    private void ensureNoMatches(UUID groupId) {
        if (groupRepository.hasMatches(groupId)) {
            throw new ConflictException("Group fixtures already exist. Manage them in Matches.");
        }
    }

    private TournamentGroup findGroup(UUID groupId) {
        return groupRepository.findById(groupId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament group", "id", groupId));
    }

    private void ensurePublicTournamentExists(UUID tournamentId) {
        if (!groupRepository.publicTournamentExists(tournamentId)) {
            throw new ResourceNotFoundException("Tournament", "id", tournamentId);
        }
    }

    private void ensurePublicGroupExists(UUID groupId) {
        if (!groupRepository.publicGroupExists(groupId)) {
            throw new ResourceNotFoundException("Tournament group", "id", groupId);
        }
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

        throw new AccessDeniedException("Only the tournament owner, tournament organizers, or admins can manage tournament groups.");
    }

    private void ensureTeamNotAssigned(TournamentGroup group, UUID teamId) {
        groupRepository.findAssignmentByTournamentAndTeam(group.tournamentId(), teamId)
                .ifPresent(existing -> {
                    if (existing.groupId().equals(group.id())) {
                        throw new ConflictException("Team is already assigned to this group.");
                    }

                    throw new ConflictException("Team is already assigned to another group in this tournament.");
                });
    }

    private String normalizeGroupName(String value) {
        if (value == null || value.isBlank()) {
            throw new BadRequestException("Tournament group name is required.");
        }

        return value.trim();
    }

    private Integer normalizeSeedNumber(Integer value) {
        if (value != null && value < 1) {
            throw new BadRequestException("Tournament group seed number must be positive.");
        }

        return value;
    }

    private ApiException groupConstraintException(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();

        if (message != null && message.contains("tournament_groups_tournament_id_name_key")) {
            return new ConflictException("Tournament group name is already in use for this tournament.");
        }

        if (message != null && message.contains("tournament_groups_tournament_id_sort_order_key")) {
            return new ConflictException("Tournament group sort order is already in use for this tournament.");
        }

        if (message != null && message.contains("tournament_group_teams_group_id_team_id_key")) {
            return new ConflictException("Team is already assigned to this group.");
        }

        if (message != null && message.contains("tournament_group_teams_group_id_seed_number_key")) {
            return new ConflictException("Tournament group seed number is already in use for this group.");
        }

        if (message != null && message.contains("tournament_group_teams_one_group_per_tournament")) {
            return new ConflictException("Team is already assigned to another group in this tournament.");
        }

        if (message != null && message.contains("tournament_group_teams_registration_approved")) {
            return new ConflictException("Team must have an approved registration for this tournament before it can be added to a group.");
        }

        if (message != null && message.contains("tournament_group_teams_registration_matches_group")) {
            return new BadRequestException("Tournament group team registration must belong to the same tournament and team.");
        }

        if (message != null && message.contains("tournament_groups_name_length")) {
            return new BadRequestException("Tournament group name must be between 1 and 80 characters.");
        }

        if (message != null && message.contains("tournament_groups_sort_positive")) {
            return new BadRequestException("Tournament group sort order must be positive.");
        }

        if (message != null && message.contains("tournament_group_teams_seed_positive")) {
            return new BadRequestException("Tournament group seed number must be positive.");
        }

        return new BadRequestException("Tournament group data violates a database constraint.");
    }
}

package si.um.feri.dotaops.backend.tournament.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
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
import si.um.feri.dotaops.backend.common.error.StaleStateException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxService;
import si.um.feri.dotaops.backend.tournament.domain.MatchAction;
import si.um.feri.dotaops.backend.tournament.domain.MatchStatus;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentMatch;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;
import si.um.feri.dotaops.backend.tournament.domain.TournamentFormat;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.dto.CancelMatchRequest;
import si.um.feri.dotaops.backend.tournament.dto.ChangeMatchFormatRequest;
import si.um.feri.dotaops.backend.tournament.dto.MatchActionRequest;
import si.um.feri.dotaops.backend.tournament.dto.MatchResponse;
import si.um.feri.dotaops.backend.tournament.dto.ScheduleMatchRequest;
import si.um.feri.dotaops.backend.tournament.dto.SubmitMatchResultRequest;
import si.um.feri.dotaops.backend.tournament.repository.MatchRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

@Service
public class MatchManagementService {

    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;
    private final CurrentUserProvider currentUserProvider;
    private final DatabaseActorContext databaseActorContext;
    private final MatchAdvancementService matchAdvancementService;
    private final TournamentBracketService tournamentBracketService;
    private final NotificationOutboxService notificationOutboxService;

    public MatchManagementService(
            MatchRepository matchRepository,
            TournamentRepository tournamentRepository,
            CurrentUserProvider currentUserProvider,
            DatabaseActorContext databaseActorContext,
            MatchAdvancementService matchAdvancementService,
            TournamentBracketService tournamentBracketService,
            NotificationOutboxService notificationOutboxService
    ) {
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
        this.currentUserProvider = currentUserProvider;
        this.databaseActorContext = databaseActorContext;
        this.matchAdvancementService = matchAdvancementService;
        this.tournamentBracketService = tournamentBracketService;
        this.notificationOutboxService = notificationOutboxService;
    }

    @Transactional(readOnly = true)
    public MatchResponse getPublicMatch(UUID matchId) {
        return matchRepository.findPublicById(matchId)
                .map(MatchResponse::fromPublic)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
    }

    @Transactional(readOnly = true)
    public List<MatchResponse> listPublicTournamentMatches(UUID tournamentId) {
        tournamentRepository.findPublicById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
        return matchRepository.findPublicByTournamentId(tournamentId)
                .stream()
                .map(MatchResponse::fromPublic)
                .toList();
    }

    @Transactional(readOnly = true)
    public List<MatchResponse> listOrganizerTournamentMatches(UUID tournamentId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
        ensureCanManage(actor, tournamentId);

        return matchRepository.findOrganizerByTournamentId(tournamentId)
                .stream()
                .map(MatchResponse::from)
                .toList();
    }

    @Transactional
    public MatchResponse changeFormat(UUID matchId, ChangeMatchFormatRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockEditableMatch(actor, matchId, MatchAction.CHANGE_FORMAT, request.expectedUpdatedAt());
        Integer bestOf = request.bestOf();
        if (bestOf == null || (bestOf != 1 && bestOf != 3 && bestOf != 5)) {
            throw new BadRequestException("Choose BO1, BO3 or BO5.");
        }
        if (match.bestOf() == bestOf) {
            return MatchResponse.from(match);
        }
        if (match.scoreA() != 0 || match.scoreB() != 0 || match.winnerTeamId() != null
                || matchRepository.hasRecordedGames(matchId)) {
            throw new ConflictException("The series format is locked after a score or game import.");
        }
        databaseActorContext.apply(actor);
        return matchRepository.changeFormat(matchId, bestOf)
                .map(MatchResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
    }

    @Transactional
    public MatchResponse scheduleMatch(UUID matchId, ScheduleMatchRequest request) {
        if (request == null || request.scheduledAt() == null) {
            throw new BadRequestException("Match scheduledAt is required.");
        }

        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockEditableMatch(actor, matchId, MatchAction.SCHEDULE, request.expectedUpdatedAt());
        databaseActorContext.apply(actor);

        TournamentMatch updated = matchRepository.schedule(match.id(), request.scheduledAt())
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
        notifyMatchScheduled(updated);
        return MatchResponse.from(updated);
    }

    @Transactional
    public MatchResponse startMatch(UUID matchId, MatchActionRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockEditableMatch(actor, matchId, MatchAction.START, expectedUpdatedAt(request));
        ensureCanStart(match);
        databaseActorContext.apply(actor);

        return matchRepository.start(match.id(), now())
                .map(MatchResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
    }

    @Transactional
    public MatchResponse restoreMatch(UUID matchId, MatchActionRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockEditableMatch(actor, matchId, MatchAction.RESTORE, expectedUpdatedAt(request));
        databaseActorContext.apply(actor);
        return matchRepository.restore(match.id())
                .map(MatchResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
    }

    @Transactional
    public MatchResponse cancelMatch(UUID matchId, CancelMatchRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockEditableMatch(
                actor,
                matchId,
                MatchAction.CANCEL,
                request == null ? null : request.expectedUpdatedAt());
        if (match.bracketPosition() != null && (match.teamAId() == null || match.teamBId() == null)) {
            throw new ConflictException("Wait for both teams to qualify before cancelling a bracket match.");
        }
        databaseActorContext.apply(actor);
        return matchRepository.cancel(match.id(), normalizeReason(request == null ? null : request.reason()), now())
                .map(MatchResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
    }

    @Transactional
    public MatchResponse finishMatch(UUID matchId, MatchActionRequest request) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockEditableMatch(actor, matchId, MatchAction.FINISH, expectedUpdatedAt(request));
        validateExistingFinishedResult(match);
        databaseActorContext.apply(actor);

        TournamentMatch updated = matchRepository.finish(match.id(), now())
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
        matchAdvancementService.advanceAfterResult(match, updated, actor.profileId());
        return MatchResponse.from(updated);
    }

    @Transactional
    public MatchResponse submitResult(UUID matchId, SubmitMatchResultRequest request) {
        if (request == null || request.scoreA() == null || request.scoreB() == null || request.winnerTeamId() == null) {
            throw new BadRequestException("Match scoreA, scoreB, and winnerTeamId are required.");
        }

        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockMatch(actor, matchId);
        if (match.status() == MatchStatus.FINISHED && match.scoreA() == request.scoreA() && match.scoreB() == request.scoreB()
                && request.winnerTeamId().equals(match.winnerTeamId())) {
            // The same result twice, or sent by two organizers at once: the second one changes nothing.
            return MatchResponse.from(match);
        }
        ensureAllowed(match, MatchAction.SUBMIT_RESULT, request.expectedUpdatedAt());
        validateResult(match, request.scoreA(), request.scoreB(), request.winnerTeamId());
        databaseActorContext.apply(actor);

        TournamentMatch updated = matchRepository.submitResult(
                        match.id(),
                        request.scoreA(),
                        request.scoreB(),
                        request.winnerTeamId(),
                        now())
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
        matchAdvancementService.advanceAfterResult(match, updated, actor.profileId());
        if (match.groupId() != null && match.status() == MatchStatus.FINISHED) {
            tournamentBracketService.ensureGroupCorrectionPreservesPlayoffSeeds(match.tournamentId());
        }

        return MatchResponse.from(updated);
    }

    private TournamentMatch lockEditableMatch(
            AuthenticatedActor actor,
            UUID matchId,
            MatchAction action,
            OffsetDateTime expectedUpdatedAt
    ) {
        TournamentMatch match = lockMatch(actor, matchId);
        ensureAllowed(match, action, expectedUpdatedAt);
        return match;
    }

    /**
     * #151: a request made from a version of the match that has since changed is stale, and the action table
     * ({@link MatchAction}) decides what the current status allows. Both answer 409 and change nothing.
     */
    private static void ensureAllowed(TournamentMatch match, MatchAction action, OffsetDateTime expectedUpdatedAt) {
        if (expectedUpdatedAt != null
                && (match.updatedAt() == null || !match.updatedAt().toInstant().equals(expectedUpdatedAt.toInstant()))) {
            throw new StaleStateException("This match has changed since it was loaded; reload it and try again.");
        }
        if (!action.isAllowedFrom(match.status())) {
            throw new ConflictException(action.refusalFrom(match.status()));
        }
    }

    private static OffsetDateTime expectedUpdatedAt(MatchActionRequest request) {
        return request == null ? null : request.expectedUpdatedAt();
    }

    private TournamentMatch lockMatch(AuthenticatedActor actor, UUID matchId) {
        UUID tournamentId = findMatch(matchId).tournamentId();
        tournamentRepository.lockForUpdate(tournamentId);
        ensureCanManage(actor, tournamentId);
        Tournament tournament = tournamentRepository.findById(tournamentId)
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", tournamentId));
        if (tournament.status() == TournamentStatus.FINISHED || tournament.status() == TournamentStatus.ARCHIVED) {
            throw new ConflictException("Matches cannot be changed after the tournament closes.");
        }
        if (tournament.status() != TournamentStatus.LIVE) {
            throw new ConflictException("Start the tournament before managing matches.");
        }
        if (tournament.format() != TournamentFormat.GROUPS_PLAYOFF
                && tournamentRepository.bracketRosterChanged(tournamentId)) {
            throw new ConflictException("Rebuild the bracket to include the current approved teams first.");
        }
        return findMatch(matchId);
    }

    private TournamentMatch findMatch(UUID matchId) {
        return matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
    }

    private void ensureCanManage(AuthenticatedActor actor, UUID tournamentId) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()) {
            return;
        }

        if (actor.role() == ProfileRole.ORGANIZER
                && (tournamentRepository.canManage(tournamentId, profileId, false)
                || tournamentRepository.hasStaffRole(tournamentId, profileId, TournamentStaffRole.REFEREE))) {
            return;
        }

        throw new AccessDeniedException("Only tournament managers, assigned referees, or admins can manage matches.");
    }

    private void ensureCanStart(TournamentMatch match) {
        if (match.scheduledAt() != null && match.scheduledAt().isAfter(now())) {
            throw new ConflictException("Match cannot be started before its scheduled time.");
        }

        ensureRealTeams(match);
    }

    private void validateExistingFinishedResult(TournamentMatch match) {
        validateResult(match, match.scoreA(), match.scoreB(), match.winnerTeamId());
    }

    private void validateResult(TournamentMatch match, int scoreA, int scoreB, UUID winnerTeamId) {
        ensureRealTeams(match);
        validateBestOf(match.bestOf());

        int requiredWins = (match.bestOf() / 2) + 1;
        if (scoreA < 0 || scoreB < 0) {
            throw new BadRequestException("Match scores must be non-negative.");
        }

        if (scoreA == 0 && scoreB == 0) {
            throw new BadRequestException("Match result cannot be 0:0.");
        }

        if (scoreA == scoreB) {
            throw new BadRequestException("Draw results are not supported for this match format.");
        }

        if (Math.max(scoreA, scoreB) != requiredWins) {
            throw new BadRequestException("Match result must give the winner exactly %d game wins.".formatted(requiredWins));
        }

        if (Math.min(scoreA, scoreB) >= requiredWins) {
            throw new BadRequestException("Match result cannot exceed the required number of wins.");
        }

        if (scoreA + scoreB > match.bestOf()) {
            throw new BadRequestException("Match result cannot exceed bestOf.");
        }

        if (!winnerTeamId.equals(match.teamAId()) && !winnerTeamId.equals(match.teamBId())) {
            throw new BadRequestException("winnerTeamId must be one of the teams in the match.");
        }

        UUID scoreWinner = scoreA > scoreB ? match.teamAId() : match.teamBId();
        if (!winnerTeamId.equals(scoreWinner)) {
            throw new BadRequestException("winnerTeamId must match the submitted score winner.");
        }

        var recordedWins = matchRepository.countImportedGameWins(match.id());
        if (scoreA < recordedWins.teamA() || scoreB < recordedWins.teamB()) {
            throw new ConflictException("The result conflicts with wins already recorded in imported games.");
        }
    }

    private void validateBestOf(int bestOf) {
        if (bestOf <= 0 || bestOf % 2 == 0) {
            throw new BadRequestException("Match bestOf must be a positive odd number.");
        }
    }

    private void ensureRealTeams(TournamentMatch match) {
        if (match.teamAId() == null || match.teamBId() == null) {
            throw new ConflictException("Match must have two teams before it can be managed.");
        }
    }

    private String normalizeReason(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }

        return value.trim();
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }

    /** Written in the scheduling transaction (#156): the schedule and its notifications commit or roll back together. */
    private void notifyMatchScheduled(TournamentMatch match) {
        String tournamentTitle = tournamentRepository.findById(match.tournamentId())
                .map(Tournament::title)
                .orElse("DotaOps tournament");
        matchRepository.findTeamCaptainsByMatchId(match.id())
                .forEach(recipient -> notificationOutboxService.createMatchScheduledNotification(
                        match,
                        tournamentTitle,
                        recipient));
    }
}

package si.um.feri.dotaops.backend.opendota.service;

import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.UUID;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;
import si.um.feri.dotaops.backend.opendota.domain.LinkedMatchGame;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.repository.MatchGameLinkRepository;
import si.um.feri.dotaops.backend.opendota.repository.MatchGameLinkRepository.GameOwner;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.tournament.domain.MatchStatus;
import si.um.feri.dotaops.backend.tournament.domain.TournamentMatch;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.repository.MatchRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;

/**
 * Links OpenDota games to the games of a tournament series and queues their imports (#157). Only the managers of
 * the match's tournament may do this: a global ORGANIZER who owns or staffs it, or an ADMIN (security model,
 * tournament/match import create). The worker resolves sides when it processes the import.
 */
@Service
public class LinkedMatchImportService {

    static final int MAX_BULK_GAMES = 7;

    private final MatchRepository matchRepository;
    private final TournamentRepository tournamentRepository;
    private final MatchGameLinkRepository linkRepository;
    private final MatchImportRepository matchImportRepository;
    private final CurrentUserProvider currentUserProvider;
    private final DatabaseActorContext databaseActorContext;
    private final RequestRateLimiter requestRateLimiter;

    public LinkedMatchImportService(
            MatchRepository matchRepository,
            TournamentRepository tournamentRepository,
            MatchGameLinkRepository linkRepository,
            MatchImportRepository matchImportRepository,
            CurrentUserProvider currentUserProvider,
            DatabaseActorContext databaseActorContext,
            RequestRateLimiter requestRateLimiter
    ) {
        this.matchRepository = matchRepository;
        this.tournamentRepository = tournamentRepository;
        this.linkRepository = linkRepository;
        this.matchImportRepository = matchImportRepository;
        this.currentUserProvider = currentUserProvider;
        this.databaseActorContext = databaseActorContext;
        this.requestRateLimiter = requestRateLimiter;
    }

    @Transactional(readOnly = true)
    public List<LinkedMatchGame> listGames(UUID matchId) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = findMatch(matchId);
        ensureCanManage(actor, match);
        return linkRepository.findByMatchId(matchId);
    }

    /**
     * Links one OpenDota game. Without a game number it becomes the next game of the series. Linking the same game
     * to the same number again is a no-op; any other reuse of a game or a number is a conflict.
     */
    @Transactional
    public LinkedMatchGame linkGame(UUID matchId, LinkGameCommand command, String clientIp) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockManagedMatch(actor, matchId);
        ensureLinkable(match);
        String dotaMatchId = normalizeDotaMatchId(command.dotaMatchId());
        UUID radiantPick = validatePick(match, command.radiantTeamId());

        requestRateLimiter.checkMatchImport(actor.requireProfileId(), clientIp);
        databaseActorContext.apply(actor);
        return link(match, dotaMatchId, command.gameNumber(), radiantPick, actor.requireProfileId());
    }

    /** Links several games in the order given, using the lowest available game numbers. */
    @Transactional
    public List<LinkedMatchGame> linkSeries(UUID matchId, List<String> dotaMatchIds, String clientIp) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockManagedMatch(actor, matchId);
        ensureLinkable(match);
        if (dotaMatchIds == null || dotaMatchIds.isEmpty()) {
            throw new BadRequestException("At least one Dota match id is required.");
        }

        if (dotaMatchIds.size() > Math.min(MAX_BULK_GAMES, match.bestOf())) {
            throw new BadRequestException("A best-of-%d series has at most %d games.".formatted(match.bestOf(), match.bestOf()));
        }

        LinkedHashSet<String> normalized = new LinkedHashSet<>();
        for (String dotaMatchId : dotaMatchIds) {
            if (!normalized.add(normalizeDotaMatchId(dotaMatchId))) {
                throw new BadRequestException("Dota match id %s is listed twice.".formatted(dotaMatchId.trim()));
            }
        }

        requestRateLimiter.checkMatchImport(actor.requireProfileId(), clientIp);
        databaseActorContext.apply(actor);
        // Lock provider ids in a stable order even when two series submit overlapping sets.
        normalized.stream().sorted().forEach(matchImportRepository::lockDotaMatchId);
        List<LinkedMatchGame> linked = new ArrayList<>();
        for (String dotaMatchId : normalized) {
            linked.add(link(match, dotaMatchId, null, null, actor.requireProfileId()));
        }

        return linked;
    }

    /**
     * Links one game for a trusted server-side caller (the replay command) through the same path as
     * {@link #linkGame}, without the HTTP permission check and rate limit: the caller has authorized the write and
     * applied its own database actor context. The sides are left to the worker's resolution.
     */
    @Transactional
    public LinkedMatchGame linkTrusted(UUID matchId, String dotaMatchId, int gameNumber, UUID requestedBy) {
        TournamentMatch match = findMatch(matchId);
        tournamentRepository.lockForUpdate(match.tournamentId());
        match = findMatch(matchId);
        ensureLinkable(match);
        return link(match, normalizeDotaMatchId(dotaMatchId), gameNumber, null, requestedBy);
    }

    /**
     * Records which team played Radiant after resolution failed, and queues the import again. The worker still
     * rejects a pick that contradicts the game's OpenDota team ids.
     */
    @Transactional
    public LinkedMatchGame pickSides(UUID matchId, int gameNumber, UUID radiantTeamId, String clientIp) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        TournamentMatch match = lockManagedMatch(actor, matchId);
        ensureLinkable(match);
        if (radiantTeamId == null) {
            throw new BadRequestException("radiantTeamId is required.");
        }

        UUID radiant = validatePick(match, radiantTeamId);
        LinkedMatchGame game = findGame(matchId, gameNumber);
        Optional<MatchImport> matchImport = lockGameImport(game);

        requestRateLimiter.checkMatchImport(actor.requireProfileId(), clientIp);
        databaseActorContext.apply(actor);
        linkRepository.setExplicitSides(game.gameId(), radiant, otherTeam(match, radiant));
        if (matchImport.isPresent()) {
            matchImportRepository.requeue(
                    matchImport.orElseThrow().id(),
                    actor.requireProfileId(),
                    "Sides picked by the organizer; queued.");
        }

        return findGame(matchId, gameNumber);
    }

    /** Removes a wrongly linked game together with its imported player rows. */
    @Transactional
    public void unlinkGame(UUID matchId, int gameNumber) {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        lockManagedMatch(actor, matchId);
        LinkedMatchGame game = findGame(matchId, gameNumber);
        lockGameImport(game);

        databaseActorContext.apply(actor);
        linkRepository.deleteGame(game.gameId());
    }

    private LinkedMatchGame link(
            TournamentMatch match,
            String requestedDotaMatchId,
            Integer requestedGameNumber,
            UUID radiantPick,
            UUID requestedBy
    ) {
        matchImportRepository.lockDotaMatchId(requestedDotaMatchId);
        Optional<MatchImport> existingImport = matchImportRepository.findByDotaMatchIdForUpdate(requestedDotaMatchId);
        String dotaMatchId = existingImport.map(MatchImport::dotaMatchId).orElse(requestedDotaMatchId);
        Optional<GameOwner> owner = linkRepository.findGameByDotaMatchId(dotaMatchId);
        if (owner.isPresent() && owner.orElseThrow().matchId() != null) {
            GameOwner existing = owner.orElseThrow();
            if (!existing.matchId().equals(match.id())) {
                throw new ConflictException("This OpenDota game is already linked to another match.");
            }

            if (requestedGameNumber == null || requestedGameNumber == existing.gameNumber()) {
                return findGame(match.id(), existing.gameNumber());
            }

            throw new ConflictException("This OpenDota game is already linked as game %d.".formatted(existing.gameNumber()));
        }
        ensureNotProcessing(existingImport);

        int gameNumber = requestedGameNumber == null ? linkRepository.nextGameNumber(match.id(), match.bestOf()) : requestedGameNumber;
        if (gameNumber < 1 || gameNumber > match.bestOf()) {
            throw new BadRequestException("Game number must be between 1 and %d for this series.".formatted(match.bestOf()));
        }

        Optional<LinkedMatchGame> slot = linkRepository.findByMatchIdAndGameNumber(match.id(), gameNumber);
        if (slot.isPresent() && slot.orElseThrow().dotaMatchId() != null) {
            throw new ConflictException("Game %d of this series is already linked.".formatted(gameNumber));
        }

        UUID gameId;
        try {
            if (owner.isPresent()) {
                // Imported standalone earlier (for example by a player): move that game into the series.
                if (slot.isPresent()) {
                    throw new ConflictException("Game %d of this series already exists.".formatted(gameNumber));
                }

                gameId = owner.orElseThrow().gameId();
                linkRepository.attachStandaloneGame(gameId, match.id(), gameNumber);
            } else if (slot.isPresent()) {
                gameId = slot.orElseThrow().gameId();
                linkRepository.setDotaMatchId(gameId, dotaMatchId);
            } else {
                gameId = linkRepository.insertGame(match.id(), gameNumber, dotaMatchId);
            }
        } catch (DataIntegrityViolationException exception) {
            throw new ConflictException("Game %d of this series was linked at the same time. Reload and try again.".formatted(gameNumber));
        }

        if (radiantPick != null) {
            linkRepository.setExplicitSides(gameId, radiantPick, otherTeam(match, radiantPick));
        }

        String message = "Linked as game %d; queued.".formatted(gameNumber);
        if (existingImport.isPresent()) {
            // Re-run so the players pick up this series' teams.
            matchImportRepository.requeue(existingImport.orElseThrow().id(), requestedBy, message);
        } else {
            matchImportRepository.createQueued(dotaMatchId, requestedBy);
        }

        return findGame(match.id(), gameNumber);
    }

    private TournamentMatch lockManagedMatch(AuthenticatedActor actor, UUID matchId) {
        TournamentMatch match = findMatch(matchId);
        ensureCanManage(actor, match);
        tournamentRepository.lockForUpdate(match.tournamentId());
        TournamentMatch lockedMatch = findMatch(matchId);
        ensureCanManage(actor, lockedMatch);
        var tournament = tournamentRepository.findById(lockedMatch.tournamentId())
                .orElseThrow(() -> new ResourceNotFoundException("Tournament", "id", lockedMatch.tournamentId()));
        if (tournament.status() != TournamentStatus.LIVE) {
            throw new ConflictException("Games can only be managed while the tournament is live.");
        }
        return lockedMatch;
    }

    private Optional<MatchImport> lockGameImport(LinkedMatchGame game) {
        if (game.dotaMatchId() == null) {
            return Optional.empty();
        }
        matchImportRepository.lockDotaMatchId(game.dotaMatchId().replaceFirst("^0+(?=[0-9])", ""));
        Optional<MatchImport> matchImport = matchImportRepository.findByDotaMatchIdForUpdate(game.dotaMatchId())
                .filter(row -> Objects.equals(row.matchGameId(), game.gameId()));
        ensureNotProcessing(matchImport);
        return matchImport;
    }

    private static void ensureNotProcessing(Optional<MatchImport> matchImport) {
        if (matchImport.map(MatchImport::status).orElse(null) == MatchImportStatus.PROCESSING) {
            throw new ConflictException("This game is being imported right now. Try again in a moment.");
        }
    }

    private TournamentMatch findMatch(UUID matchId) {
        return matchRepository.findById(matchId)
                .orElseThrow(() -> new ResourceNotFoundException("Match", "id", matchId));
    }

    private LinkedMatchGame findGame(UUID matchId, int gameNumber) {
        return linkRepository.findByMatchIdAndGameNumber(matchId, gameNumber)
                .orElseThrow(() -> new ResourceNotFoundException("Match game", "gameNumber", gameNumber));
    }

    private void ensureCanManage(AuthenticatedActor actor, TournamentMatch match) {
        UUID profileId = actor.requireProfileId();
        if (actor.isAdmin()) {
            return;
        }

        if (actor.role() == ProfileRole.ORGANIZER
                && (tournamentRepository.canManage(match.tournamentId(), profileId, false)
                || tournamentRepository.hasStaffRole(match.tournamentId(), profileId, TournamentStaffRole.REFEREE))) {
            return;
        }

        throw new AccessDeniedException("Only tournament managers, assigned referees, or admins can link games.");
    }

    private static void ensureLinkable(TournamentMatch match) {
        if (match.status() == MatchStatus.CANCELLED) {
            throw new ConflictException("Games cannot be linked to a cancelled match.");
        }

        if (match.teamAId() == null || match.teamBId() == null) {
            throw new ConflictException("The match needs both teams before games can be linked.");
        }
    }

    private static UUID validatePick(TournamentMatch match, UUID radiantTeamId) {
        if (radiantTeamId == null) {
            return null;
        }

        if (!radiantTeamId.equals(match.teamAId()) && !radiantTeamId.equals(match.teamBId())) {
            throw new BadRequestException("radiantTeamId must be one of the teams in the match.");
        }

        return radiantTeamId;
    }

    private static UUID otherTeam(TournamentMatch match, UUID teamId) {
        return teamId.equals(match.teamAId()) ? match.teamBId() : match.teamAId();
    }

    static String normalizeDotaMatchId(String value) {
        if (!StringUtils.hasText(value)) {
            throw new BadRequestException("Dota match id is required.");
        }

        String normalized = value.trim();
        if (!normalized.matches("^[0-9]{1,18}$") || Long.parseLong(normalized) <= 0) {
            throw new BadRequestException("Dota match id must be a positive number.");
        }

        return Long.toString(Long.parseLong(normalized));
    }

    /**
     * @param gameNumber    optional; the next free number of the series when omitted
     * @param radiantTeamId optional explicit side pick; must be one of the match's teams
     */
    public record LinkGameCommand(String dotaMatchId, Integer gameNumber, UUID radiantTeamId) {
    }
}

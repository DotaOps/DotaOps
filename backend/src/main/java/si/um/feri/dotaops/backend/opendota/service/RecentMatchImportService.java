package si.um.feri.dotaops.backend.opendota.service;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.ApiErrorCode;
import si.um.feri.dotaops.backend.common.error.ApiException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.PlayerMatchHistory;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.repository.PlayerMatchHistoryRepository;
import si.um.feri.dotaops.backend.opendota.web.MatchHistoryImportResponse;
import si.um.feri.dotaops.backend.opendota.web.OwnMatchImportResponse;
import si.um.feri.dotaops.backend.opendota.web.RecentMatchImportResponse;
import si.um.feri.dotaops.backend.profile.domain.Profile;
import si.um.feri.dotaops.backend.profile.repository.ProfileRepository;

/**
 * The linked player's public games. Full match details go through the worker. Personal history
 * uses the player's own stat lines, without requesting a replay or ten-player payload per game.
 */
@Service
public class RecentMatchImportService {

    /** How many recent games one request queues (plan section 3.2: the last 50 games). */
    public static final int RECENT_MATCH_LIMIT = 50;

    /** How many rows the player's import list shows. */
    public static final int OWN_IMPORT_LIST_LIMIT = 100;

    private static final Logger LOGGER = LoggerFactory.getLogger(RecentMatchImportService.class);

    private final MatchImportRepository matchImportRepository;
    private final PlayerMatchHistoryRepository historyRepository;
    private final ProfileRepository profileRepository;
    private final OpenDotaClient openDotaClient;
    private final OpenDotaRequestThrottle throttle;
    private final CurrentUserProvider currentUserProvider;
    private final RequestRateLimiter requestRateLimiter;

    public RecentMatchImportService(
            MatchImportRepository matchImportRepository,
            PlayerMatchHistoryRepository historyRepository,
            ProfileRepository profileRepository,
            OpenDotaClient openDotaClient,
            OpenDotaRequestThrottle throttle,
            CurrentUserProvider currentUserProvider,
            RequestRateLimiter requestRateLimiter
    ) {
        this.matchImportRepository = matchImportRepository;
        this.historyRepository = historyRepository;
        this.profileRepository = profileRepository;
        this.openDotaClient = openDotaClient;
        this.throttle = throttle;
        this.currentUserProvider = currentUserProvider;
        this.requestRateLimiter = requestRateLimiter;
    }

    /**
     * Queues the player's recent public games. Games already imported or on their way are left alone; failed
     * imports are queued again.
     */
    public RecentMatchImportResponse importRecent(String clientIp) {
        UUID profileId = playerId();
        long accountId = prepareImport(profileId, clientIp);
        List<Long> matchIds;
        try {
            throttle.acquire();
            matchIds = openDotaClient.fetchRecentMatchIds(accountId, RECENT_MATCH_LIMIT);
        } catch (OpenDotaClientException exception) {
            throw unavailable(exception);
        }

        int queued = 0;
        int requeued = 0;
        int alreadyImported = 0;
        for (Long matchId : matchIds) {
            String dotaMatchId = Long.toString(matchId);
            Optional<MatchImport> existing = matchImportRepository.findByDotaMatchId(dotaMatchId);
            if (existing.isEmpty()) {
                if (createQueued(dotaMatchId, profileId)) {
                    queued++;
                } else {
                    alreadyImported++;
                }
            } else if (existing.orElseThrow().status() == MatchImportStatus.ERROR) {
                matchImportRepository.requeue(
                        existing.orElseThrow().id(),
                        profileId,
                        "Requested again by \"Import my recent matches\"; queued.");
                requeued++;
            } else {
                alreadyImported++;
            }
        }

        return new RecentMatchImportResponse(matchIds.size(), queued, requeued, alreadyImported);
    }

    public MatchHistoryImportResponse importHistory(String clientIp) {
        UUID profileId = playerId();
        long accountId = prepareImport(profileId, clientIp);
        PlayerMatchHistory history;
        try {
            throttle.acquire();
            history = openDotaClient.fetchPlayerHistory(accountId);
        } catch (OpenDotaClientException exception) {
            throw unavailable(exception);
        }
        historyRepository.save(profileId, accountId, history.games());
        return new MatchHistoryImportResponse(history.games().size(), history.skipped());
    }

    private UUID playerId() {
        AuthenticatedActor actor = currentUserProvider.requireActor();
        if (!actor.isPlayer()) {
            throw new AccessDeniedException("Player profile role is required.");
        }
        return actor.requireProfileId();
    }

    private long prepareImport(UUID profileId, String clientIp) {
        long accountId = accountId(profileRepository.findById(profileId)
                .orElseThrow(() -> new ConflictException("Create your profile before importing matches.")));
        requestRateLimiter.checkRecentMatchImport(profileId, clientIp);
        return accountId;
    }

    private static ApiException unavailable(OpenDotaClientException exception) {
        LOGGER.warn("Player matches could not be listed: {}", exception.errorCode());
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.PROVIDER_UNAVAILABLE,
                "OpenDota is temporarily unavailable. Try again later.");
    }

    @Transactional(readOnly = true)
    public List<OwnMatchImportResponse> ownImports() {
        UUID profileId = playerId();
        return matchImportRepository.findOwn(profileId, OWN_IMPORT_LIST_LIMIT)
                .stream()
                .map(OwnMatchImportResponse::from)
                .toList();
    }

    private boolean createQueued(String dotaMatchId, UUID profileId) {
        try {
            matchImportRepository.createQueued(dotaMatchId, profileId);
            return true;
        } catch (DataIntegrityViolationException exception) {
            // Someone queued the same game a moment earlier.
            return false;
        }
    }

    private static long accountId(Profile profile) {
        if (profile.opendotaAccountId() != null && profile.opendotaAccountId() > 0) {
            return profile.opendotaAccountId();
        }

        if (profile.steamId() == null || profile.steamId().isBlank()) {
            throw new ConflictException("Link your Steam account to import your matches.");
        }

        try {
            long converted = DotaAccountIdConverter.steamId64ToAccountId32(profile.steamId());
            if (converted > 0) {
                return converted;
            }
        } catch (IllegalArgumentException exception) {
            // A malformed Steam ID and a reserved account ID both require a valid link.
        }
        throw new ConflictException("Your linked Steam account cannot be used to find your Dota matches.");
    }
}

package si.um.feri.dotaops.backend.opendota.service;

import java.util.HashSet;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import si.um.feri.dotaops.backend.analytics.service.AnalyticsRefreshService;
import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.opendota.domain.ClaimedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchPlayerImport;
import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides;
import si.um.feri.dotaops.backend.opendota.repository.LinkedGameRepository;
import si.um.feri.dotaops.backend.opendota.repository.LinkedGameRepository.LinkedGameContext;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;

/**
 * Runs claimed imports to completion (#159): fetch the payload, normalize it, resolve the sides of a linked game
 * (#157) and store everything under the claim. Temporary provider failures go back to the queue with backoff;
 * everything else fails the import with a code the UI can explain.
 */
@Service
public class MatchImportProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger(MatchImportProcessor.class);

    private final MatchImportRepository matchImportRepository;
    private final LinkedGameRepository linkedGameRepository;
    private final MatchPayloadSource payloadSource;
    private final OpenDotaMatchNormalizationService normalizationService;
    private final GameSideResolver sideResolver;
    private final RawRetentionPolicy rawRetentionPolicy;
    private final AnalyticsRefreshService analyticsRefreshService;
    private final MatchImportWorkerProperties properties;

    public MatchImportProcessor(
            MatchImportRepository matchImportRepository,
            LinkedGameRepository linkedGameRepository,
            MatchPayloadSource payloadSource,
            OpenDotaMatchNormalizationService normalizationService,
            GameSideResolver sideResolver,
            RawRetentionPolicy rawRetentionPolicy,
            AnalyticsRefreshService analyticsRefreshService,
            MatchImportWorkerProperties properties
    ) {
        this.matchImportRepository = matchImportRepository;
        this.linkedGameRepository = linkedGameRepository;
        this.payloadSource = payloadSource;
        this.normalizationService = normalizationService;
        this.sideResolver = sideResolver;
        this.rawRetentionPolicy = rawRetentionPolicy;
        this.analyticsRefreshService = analyticsRefreshService;
        this.properties = properties;
    }

    /**
     * Claims and processes up to {@code maxImports} due imports, one after another.
     *
     * @return how many imports were claimed
     */
    public int processDueImports(int maxImports) {
        int abandoned = matchImportRepository.failAbandoned(properties.maxAttempts());
        if (abandoned > 0) {
            LOGGER.warn("{} match import(s) failed after their claims kept expiring.", abandoned);
        }

        int malformed = matchImportRepository.failMalformed();
        if (malformed > 0) {
            LOGGER.warn("{} match import(s) failed because their Dota match id is not a number.", malformed);
        }

        int processed = 0;
        while (processed < maxImports) {
            Optional<ClaimedMatchImport> claimed = matchImportRepository.claimNext(properties.lease());
            if (claimed.isEmpty()) {
                break;
            }

            processed++;
            try {
                process(claimed.orElseThrow());
            } catch (RuntimeException exception) {
                // The lease expires and the import is reclaimed, up to the attempt cap.
                LOGGER.error("Match import {} failed unexpectedly.", claimed.orElseThrow().id(), exception);
            }
        }

        return processed;
    }

    /** Processes one claimed import. Returns the stored state, or empty if the claim was lost meanwhile. */
    public Optional<MatchImport> process(ClaimedMatchImport claimed) {
        MatchImport matchImport = claimed.matchImport();
        long dotaMatchId = Long.parseLong(matchImport.dotaMatchId());

        FetchedMatchPayload fetched;
        try {
            fetched = payloadSource.fetch(dotaMatchId);
        } catch (OpenDotaClientException exception) {
            return failOrRetry(claimed, exception.errorCode(), exception.getMessage());
        }

        OpenDotaRawMatchResponse rawMatch = fetched.match();
        NormalizedMatchImport normalized;
        try {
            normalized = normalizationService.normalize(matchImport.dotaMatchId(), rawMatch);
        } catch (Exception exception) {
            LOGGER.warn("OpenDota payload of match {} could not be normalized.", dotaMatchId, exception);
            return matchImportRepository.failClaim(
                    claimed.id(),
                    claimed.claimToken(),
                    OpenDotaErrorCode.INVALID_PROVIDER_RESPONSE,
                    "OpenDota match payload could not be normalized.");
        }

        ResolvedSides sides = null;
        if (matchImport.matchGameId() != null && matchImport.matchId() != null) {
            Optional<LinkedGameContext> context = linkedGameRepository.findContext(matchImport.matchGameId());
            if (context.isEmpty()) {
                return matchImportRepository.failClaim(
                        claimed.id(),
                        claimed.claimToken(),
                        OpenDotaErrorCode.SIDE_RESOLUTION_FAILED,
                        "The linked match needs both teams before its games can be imported.");
            }

            GameSideResolver.Resolution resolution = sideResolver.resolve(evidence(context.orElseThrow(), rawMatch, normalized));
            if (!resolution.resolved()) {
                return matchImportRepository.failClaim(
                        claimed.id(),
                        claimed.claimToken(),
                        resolution.errorCode(),
                        resolution.message());
            }

            sides = resolution.sides();
        }

        Optional<MatchImport> stored = matchImportRepository.completeClaim(
                claimed.id(),
                claimed.claimToken(),
                rawRetentionPolicy.apply(normalized, fetched.provenance()),
                sides,
                rawRetentionPolicy.provenanceJson(fetched.provenance()));
        if (stored.isEmpty()) {
            LOGGER.warn("Match import {} lost its claim before it could be stored; another attempt owns it.", claimed.id());
            return stored;
        }

        requestAnalyticsRefresh(matchImport.dotaMatchId());
        return stored;
    }

    private Optional<MatchImport> failOrRetry(ClaimedMatchImport claimed, OpenDotaErrorCode errorCode, String message) {
        if (errorCode != null && errorCode.retryable() && claimed.attemptCount() < properties.maxAttempts()) {
            return matchImportRepository.retryClaimLater(
                    claimed.id(),
                    claimed.claimToken(),
                    errorCode,
                    message,
                    properties.retryDelay(claimed.attemptCount()));
        }

        return matchImportRepository.failClaim(claimed.id(), claimed.claimToken(), errorCode, message);
    }

    private static GameSideResolver.Evidence evidence(
            LinkedGameContext context,
            OpenDotaRawMatchResponse rawMatch,
            NormalizedMatchImport normalized
    ) {
        Set<Long> radiant = new HashSet<>();
        Set<Long> dire = new HashSet<>();
        for (MatchPlayerImport player : normalized.players()) {
            if (player.dotaAccountId() == null) {
                continue;
            }

            if ("RADIANT".equals(player.teamSide())) {
                radiant.add(player.dotaAccountId());
            } else if ("DIRE".equals(player.teamSide())) {
                dire.add(player.dotaAccountId());
            }
        }

        return new GameSideResolver.Evidence(
                context.teamA(),
                context.teamB(),
                context.explicitRadiantTeamId(),
                rawMatch.radiantTeamId(),
                rawMatch.direTeamId(),
                radiant,
                dire);
    }

    private void requestAnalyticsRefresh(String dotaMatchId) {
        try {
            analyticsRefreshService.requestRefreshAfterSuccessfulImport(dotaMatchId);
        } catch (RuntimeException exception) {
            LOGGER.warn("Analytics refresh could not be scheduled after match import {}.", dotaMatchId, exception);
        }
    }
}

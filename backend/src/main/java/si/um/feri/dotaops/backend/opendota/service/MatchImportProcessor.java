package si.um.feri.dotaops.backend.opendota.service;

import java.time.Duration;
import java.util.HashSet;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import si.um.feri.dotaops.backend.analytics.service.AnalyticsRefreshService;
import si.um.feri.dotaops.backend.common.observability.CorrelationContext;
import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.opendota.domain.ClaimedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchParseState;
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
 * everything else fails the import with a code the UI can explain. An unparsed recent game first waits for the
 * parse it asked OpenDota for (plan section 3.2); after the last check the basic data is stored anyway.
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
    private final MatchParseRequester parseRequester;
    private final ObjectMapper objectMapper = new ObjectMapper();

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
        this(
                matchImportRepository,
                linkedGameRepository,
                payloadSource,
                normalizationService,
                sideResolver,
                rawRetentionPolicy,
                analyticsRefreshService,
                properties,
                MatchParseRequester.disabled());
    }

    @Autowired
    public MatchImportProcessor(
            MatchImportRepository matchImportRepository,
            LinkedGameRepository linkedGameRepository,
            MatchPayloadSource payloadSource,
            OpenDotaMatchNormalizationService normalizationService,
            GameSideResolver sideResolver,
            RawRetentionPolicy rawRetentionPolicy,
            AnalyticsRefreshService analyticsRefreshService,
            MatchImportWorkerProperties properties,
            MatchParseRequester parseRequester
    ) {
        this.matchImportRepository = matchImportRepository;
        this.linkedGameRepository = linkedGameRepository;
        this.payloadSource = payloadSource;
        this.normalizationService = normalizationService;
        this.sideResolver = sideResolver;
        this.rawRetentionPolicy = rawRetentionPolicy;
        this.analyticsRefreshService = analyticsRefreshService;
        this.properties = properties;
        this.parseRequester = parseRequester;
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
            Optional<ClaimedMatchImport> claimed = matchImportRepository.claimNext(properties.lease(), properties.maxAttempts());
            if (claimed.isEmpty()) {
                break;
            }

            processed++;
            ClaimedMatchImport claim = claimed.orElseThrow();
            // The worker's log lines and audit rows carry the id of the request that queued the import (#184).
            CorrelationContext.runWith(claim.correlationId(), Map.of("importId", claim.id().toString()), () -> {
                try {
                    process(claim);
                } catch (RuntimeException exception) {
                    // The lease expires and the import is reclaimed, up to the attempt cap.
                    LOGGER.error("Match import {} failed unexpectedly.", claim.id(), exception);
                }
                return null;
            });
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
            return failOrRetry(claimed, exception);
        }

        ParseStep parseStep = parseStep(claimed, dotaMatchId, fetched);
        if (parseStep.waiting() != null) {
            return parseStep.waiting();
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
                metadataJson(fetched, parseStep.state()));
        if (stored.isEmpty()) {
            LOGGER.warn("Match import {} lost its claim before it could be stored; another attempt owns it.", claimed.id());
            return stored;
        }

        requestAnalyticsRefresh(matchImport.dotaMatchId());
        return stored;
    }

    /**
     * Asks OpenDota to parse an unparsed recent game, or keeps waiting for a parse asked for earlier. Returns the
     * queued import while waiting; otherwise the parse state to store with the game.
     */
    private ParseStep parseStep(ClaimedMatchImport claimed, long dotaMatchId, FetchedMatchPayload fetched) {
        if (!parseRequester.enabled()) {
            return ParseStep.store(null);
        }

        MatchParseState state = matchImportRepository.parseState(claimed.id());
        boolean parsed = fetched.provenance().payloadVersion() != null;

        if (state.waiting()) {
            if (parsed) {
                return ParseStep.store(withOutcome(state, MatchParseState.PARSED));
            }

            if (state.checks() < parseRequester.maxChecks()) {
                return ParseStep.waitWith(matchImportRepository.waitForParse(
                        claimed.id(),
                        claimed.claimToken(),
                        parseRequester.checkInterval(),
                        state.checks() + 1,
                        "OpenDota is still parsing the replay; checking again in %d s (check %d of %d)."
                                .formatted(
                                        parseRequester.checkInterval().toSeconds(),
                                        state.checks() + 1,
                                        parseRequester.maxChecks())));
            }

            return ParseStep.store(withOutcome(state, MatchParseState.TIMEOUT));
        }

        if (state.settled() || !parseRequester.worthRequesting(fetched)) {
            return ParseStep.store(state.settled() ? state : null);
        }

        try {
            parseRequester.request(dotaMatchId);
        } catch (OpenDotaClientException exception) {
            LOGGER.warn("OpenDota did not accept the parse request for match {}; storing the basic data.", dotaMatchId);
            return ParseStep.store(new MatchParseState(null, 0, MatchParseState.REQUEST_FAILED));
        }

        if (parseRequester.maxChecks() == 0) {
            return ParseStep.store(new MatchParseState(null, 0, MatchParseState.TIMEOUT));
        }

        return ParseStep.waitWith(matchImportRepository.waitForParse(
                claimed.id(),
                claimed.claimToken(),
                parseRequester.checkInterval(),
                0,
                "Asked OpenDota to parse the replay; checking again in %d s."
                        .formatted(parseRequester.checkInterval().toSeconds())));
    }

    private static MatchParseState withOutcome(MatchParseState state, String outcome) {
        return new MatchParseState(state.requestedAt(), state.checks(), outcome);
    }

    /** Provenance, plus the settled parse request if there was one, merged into {@code match_imports.metadata}. */
    private String metadataJson(FetchedMatchPayload fetched, MatchParseState parse) {
        String provenance = rawRetentionPolicy.provenanceJson(fetched.provenance());
        if (parse == null) {
            return provenance;
        }

        try {
            ObjectNode node = (ObjectNode) objectMapper.readTree(provenance);
            ObjectNode parseNode = node.putObject("parse");
            if (parse.requestedAt() != null) {
                parseNode.put("requestedAt", parse.requestedAt());
            }
            parseNode.put("checks", parse.checks());
            parseNode.put("outcome", parse.outcome());
            return node.toString();
        } catch (Exception exception) {
            throw new IllegalStateException("Import metadata could not be built.", exception);
        }
    }

    /**
     * Result of the parse step: {@code waiting} is set when the import went back to the queue (empty if the claim
     * was lost); otherwise {@code state} is the parse state to store, or null when no parse was involved.
     */
    private record ParseStep(Optional<MatchImport> waiting, MatchParseState state) {

        static ParseStep waitWith(Optional<MatchImport> queued) {
            return new ParseStep(queued, null);
        }

        static ParseStep store(MatchParseState state) {
            return new ParseStep(null, state);
        }
    }

    private Optional<MatchImport> failOrRetry(ClaimedMatchImport claimed, OpenDotaClientException failure) {
        OpenDotaErrorCode errorCode = failure.errorCode();
        if (errorCode != null && errorCode.retryable() && claimed.attemptCount() < properties.maxAttempts()) {
            Duration backoff = properties.retryDelay(claimed.attemptCount());
            Duration delay = failure.retryAfter().compareTo(backoff) > 0 ? failure.retryAfter() : backoff;
            return matchImportRepository.retryClaimLater(
                    claimed.id(),
                    claimed.claimToken(),
                    errorCode,
                    failure.getMessage(),
                    delay);
        }

        return matchImportRepository.failClaim(claimed.id(), claimed.claimToken(), errorCode, failure.getMessage());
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

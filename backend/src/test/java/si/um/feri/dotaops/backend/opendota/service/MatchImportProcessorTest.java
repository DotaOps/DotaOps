package si.um.feri.dotaops.backend.opendota.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import si.um.feri.dotaops.backend.analytics.service.AnalyticsRefreshService;
import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.opendota.domain.ClaimedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.FetchedMatchPayload;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.MatchParseState;
import si.um.feri.dotaops.backend.opendota.domain.NormalizedMatchImport;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawPlayerResponse;
import si.um.feri.dotaops.backend.opendota.domain.ResolvedSides;
import si.um.feri.dotaops.backend.opendota.repository.LinkedGameRepository;
import si.um.feri.dotaops.backend.opendota.repository.LinkedGameRepository.LinkedGameContext;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.service.GameSideResolver.TeamEvidence;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class MatchImportProcessorTest {

    private static final UUID IMPORT_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID CLAIM = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID MATCH_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID GAME_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final UUID TEAM_A = UUID.fromString("77777777-7777-4777-8777-777777777777");
    private static final UUID TEAM_B = UUID.fromString("88888888-8888-4888-8888-888888888888");
    private static final String DOTA_MATCH_ID = "7894561230";

    private final MatchImportRepository repository = mock(MatchImportRepository.class);
    private final LinkedGameRepository linkedGameRepository = mock(LinkedGameRepository.class);
    private final MatchPayloadSource payloadSource = mock(MatchPayloadSource.class);
    private final AnalyticsRefreshService analyticsRefreshService = mock(AnalyticsRefreshService.class);
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final MatchImportWorkerProperties properties = new MatchImportWorkerProperties(
            false, null, null, Duration.ofMinutes(2), 3, Duration.ofSeconds(30), Duration.ofMinutes(5), Duration.ZERO);
    private final MatchImportProcessor processor = new MatchImportProcessor(
            repository,
            linkedGameRepository,
            payloadSource,
            new OpenDotaMatchNormalizationService(objectMapper),
            new GameSideResolver(),
            new RawRetentionPolicy(false),
            analyticsRefreshService,
            properties);
    private final MatchParseRequester parseRequester = mock(MatchParseRequester.class);
    private final MatchImportProcessor parsingProcessor = new MatchImportProcessor(
            repository,
            linkedGameRepository,
            payloadSource,
            new OpenDotaMatchNormalizationService(objectMapper),
            new GameSideResolver(),
            new RawRetentionPolicy(false),
            analyticsRefreshService,
            properties,
            parseRequester);

    @Test
    void standaloneImportIsNormalizedAndStoredWithoutSides() throws Exception {
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(eq(IMPORT_ID), eq(CLAIM), any(), isNull(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        assertThat(processor.process(claimed(null, null, 1))).isPresent();

        ArgumentCaptor<NormalizedMatchImport> normalized = ArgumentCaptor.forClass(NormalizedMatchImport.class);
        verify(repository).completeClaim(eq(IMPORT_ID), eq(CLAIM), normalized.capture(), isNull(), any());
        assertThat(normalized.getValue().players()).hasSize(1);
        assertThat(normalized.getValue().players().getFirst().dotaAccountId()).isEqualTo(39734273L);
        assertThat(normalized.getValue().matchGame().rawResponse()).contains("\"match_id\":7894561230");
        verify(linkedGameRepository, never()).findContext(any());
        verify(analyticsRefreshService).requestRefreshAfterSuccessfulImport(DOTA_MATCH_ID);
    }

    @Test
    void linkedImportStoresSidesResolvedFromOpenDotaTeamIds() throws Exception {
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(9000L, 8000L)));
        when(linkedGameRepository.findContext(GAME_ID)).thenReturn(Optional.of(new LinkedGameContext(
                new TeamEvidence(TEAM_A, 8000L, Set.of()),
                new TeamEvidence(TEAM_B, 9000L, Set.of()),
                null)));
        when(repository.completeClaim(eq(IMPORT_ID), eq(CLAIM), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, MATCH_ID, GAME_ID)));

        processor.process(claimed(MATCH_ID, GAME_ID, 1));

        verify(repository).completeClaim(
                eq(IMPORT_ID),
                eq(CLAIM),
                any(),
                eq(new ResolvedSides(TEAM_B, TEAM_A, ResolvedSides.SideSource.OPENDOTA_TEAM)),
                any());
    }

    @Test
    void linkedImportFailsWithSideCodeWhenSidesCannotBeResolved() throws Exception {
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));
        when(linkedGameRepository.findContext(GAME_ID)).thenReturn(Optional.of(new LinkedGameContext(
                new TeamEvidence(TEAM_A, null, Set.of()),
                new TeamEvidence(TEAM_B, null, Set.of()),
                null)));

        processor.process(claimed(MATCH_ID, GAME_ID, 1));

        verify(repository).failClaim(eq(IMPORT_ID), eq(CLAIM), eq(OpenDotaErrorCode.SIDE_RESOLUTION_FAILED), anyString());
        verify(repository, never()).completeClaim(any(), any(), any(), any(), any());
        verify(analyticsRefreshService, never()).requestRefreshAfterSuccessfulImport(anyString());
    }

    @Test
    void temporaryProviderFailureIsRetriedWithBackoffUntilTheAttemptCap() {
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID)))
                .thenThrow(new OpenDotaClientException(OpenDotaErrorCode.RATE_LIMITED, "OpenDota rate limit exceeded."));

        processor.process(claimed(null, null, 2));
        processor.process(claimed(null, null, 3));

        verify(repository).retryClaimLater(
                IMPORT_ID, CLAIM, OpenDotaErrorCode.RATE_LIMITED, "OpenDota rate limit exceeded.", Duration.ofMinutes(1));
        verify(repository, times(1)).retryClaimLater(any(), any(), any(), anyString(), any());
        verify(repository).failClaim(IMPORT_ID, CLAIM, OpenDotaErrorCode.RATE_LIMITED, "OpenDota rate limit exceeded.");
    }

    @Test
    void permanentProviderFailureFailsImmediately() {
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID)))
                .thenThrow(new OpenDotaClientException(OpenDotaErrorCode.MATCH_NOT_FOUND, "OpenDota match was not found."));

        processor.process(claimed(null, null, 1));

        verify(repository).failClaim(IMPORT_ID, CLAIM, OpenDotaErrorCode.MATCH_NOT_FOUND, "OpenDota match was not found.");
        verify(repository, never()).retryClaimLater(any(), any(), any(), anyString(), any());
    }

    @Test
    void lostClaimDoesNotTriggerAnalyticsRefresh() throws Exception {
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(any(), any(), any(), any(), any())).thenReturn(Optional.empty());

        assertThat(processor.process(claimed(null, null, 1))).isEmpty();
        verify(analyticsRefreshService, never()).requestRefreshAfterSuccessfulImport(anyString());
    }

    @Test
    void restartedWorkerProcessesTheSameImportAfterTheProviderRetryDelay() throws Exception {
        MatchImportWorkerProperties workerProperties = new MatchImportWorkerProperties(
                true, null, 1, Duration.ofMinutes(2), 3, Duration.ofSeconds(30), Duration.ofMinutes(5), Duration.ZERO);
        ClaimedMatchImport initial = claimed(null, null, 1);
        ClaimedMatchImport recovery = new ClaimedMatchImport(initial.matchImport(), UUID.randomUUID(), 2);
        when(repository.claimNext(workerProperties.lease(), 3)).thenReturn(Optional.of(initial), Optional.of(recovery));
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID)))
                .thenThrow(new OpenDotaClientException(OpenDotaErrorCode.RATE_LIMITED, "Rate limited.", null, Duration.ofMinutes(4)))
                .thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(eq(IMPORT_ID), eq(recovery.claimToken()), any(), isNull(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        new MatchImportWorker(processor, workerProperties).poll();
        verify(repository).retryClaimLater(IMPORT_ID, CLAIM, OpenDotaErrorCode.RATE_LIMITED, "Rate limited.", Duration.ofMinutes(4));
        verify(analyticsRefreshService, never()).requestRefreshAfterSuccessfulImport(anyString());

        MatchImportProcessor restarted = new MatchImportProcessor(repository, linkedGameRepository, payloadSource,
                new OpenDotaMatchNormalizationService(objectMapper), new GameSideResolver(), new RawRetentionPolicy(false),
                analyticsRefreshService, workerProperties);
        new MatchImportWorker(restarted, workerProperties).poll();

        verify(repository).completeClaim(eq(IMPORT_ID), eq(recovery.claimToken()), any(), isNull(), any());
        verify(analyticsRefreshService).requestRefreshAfterSuccessfulImport(DOTA_MATCH_ID);
    }

    @Test
    void importStaysReadyWhenAnalyticsRefreshSchedulingFails() throws Exception {
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));
        doThrow(new IllegalStateException("executor rejected"))
                .when(analyticsRefreshService)
                .requestRefreshAfterSuccessfulImport(DOTA_MATCH_ID);

        assertThat(processor.process(claimed(null, null, 1)))
                .get()
                .extracting(MatchImport::status)
                .isEqualTo(MatchImportStatus.READY);
    }

    @Test
    void processDueImportsFailsAbandonedClaimsThenDrainsUpToTheBatchSize() throws Exception {
        when(repository.claimNext(Duration.ofMinutes(2), 3))
                .thenReturn(Optional.of(claimed(null, null, 1)))
                .thenReturn(Optional.of(claimed(null, null, 1)))
                .thenReturn(Optional.empty());
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        assertThat(processor.processDueImports(5)).isEqualTo(2);
        verify(repository).failAbandoned(3);
        verify(repository).failMalformed();
        verify(repository, times(3)).claimNext(Duration.ofMinutes(2), 3);
    }

    @Test
    void anUnexpectedFailureInOneImportDoesNotStopTheBatch() throws Exception {
        when(repository.claimNext(Duration.ofMinutes(2), 3))
                .thenReturn(Optional.of(claimed(null, null, 1)))
                .thenReturn(Optional.of(claimed(null, null, 1)))
                .thenReturn(Optional.empty());
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID)))
                .thenThrow(new IllegalStateException("bug"))
                .thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        assertThat(processor.processDueImports(5)).isEqualTo(2);
        verify(repository, times(1)).completeClaim(any(), any(), any(), any(), any());
    }

    @Test
    void unparsedRecentGameRequestsAParseAndWaitsInsteadOfStoring() throws Exception {
        FetchedMatchPayload fetched = fetched(rawMatch(null, null));
        enableParsing(MatchParseState.none());
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched);
        when(parseRequester.worthRequesting(fetched)).thenReturn(true);
        when(repository.waitForParse(eq(IMPORT_ID), eq(CLAIM), eq(Duration.ofMinutes(1)), eq(0), anyString()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.QUEUED, null, null)));

        assertThat(parsingProcessor.process(claimed(null, null, 1)))
                .get()
                .extracting(MatchImport::status)
                .isEqualTo(MatchImportStatus.QUEUED);

        verify(parseRequester).request(Long.parseLong(DOTA_MATCH_ID));
        verify(repository, never()).completeClaim(any(), any(), any(), any(), any());
        verify(analyticsRefreshService, never()).requestRefreshAfterSuccessfulImport(anyString());
    }

    @Test
    void requestedParseThatIsStillPendingIsCheckedAgainLater() throws Exception {
        enableParsing(new MatchParseState("2026-12-04T10:00:00Z", 3, null));
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));

        parsingProcessor.process(claimed(null, null, 1));

        verify(repository).waitForParse(eq(IMPORT_ID), eq(CLAIM), eq(Duration.ofMinutes(1)), eq(4), anyString());
        verify(parseRequester, never()).request(any(Long.class));
        verify(repository, never()).completeClaim(any(), any(), any(), any(), any());
    }

    @Test
    void parsedPayloadAfterARequestIsStoredWithTheParsedOutcome() throws Exception {
        enableParsing(new MatchParseState("2026-12-04T10:00:00Z", 2, null));
        OpenDotaRawMatchResponse parsed = rawMatch(null, null);
        ((com.fasterxml.jackson.databind.node.ObjectNode) parsed.rawPayload()).put("version", 22);
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(parsed));
        when(repository.completeClaim(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        parsingProcessor.process(claimed(null, null, 1));

        JsonNode parse = storedMetadata().path("parse");
        assertThat(parse.path("outcome").asText()).isEqualTo("parsed");
        assertThat(parse.path("requestedAt").asText()).isEqualTo("2026-12-04T10:00:00Z");
        assertThat(parse.path("checks").asInt()).isEqualTo(2);
        assertThat(storedMetadata().path("payloadVersion").asInt()).isEqualTo(22);
    }

    @Test
    void lastCheckStoresTheBasicDataAndLabelsTheWaitATimeout() throws Exception {
        enableParsing(new MatchParseState("2026-12-04T10:00:00Z", 10, null));
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        parsingProcessor.process(claimed(null, null, 1));

        assertThat(storedMetadata().path("parse").path("outcome").asText()).isEqualTo("timeout");
        verify(repository, never()).waitForParse(any(), any(), any(), any(Integer.class), anyString());
    }

    @Test
    void refusedParseRequestStoresTheBasicDataRightAway() throws Exception {
        FetchedMatchPayload fetched = fetched(rawMatch(null, null));
        enableParsing(MatchParseState.none());
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched);
        when(parseRequester.worthRequesting(fetched)).thenReturn(true);
        doThrow(new OpenDotaClientException(OpenDotaErrorCode.RATE_LIMITED, "OpenDota rate limit exceeded."))
                .when(parseRequester)
                .request(Long.parseLong(DOTA_MATCH_ID));
        when(repository.completeClaim(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        parsingProcessor.process(claimed(null, null, 1));

        assertThat(storedMetadata().path("parse").path("outcome").asText()).isEqualTo("request_failed");
        verify(repository, never()).waitForParse(any(), any(), any(), any(Integer.class), anyString());
    }

    @Test
    void gameNotWorthAParseIsStoredWithoutParseMetadata() throws Exception {
        enableParsing(MatchParseState.none());
        when(payloadSource.fetch(Long.parseLong(DOTA_MATCH_ID))).thenReturn(fetched(rawMatch(null, null)));
        when(repository.completeClaim(any(), any(), any(), any(), any()))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null, null)));

        parsingProcessor.process(claimed(null, null, 1));

        assertThat(storedMetadata().has("parse")).isFalse();
        verify(parseRequester, never()).request(any(Long.class));
    }

    private void enableParsing(MatchParseState state) {
        when(parseRequester.enabled()).thenReturn(true);
        when(parseRequester.maxChecks()).thenReturn(10);
        when(parseRequester.checkInterval()).thenReturn(Duration.ofMinutes(1));
        when(repository.parseState(IMPORT_ID)).thenReturn(state);
    }

    private JsonNode storedMetadata() throws Exception {
        ArgumentCaptor<String> metadata = ArgumentCaptor.forClass(String.class);
        verify(repository).completeClaim(eq(IMPORT_ID), eq(CLAIM), any(), any(), metadata.capture());
        return objectMapper.readTree(metadata.getValue());
    }

    private static FetchedMatchPayload fetched(OpenDotaRawMatchResponse match) {
        return new FetchedMatchPayload(match, PayloadProvenance.live(match));
    }

    private static ClaimedMatchImport claimed(UUID matchId, UUID gameId, int attempt) {
        return new ClaimedMatchImport(matchImport(MatchImportStatus.PROCESSING, matchId, gameId), CLAIM, attempt);
    }

    private static MatchImport matchImport(MatchImportStatus status, UUID matchId, UUID gameId) {
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T00:00:00Z");
        return new MatchImport(IMPORT_ID, matchId, gameId, DOTA_MATCH_ID, status, null, null, null, now, null, now, now);
    }

    private OpenDotaRawMatchResponse rawMatch(Long radiantTeamId, Long direTeamId) throws Exception {
        JsonNode rawPayload = objectMapper.readTree("""
                {
                  "match_id": 7894561230,
                  "duration": 1900,
                  "radiant_win": true,
                  "players": [
                    {
                      "account_id": 39734273,
                      "player_slot": 0,
                      "hero_id": 1,
                      "kills": 8,
                      "deaths": 2,
                      "assists": 12
                    }
                  ]
                }
                """);
        OpenDotaRawPlayerResponse player = objectMapper.treeToValue(
                        rawPayload.path("players").get(0),
                        OpenDotaRawPlayerResponse.class)
                .withRawPayload(rawPayload.path("players").get(0));

        return new OpenDotaRawMatchResponse(
                7894561230L,
                1900,
                null,
                true,
                null,
                null,
                null,
                null,
                radiantTeamId,
                direTeamId,
                List.of(player),
                rawPayload);
    }
}

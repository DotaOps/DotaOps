package si.um.feri.dotaops.backend.opendota.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.RateLimitExceededException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;
import si.um.feri.dotaops.backend.opendota.domain.MatchImport;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportEvent;
import si.um.feri.dotaops.backend.opendota.domain.MatchImportStatus;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;
import si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository;
import si.um.feri.dotaops.backend.opendota.web.CreateMatchImportRequest;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Queueing, retry permissions and read scope. Fetching and storing is covered by {@link MatchImportProcessorTest}. */
class MatchImportServiceTest {

    private static final UUID IMPORT_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID REQUESTED_BY = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String DOTA_MATCH_ID = "7894561230";

    private final MatchImportRepository matchImportRepository = mock(MatchImportRepository.class);
    private final CurrentUserProvider currentUserProvider = mock(CurrentUserProvider.class);
    private final RequestRateLimiter requestRateLimiter = mock(RequestRateLimiter.class);
    private final MatchImportService service = new MatchImportService(
            matchImportRepository,
            currentUserProvider,
            requestRateLimiter);

    @BeforeEach
    void setUp() {
        when(matchImportRepository.findEvents(any())).thenReturn(List.of());
    }

    @Test
    void importMatchQueuesANewImportWithoutFetchingInTheRequest() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ADMIN));
        when(matchImportRepository.findByDotaMatchId(DOTA_MATCH_ID)).thenReturn(Optional.empty());
        when(matchImportRepository.createQueued(DOTA_MATCH_ID, REQUESTED_BY))
                .thenReturn(matchImport(MatchImportStatus.QUEUED, null));
        when(matchImportRepository.findEvents(IMPORT_ID)).thenReturn(events(MatchImportStatus.QUEUED));

        var response = service.importMatch(new CreateMatchImportRequest(DOTA_MATCH_ID), "203.0.113.10");

        assertThat(response.status()).isEqualTo(MatchImportStatus.QUEUED);
        assertThat(response.events()).extracting(event -> event.eventType()).containsExactly(MatchImportStatus.QUEUED);
        verify(requestRateLimiter).checkMatchImport(REQUESTED_BY, "203.0.113.10");
        verify(matchImportRepository).createQueued(DOTA_MATCH_ID, REQUESTED_BY);
    }

    @Test
    void importMatchReturnsReadyQueuedAndProcessingImportsUnchanged() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ADMIN));

        for (MatchImportStatus status : List.of(MatchImportStatus.READY, MatchImportStatus.QUEUED, MatchImportStatus.PROCESSING)) {
            when(matchImportRepository.findByDotaMatchId(DOTA_MATCH_ID)).thenReturn(Optional.of(matchImport(status, null)));

            var response = service.importMatch(new CreateMatchImportRequest(DOTA_MATCH_ID), "203.0.113.10");

            assertThat(response.status()).isEqualTo(status);
        }

        verify(requestRateLimiter, never()).checkMatchImport(eq(REQUESTED_BY), anyString());
        verify(matchImportRepository, never()).createQueued(anyString(), any());
        verify(matchImportRepository, never()).requeue(any(), any(), anyString());
    }

    @Test
    void importMatchRequeuesAFailedImportInsteadOfCreatingADuplicate() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ADMIN));
        when(matchImportRepository.findByDotaMatchId(DOTA_MATCH_ID)).thenReturn(Optional.of(
                matchImport(MatchImportStatus.ERROR, OpenDotaErrorCode.RATE_LIMITED, "Rate limited.")));
        when(matchImportRepository.requeue(IMPORT_ID, REQUESTED_BY, "Match import requested again; queued."))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.QUEUED, null)));

        var response = service.importMatch(new CreateMatchImportRequest(DOTA_MATCH_ID), "203.0.113.10");

        assertThat(response.status()).isEqualTo(MatchImportStatus.QUEUED);
        assertThat(response.id()).isEqualTo(IMPORT_ID);
        verify(matchImportRepository, never()).createQueued(anyString(), any());
    }

    @Test
    void importMatchRejectsTooLargeMatchId() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ADMIN));

        assertThatThrownBy(() -> service.importMatch(
                new CreateMatchImportRequest("99999999999999999999"),
                "203.0.113.10"))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Dota match id is too large.");
    }

    @Test
    void importMatchRejectsOrganizerBeforeReadingImportState() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ORGANIZER));

        assertThatThrownBy(() -> service.importMatch(new CreateMatchImportRequest(DOTA_MATCH_ID), "203.0.113.10"))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Only admins can import matches.");

        verify(requestRateLimiter, never()).checkMatchImport(eq(REQUESTED_BY), anyString());
        verify(matchImportRepository, never()).findByDotaMatchId(DOTA_MATCH_ID);
    }

    @Test
    void importMatchRateLimitsBeforeCreatingTheImport() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ADMIN));
        when(matchImportRepository.findByDotaMatchId(DOTA_MATCH_ID)).thenReturn(Optional.empty());
        doThrow(new RateLimitExceededException("Too many match import requests for this user. Try again later."))
                .when(requestRateLimiter)
                .checkMatchImport(REQUESTED_BY, "203.0.113.10");

        assertThatThrownBy(() -> service.importMatch(
                new CreateMatchImportRequest(DOTA_MATCH_ID),
                "203.0.113.10"))
                .isInstanceOf(RateLimitExceededException.class)
                .hasMessage("Too many match import requests for this user. Try again later.");

        verify(matchImportRepository, never()).createQueued(anyString(), any());
    }

    @Test
    void organizerManagingTheLinkedTournamentCanRetryAFailedImport() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ORGANIZER));
        when(matchImportRepository.findById(IMPORT_ID)).thenReturn(Optional.of(
                matchImport(MatchImportStatus.ERROR, OpenDotaErrorCode.SIDE_RESOLUTION_FAILED, "Pick the sides.")));
        when(matchImportRepository.canRead(IMPORT_ID, REQUESTED_BY, true)).thenReturn(true);
        when(matchImportRepository.isManagedBy(IMPORT_ID, REQUESTED_BY)).thenReturn(true);
        when(matchImportRepository.requeue(IMPORT_ID, REQUESTED_BY, "Retry requested; queued."))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.QUEUED, null)));

        var response = service.retryImport(IMPORT_ID, "203.0.113.10");

        assertThat(response.status()).isEqualTo(MatchImportStatus.QUEUED);
        verify(requestRateLimiter).checkMatchImport(REQUESTED_BY, "203.0.113.10");
    }

    @Test
    void organizerWhoCanOnlyReadAnImportCannotRetryIt() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ORGANIZER));
        when(matchImportRepository.findById(IMPORT_ID)).thenReturn(Optional.of(matchImport(MatchImportStatus.ERROR, null)));
        when(matchImportRepository.canRead(IMPORT_ID, REQUESTED_BY, true)).thenReturn(true);
        when(matchImportRepository.isManagedBy(IMPORT_ID, REQUESTED_BY)).thenReturn(false);

        assertThatThrownBy(() -> service.retryImport(IMPORT_ID, "203.0.113.10"))
                .isInstanceOf(AccessDeniedException.class);
        verify(matchImportRepository, never()).requeue(any(), any(), anyString());
    }

    @Test
    void retryIsNotFoundForProfilesThatCannotReadTheImport() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.PLAYER));
        when(matchImportRepository.findById(IMPORT_ID)).thenReturn(Optional.of(matchImport(MatchImportStatus.ERROR, null)));
        when(matchImportRepository.canRead(IMPORT_ID, REQUESTED_BY, false)).thenReturn(false);

        assertThatThrownBy(() -> service.retryImport(IMPORT_ID, "203.0.113.10"))
                .isInstanceOf(ResourceNotFoundException.class);
        verify(matchImportRepository, never()).requeue(any(), any(), anyString());
    }

    @Test
    void retryOfAnImportThatIsAlreadyInTheQueueChangesNothing() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ADMIN));
        when(matchImportRepository.findById(IMPORT_ID)).thenReturn(Optional.of(matchImport(MatchImportStatus.PROCESSING, null)));

        var response = service.retryImport(IMPORT_ID, "203.0.113.10");

        assertThat(response.status()).isEqualTo(MatchImportStatus.PROCESSING);
        verify(matchImportRepository, never()).requeue(any(), any(), anyString());
        verify(requestRateLimiter, never()).checkMatchImport(any(), anyString());
    }

    @Test
    void importReadsAreHiddenFromProfilesWithoutObjectScope() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.PLAYER));
        when(matchImportRepository.findById(IMPORT_ID))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null)));
        when(matchImportRepository.findByDotaMatchId(DOTA_MATCH_ID))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null)));
        when(matchImportRepository.canRead(IMPORT_ID, REQUESTED_BY, false)).thenReturn(false);

        assertThatThrownBy(() -> service.getImport(IMPORT_ID)).isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getImportByDotaMatchId(DOTA_MATCH_ID))
                .isInstanceOf(ResourceNotFoundException.class);
        assertThatThrownBy(() -> service.getImportEvents(IMPORT_ID)).isInstanceOf(ResourceNotFoundException.class);
        verify(matchImportRepository, never()).findEvents(IMPORT_ID);
    }

    @Test
    void importReadsAreReturnedWhenRepositoryConfirmsObjectScope() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ORGANIZER));
        when(matchImportRepository.findById(IMPORT_ID))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null)));
        when(matchImportRepository.canRead(IMPORT_ID, REQUESTED_BY, true)).thenReturn(true);

        assertThat(service.getImport(IMPORT_ID).id()).isEqualTo(IMPORT_ID);
        assertThat(service.getImportEvents(IMPORT_ID)).isEmpty();
    }

    @Test
    void adminReadsImportsWithoutObjectScopeLookup() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ProfileRole.ADMIN));
        when(matchImportRepository.findById(IMPORT_ID))
                .thenReturn(Optional.of(matchImport(MatchImportStatus.READY, null)));

        assertThat(service.getImport(IMPORT_ID).id()).isEqualTo(IMPORT_ID);
        verify(matchImportRepository, never()).canRead(any(), any(), org.mockito.ArgumentMatchers.anyBoolean());
    }

    private static AuthenticatedActor actor(ProfileRole role) {
        return new AuthenticatedActor(
                UUID.fromString("33333333-3333-4333-8333-333333333333"),
                REQUESTED_BY,
                "organizer@example.com",
                null,
                role);
    }

    private static MatchImport matchImport(MatchImportStatus status, String errorMessage) {
        return matchImport(status, null, errorMessage);
    }

    private static MatchImport matchImport(
            MatchImportStatus status,
            OpenDotaErrorCode errorCode,
            String errorMessage
    ) {
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T00:00:00Z");

        return new MatchImport(
                IMPORT_ID,
                null,
                null,
                DOTA_MATCH_ID,
                status,
                REQUESTED_BY,
                errorCode,
                errorMessage,
                now,
                status == MatchImportStatus.PROCESSING ? null : now,
                now,
                now);
    }

    private static List<MatchImportEvent> events(MatchImportStatus... statuses) {
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T00:00:00Z");

        return java.util.stream.IntStream.range(0, statuses.length)
                .mapToObj(index -> new MatchImportEvent(
                        UUID.nameUUIDFromBytes(("event-" + index).getBytes(java.nio.charset.StandardCharsets.UTF_8)),
                        IMPORT_ID,
                        statuses[index],
                        statuses[index].databaseValue(),
                        statuses[index] == MatchImportStatus.ERROR ? OpenDotaErrorCode.RATE_LIMITED : null,
                        REQUESTED_BY,
                        now.plusSeconds(index)))
                .toList();
    }
}

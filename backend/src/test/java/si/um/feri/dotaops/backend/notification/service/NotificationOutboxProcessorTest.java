package si.um.feri.dotaops.backend.notification.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.config.properties.NotificationWorkerProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationStatus;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.ClaimedNotification;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationOutboxProcessorTest {

    private static final UUID NOTIFICATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID SECOND_NOTIFICATION_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID PROFILE_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID CLAIM = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID SECOND_CLAIM = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-05-29T12:00:00Z");

    private final NotificationOutboxRepository repository = mock(NotificationOutboxRepository.class);
    private final NotificationWorkerProperties properties = NotificationWorkerProperties.defaults();

    @Test
    void claimedInAppNotificationIsCompletedByItsClaim() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 0)));
        when(repository.completeClaim(NOTIFICATION_ID, CLAIM)).thenReturn(true);

        var response = processor(successfulProvider()).processQueued();

        assertThat(response.processedCount()).isEqualTo(1);
        assertThat(response.deliveredCount()).isEqualTo(1);
        assertThat(response.failedCount()).isZero();
        verify(repository).claimDue(properties.batchSize(), properties.lease());
        verify(repository).completeClaim(NOTIFICATION_ID, CLAIM);
    }

    @Test
    void transientFailureIsRetriedWithBackoff() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 1)));

        var response = processor(failingProvider()).processQueued();

        assertThat(response.failedCount()).isEqualTo(1);
        verify(repository).failClaim(
                eq(NOTIFICATION_ID),
                eq(CLAIM),
                eq("delivery unavailable"),
                eq(false),
                any(OffsetDateTime.class),
                eq(properties.maxAttempts()));
        verify(repository, never()).completeClaim(any(), any());
    }

    /** #156 step 5: a channel with no working provider never passes as delivered. */
    @Test
    void channelWithoutAProviderFailsForGood() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.EMAIL, 0)));

        var response = processor(new EmailNotificationDeliveryProvider()).processQueued();

        assertThat(response.deliveredCount()).isZero();
        verify(repository).failClaim(
                eq(NOTIFICATION_ID),
                eq(CLAIM),
                eq("Email delivery is not configured."),
                eq(true),
                any(OffsetDateTime.class),
                anyInt());
        verify(repository, never()).completeClaim(any(), any());
    }

    @Test
    void unregisteredChannelFailsForGood() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.DISCORD, 0)));

        processor(successfulProvider()).processQueued();

        verify(repository).failClaim(eq(NOTIFICATION_ID), eq(CLAIM), anyString(), eq(true),
                any(OffsetDateTime.class), anyInt());
    }

    @Test
    void failureForOneNotificationDoesNotStopTheBatch() {
        when(repository.claimDue(anyInt(), any(Duration.class))).thenReturn(List.of(
                claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 0),
                claim(SECOND_NOTIFICATION_ID, SECOND_CLAIM, NotificationChannel.IN_APP, 0)));
        when(repository.completeClaim(SECOND_NOTIFICATION_ID, SECOND_CLAIM)).thenReturn(true);

        var response = processor(providerFailingOnlyFirst()).processQueued();

        assertThat(response.processedCount()).isEqualTo(2);
        assertThat(response.deliveredCount()).isEqualTo(1);
        assertThat(response.failedCount()).isEqualTo(1);
        verify(repository).completeClaim(SECOND_NOTIFICATION_ID, SECOND_CLAIM);
    }

    @Test
    void aFailureThatCannotBeRecordedIsLeftToTheLease() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 0)));
        when(repository.failClaim(any(), any(), anyString(), anyBoolean(), any(), anyInt()))
                .thenThrow(new IllegalStateException("database unavailable"));

        var response = processor(failingProvider()).processQueued();

        assertThat(response.failedCount()).isEqualTo(1);
    }

    @Test
    void retryDelayDoublesUpToTheCap() {
        NotificationWorkerProperties settings = new NotificationWorkerProperties(
                true, null, null, null, null, Duration.ofMinutes(1), Duration.ofMinutes(5));

        assertThat(settings.retryDelay(1)).isEqualTo(Duration.ofMinutes(1));
        assertThat(settings.retryDelay(2)).isEqualTo(Duration.ofMinutes(2));
        assertThat(settings.retryDelay(3)).isEqualTo(Duration.ofMinutes(4));
        assertThat(settings.retryDelay(4)).isEqualTo(Duration.ofMinutes(5));
    }

    private NotificationOutboxProcessor processor(NotificationDeliveryProvider provider) {
        return new NotificationOutboxProcessor(repository, List.of(provider), properties);
    }

    private static NotificationDeliveryProvider successfulProvider() {
        return new NotificationDeliveryProvider() {
            @Override
            public NotificationChannel channel() {
                return NotificationChannel.IN_APP;
            }

            @Override
            public void deliver(NotificationOutbox notification) {
            }
        };
    }

    private static NotificationDeliveryProvider failingProvider() {
        return new NotificationDeliveryProvider() {
            @Override
            public NotificationChannel channel() {
                return NotificationChannel.IN_APP;
            }

            @Override
            public void deliver(NotificationOutbox notification) {
                throw new IllegalStateException("delivery unavailable");
            }
        };
    }

    private static NotificationDeliveryProvider providerFailingOnlyFirst() {
        return new NotificationDeliveryProvider() {
            @Override
            public NotificationChannel channel() {
                return NotificationChannel.IN_APP;
            }

            @Override
            public void deliver(NotificationOutbox notification) {
                if (NOTIFICATION_ID.equals(notification.id())) {
                    throw new IllegalStateException("delivery unavailable");
                }
            }
        };
    }

    private static ClaimedNotification claim(UUID id, UUID token, NotificationChannel channel, int attemptCount) {
        return new ClaimedNotification(new NotificationOutbox(
                id,
                PROFILE_ID,
                NotificationType.MATCH_SCHEDULED,
                channel,
                "Tekma razporejena",
                "Tvoja ekipa ima razporejeno tekmo.",
                Map.of("matchId", id.toString()),
                NotificationStatus.PROCESSING,
                attemptCount,
                null,
                NOW,
                null,
                null,
                NOW.minusMinutes(5),
                NOW), token);
    }
}

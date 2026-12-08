package si.um.feri.dotaops.backend.notification.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.config.properties.NotificationWorkerProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationStatus;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.ClaimedNotification;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository;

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

        var response = processor(failingWith(
                NotificationDeliveryException.retryable("The provider failed (HTTP 503).")))
                .processQueued();

        assertThat(response.failedCount()).isEqualTo(1);
        verify(repository).failClaim(
                NOTIFICATION_ID,
                CLAIM,
                "The provider failed (HTTP 503).",
                false,
                NOW.plus(properties.retryDelay(2)),
                properties.maxAttempts());
        verify(repository, never()).completeClaim(any(), any());
    }

    /** #176: a rate limit names its own wait; the row is not retried before it. */
    @Test
    void aProvidersOwnWaitIsKeptWhenItIsLongerThanTheBackoff() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 0)));

        processor(failingWith(NotificationDeliveryException.retryable("Rate limited.", Duration.ofMinutes(30))))
                .processQueued();

        verify(repository).failClaim(
                NOTIFICATION_ID, CLAIM, "Rate limited.", false, NOW.plusMinutes(30), properties.maxAttempts());
    }

    @Test
    void aProvidersShorterWaitDoesNotCutTheBackoff() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 0)));

        processor(failingWith(NotificationDeliveryException.retryable("Rate limited.", Duration.ofSeconds(2))))
                .processQueued();

        verify(repository).failClaim(
                NOTIFICATION_ID, CLAIM, "Rate limited.", false, NOW.plus(properties.retryDelay(1)),
                properties.maxAttempts());
    }

    /**
     * #176 redaction: only a message the providers wrote themselves is stored. Any other exception could quote an
     * address or a provider's answer, so it is recorded by its type.
     */
    @Test
    void anUnexpectedErrorIsRecordedWithoutItsMessage() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 0)));

        processor(failingWith(new IllegalStateException("550 no mailbox for captain@example.test")))
                .processQueued();

        verify(repository).failClaim(
                eq(NOTIFICATION_ID),
                eq(CLAIM),
                eq("Unexpected delivery error (IllegalStateException)."),
                eq(false),
                any(OffsetDateTime.class),
                eq(properties.maxAttempts()));
    }

    /**
     * #176: sending is a network call, so a batch can outlast its lease. The run stops before that and gives the rows
     * it did not reach back, instead of sending them while another worker may already own them.
     */
    @Test
    void aRunCloseToTheEndOfItsLeasePutsTheRestBack() {
        MovingClock clock = new MovingClock(NOW.toInstant());
        when(repository.claimDue(anyInt(), any(Duration.class))).thenReturn(List.of(
                claim(NOTIFICATION_ID, CLAIM, NotificationChannel.IN_APP, 0),
                claim(SECOND_NOTIFICATION_ID, SECOND_CLAIM, NotificationChannel.IN_APP, 0)));
        when(repository.completeClaim(NOTIFICATION_ID, CLAIM)).thenReturn(true);
        List<UUID> sent = new ArrayList<>();
        NotificationDeliveryProvider slow = provider(notification -> {
            sent.add(notification.id());
            clock.advance(properties.lease());
        });

        var response = new NotificationOutboxProcessor(repository, List.of(slow), properties, clock).processQueued();

        assertThat(sent).containsExactly(NOTIFICATION_ID);
        assertThat(response.processedCount()).isEqualTo(2);
        assertThat(response.deliveredCount()).isEqualTo(1);
        assertThat(response.failedCount()).isZero();
        assertThat(response.deferredCount()).isEqualTo(1);
        verify(repository).releaseClaim(SECOND_NOTIFICATION_ID, SECOND_CLAIM);
        verify(repository, never()).completeClaim(SECOND_NOTIFICATION_ID, SECOND_CLAIM);
        verify(repository, never()).failClaim(any(), any(), anyString(), anyBoolean(), any(), anyInt());
    }

    /** #156 step 5: a channel with no working provider never passes as delivered. */
    @Test
    void channelWithoutAProviderFailsForGood() {
        when(repository.claimDue(anyInt(), any(Duration.class)))
                .thenReturn(List.of(claim(NOTIFICATION_ID, CLAIM, NotificationChannel.EMAIL, 0)));

        NotificationChannelProperties channelsOff = NotificationChannelProperties.defaults();
        var response = processor(new EmailNotificationDeliveryProvider(
                channelsOff,
                mock(NotificationRecipientRepository.class),
                new NotificationMessageComposer(channelsOff),
                RestClient.builder())).processQueued();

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

        var response = processor(failingWith(new IllegalStateException("delivery unavailable"))).processQueued();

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
        return new NotificationOutboxProcessor(
                repository, List.of(provider), properties, Clock.fixed(NOW.toInstant(), ZoneOffset.UTC));
    }

    private static NotificationDeliveryProvider successfulProvider() {
        return provider(notification -> {
        });
    }

    private static NotificationDeliveryProvider failingWith(RuntimeException failure) {
        return provider(notification -> {
            throw failure;
        });
    }

    private static NotificationDeliveryProvider providerFailingOnlyFirst() {
        return provider(notification -> {
            if (NOTIFICATION_ID.equals(notification.id())) {
                throw new IllegalStateException("delivery unavailable");
            }
        });
    }

    private static NotificationDeliveryProvider provider(Consumer<NotificationOutbox> delivery) {
        return new NotificationDeliveryProvider() {
            @Override
            public NotificationChannel channel() {
                return NotificationChannel.IN_APP;
            }

            @Override
            public void deliver(NotificationOutbox notification) {
                delivery.accept(notification);
            }
        };
    }

    /** A clock the test moves, to stand in for a slow provider. */
    private static final class MovingClock extends Clock {

        private Instant now;

        private MovingClock(Instant start) {
            this.now = start;
        }

        private void advance(Duration duration) {
            now = now.plus(duration);
        }

        @Override
        public Instant instant() {
            return now;
        }

        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }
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

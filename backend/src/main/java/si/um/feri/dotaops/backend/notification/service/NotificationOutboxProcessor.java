package si.um.feri.dotaops.backend.notification.service;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import si.um.feri.dotaops.backend.common.observability.CorrelationContext;
import si.um.feri.dotaops.backend.config.properties.NotificationWorkerProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.repository.ClaimedNotification;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;
import si.um.feri.dotaops.backend.notification.web.NotificationOutboxProcessResponse;

/**
 * Delivers due outbox rows (#156). Each row is claimed first, and only the current claim may finish it, so two workers
 * never deliver the same row, and a worker that dies leaves its rows to be reclaimed when the lease ends.
 *
 * <p>Email and Discord deliveries are network calls (#176), so a batch can outlast its lease. A run therefore stops
 * sending once three quarters of the lease are gone and puts the rows it did not reach back in the queue, before
 * another worker could reclaim them and send them a second time.
 */
@Service
public class NotificationOutboxProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationOutboxProcessor.class);

    private final NotificationOutboxRepository notificationOutboxRepository;
    private final Map<NotificationChannel, NotificationDeliveryProvider> providers;
    private final NotificationWorkerProperties properties;
    private final Clock clock;

    @Autowired
    public NotificationOutboxProcessor(
            NotificationOutboxRepository notificationOutboxRepository,
            List<NotificationDeliveryProvider> providers,
            NotificationWorkerProperties properties
    ) {
        this(notificationOutboxRepository, providers, properties, Clock.systemUTC());
    }

    NotificationOutboxProcessor(
            NotificationOutboxRepository notificationOutboxRepository,
            List<NotificationDeliveryProvider> providers,
            NotificationWorkerProperties properties,
            Clock clock
    ) {
        this.notificationOutboxRepository = notificationOutboxRepository;
        this.properties = properties;
        this.clock = clock;
        this.providers = new EnumMap<>(NotificationChannel.class);
        for (NotificationDeliveryProvider provider : providers) {
            this.providers.put(provider.channel(), provider);
        }
    }

    public NotificationOutboxProcessResponse processQueued() {
        return processQueued(properties.batchSize());
    }

    public NotificationOutboxProcessResponse processQueued(int limit) {
        Instant stopSendingAt = clock.instant().plus(properties.lease().multipliedBy(3).dividedBy(4));
        List<ClaimedNotification> claims = notificationOutboxRepository.claimDue(
                Math.max(1, Math.min(limit, properties.batchSize())),
                properties.lease());

        int delivered = 0;
        int failed = 0;
        int deferred = 0;
        for (int index = 0; index < claims.size(); index++) {
            if (!clock.instant().isBefore(stopSendingAt)) {
                deferred = release(claims.subList(index, claims.size()));
                break;
            }
            ClaimedNotification claim = claims.get(index);
            // The worker's log lines and audit rows carry the id of the request that queued the row (#184).
            boolean sent = CorrelationContext.runWith(
                    claim.correlationId(),
                    Map.of("notificationId", claim.notification().id().toString()),
                    () -> deliver(claim));
            if (sent) {
                delivered++;
            } else {
                failed++;
            }
        }

        return new NotificationOutboxProcessResponse(claims.size(), delivered, failed, deferred);
    }

    private boolean deliver(ClaimedNotification claim) {
        NotificationOutbox notification = claim.notification();
        try {
            providerFor(notification).deliver(notification);
        } catch (RuntimeException exception) {
            recordFailure(claim, exception);
            return false;
        }

        if (!notificationOutboxRepository.completeClaim(notification.id(), claim.claimToken())) {
            LOGGER.warn("Notification {} was delivered after its claim expired; another worker owns it now.",
                    notification.id());
        }
        return true;
    }

    private int release(List<ClaimedNotification> unreached) {
        LOGGER.warn("The notification run is close to the end of its lease; {} claimed rows go back to the queue.",
                unreached.size());
        for (ClaimedNotification claim : unreached) {
            try {
                notificationOutboxRepository.releaseClaim(claim.notification().id(), claim.claimToken());
            } catch (RuntimeException exception) {
                // The lease runs out and another poll reclaims the row.
                LOGGER.warn("Notification {} could not be put back in the queue.", claim.notification().id(),
                        exception);
            }
        }
        return unreached.size();
    }

    private void recordFailure(ClaimedNotification claim, RuntimeException exception) {
        NotificationOutbox notification = claim.notification();
        NotificationDeliveryException delivery =
                exception instanceof NotificationDeliveryException known ? known : null;
        boolean permanent = delivery != null && delivery.permanent();
        int attemptsSoFar = notification.attemptCount() + 1;
        String error = safeError(exception);
        if (delivery == null) {
            LOGGER.warn("Notification {} delivery failed unexpectedly (attempt {}, will retry).", notification.id(),
                    attemptsSoFar, exception);
        } else {
            LOGGER.warn("Notification {} delivery failed (attempt {}, {}): {}", notification.id(), attemptsSoFar,
                    permanent ? "permanent" : "will retry", error);
        }
        try {
            notificationOutboxRepository.failClaim(
                    notification.id(),
                    claim.claimToken(),
                    error,
                    permanent,
                    OffsetDateTime.ofInstant(clock.instant(), ZoneOffset.UTC).plus(retryDelay(delivery, attemptsSoFar)),
                    properties.maxAttempts());
        } catch (RuntimeException repositoryException) {
            // The lease runs out and another poll retries the row.
            LOGGER.warn("Notification {} failure could not be recorded.", notification.id(), repositoryException);
        }
    }

    /** The backoff for this attempt, or the provider's own wait when that is longer (a rate limit). */
    private Duration retryDelay(NotificationDeliveryException delivery, int attemptsSoFar) {
        Duration backoff = properties.retryDelay(attemptsSoFar);
        Duration asked = delivery == null ? null : delivery.retryAfter();
        return asked != null && asked.compareTo(backoff) > 0 ? asked : backoff;
    }

    private NotificationDeliveryProvider providerFor(NotificationOutbox notification) {
        NotificationDeliveryProvider provider = providers.get(notification.channel());
        if (provider == null) {
            throw NotificationDeliveryException.notConfigured(notification.channel().databaseValue());
        }

        return provider;
    }

    /**
     * What goes into {@code last_error}: a delivery failure's own message, which the providers write themselves. Any
     * other exception is recorded by its type only, because its message may quote an address or a provider's answer.
     */
    private String safeError(RuntimeException exception) {
        if (exception instanceof NotificationDeliveryException) {
            return exception.getMessage();
        }

        return "Unexpected delivery error (" + exception.getClass().getSimpleName() + ").";
    }
}

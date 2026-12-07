package si.um.feri.dotaops.backend.notification.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import si.um.feri.dotaops.backend.config.properties.NotificationWorkerProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.repository.ClaimedNotification;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;
import si.um.feri.dotaops.backend.notification.web.NotificationOutboxProcessResponse;

/**
 * Delivers due outbox rows (#156). Each row is claimed first, and only the current claim may finish it, so two workers
 * never deliver the same row, and a worker that dies leaves its rows to be reclaimed when the lease ends.
 */
@Service
public class NotificationOutboxProcessor {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationOutboxProcessor.class);

    private final NotificationOutboxRepository notificationOutboxRepository;
    private final Map<NotificationChannel, NotificationDeliveryProvider> providers;
    private final NotificationWorkerProperties properties;

    public NotificationOutboxProcessor(
            NotificationOutboxRepository notificationOutboxRepository,
            List<NotificationDeliveryProvider> providers,
            NotificationWorkerProperties properties
    ) {
        this.notificationOutboxRepository = notificationOutboxRepository;
        this.properties = properties;
        this.providers = new EnumMap<>(NotificationChannel.class);
        for (NotificationDeliveryProvider provider : providers) {
            this.providers.put(provider.channel(), provider);
        }
    }

    public NotificationOutboxProcessResponse processQueued() {
        return processQueued(properties.batchSize());
    }

    public NotificationOutboxProcessResponse processQueued(int limit) {
        List<ClaimedNotification> claims = notificationOutboxRepository.claimDue(
                Math.max(1, Math.min(limit, properties.batchSize())),
                properties.lease());

        int delivered = 0;
        int failed = 0;
        for (ClaimedNotification claim : claims) {
            if (deliver(claim)) {
                delivered++;
            } else {
                failed++;
            }
        }

        return new NotificationOutboxProcessResponse(claims.size(), delivered, failed);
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

    private void recordFailure(ClaimedNotification claim, RuntimeException exception) {
        NotificationOutbox notification = claim.notification();
        boolean permanent = exception instanceof NotificationDeliveryException delivery && delivery.permanent();
        int attemptsSoFar = notification.attemptCount() + 1;
        LOGGER.warn("Notification {} delivery failed (attempt {}, {}): {}", notification.id(), attemptsSoFar,
                permanent ? "permanent" : "will retry", safeError(exception));
        try {
            notificationOutboxRepository.failClaim(
                    notification.id(),
                    claim.claimToken(),
                    safeError(exception),
                    permanent,
                    now().plus(properties.retryDelay(attemptsSoFar)),
                    properties.maxAttempts());
        } catch (RuntimeException repositoryException) {
            // The lease runs out and another poll retries the row.
            LOGGER.warn("Notification {} failure could not be recorded.", notification.id(), repositoryException);
        }
    }

    private NotificationDeliveryProvider providerFor(NotificationOutbox notification) {
        NotificationDeliveryProvider provider = providers.get(notification.channel());
        if (provider == null) {
            throw NotificationDeliveryException.notConfigured(notification.channel().databaseValue());
        }

        return provider;
    }

    private String safeError(RuntimeException exception) {
        String message = exception.getMessage();
        if (message == null || message.isBlank()) {
            return exception.getClass().getSimpleName();
        }

        return message;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}

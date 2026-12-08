package si.um.feri.dotaops.backend.notification.repository;

import java.util.UUID;

import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;

/**
 * An outbox row claimed by one worker; finishing it requires {@code claimToken}. {@code correlationId} is the request
 * id of the request whose change queued the row, or null (#184).
 */
public record ClaimedNotification(NotificationOutbox notification, UUID claimToken, String correlationId) {

    public ClaimedNotification(NotificationOutbox notification, UUID claimToken) {
        this(notification, claimToken, null);
    }
}

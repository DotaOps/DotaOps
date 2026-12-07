package si.um.feri.dotaops.backend.notification.repository;

import java.util.UUID;

import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;

/** An outbox row claimed by one worker; finishing it requires {@code claimToken}. */
public record ClaimedNotification(NotificationOutbox notification, UUID claimToken) {
}

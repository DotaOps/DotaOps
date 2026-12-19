package si.um.feri.dotaops.backend.notification.service;

import java.util.Optional;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;

/**
 * Writes outbox rows in the transaction of the change they report (#156): the change and its notification commit or
 * roll back together. Calling it outside a transaction is a programming error.
 */
@Service
public class NotificationOutboxWriter {

    private final NotificationOutboxRepository notificationOutboxRepository;

    public NotificationOutboxWriter(NotificationOutboxRepository notificationOutboxRepository) {
        this.notificationOutboxRepository = notificationOutboxRepository;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void markApplicationRead(UUID organizerId, String eventKey) {
        notificationOutboxRepository.markApplicationRead(organizerId, eventKey);
    }

    /** Returns the new row, or empty when a row with the same event key already exists for that recipient. */
    @Transactional(propagation = Propagation.MANDATORY)
    public Optional<NotificationOutbox> enqueue(CreateNotificationCommand command) {
        return notificationOutboxRepository.create(command);
    }
}

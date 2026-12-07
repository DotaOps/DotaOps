package si.um.feri.dotaops.backend.notification.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import si.um.feri.dotaops.backend.common.audit.AuditContext;

/**
 * Background poller for the notification outbox (#156). Safe in several backend instances at once: claims use
 * {@code FOR UPDATE SKIP LOCKED} and a lease, see
 * {@link si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository#claimDue}.
 */
@Component
@ConditionalOnProperty(prefix = "dotaops.notifications.worker", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class NotificationOutboxWorker {

    private final NotificationOutboxProcessor processor;

    public NotificationOutboxWorker(NotificationOutboxProcessor processor) {
        this.processor = processor;
    }

    @Scheduled(
            fixedDelayString = "${dotaops.notifications.worker.poll-interval:10s}",
            initialDelayString = "${dotaops.notifications.worker.poll-interval:10s}")
    public void poll() {
        AuditContext.runAsSystemTask("notification-outbox-worker", processor::processQueued);
    }
}

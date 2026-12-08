package si.um.feri.dotaops.backend.notification.web;

import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.api.ApiResponse;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxProcessor;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxService;

@RestController
@RequestMapping("/api/admin/notifications")
public class AdminNotificationOutboxController {

    private final NotificationOutboxProcessor notificationOutboxProcessor;
    private final NotificationOutboxService notificationOutboxService;
    private final CurrentUserProvider currentUserProvider;

    public AdminNotificationOutboxController(
            NotificationOutboxProcessor notificationOutboxProcessor,
            NotificationOutboxService notificationOutboxService,
            CurrentUserProvider currentUserProvider
    ) {
        this.notificationOutboxProcessor = notificationOutboxProcessor;
        this.notificationOutboxService = notificationOutboxService;
        this.currentUserProvider = currentUserProvider;
    }

    @PostMapping("/outbox/process")
    ApiResponse<NotificationOutboxProcessResponse> processQueuedNotifications() {
        return ApiResponse.of(notificationOutboxProcessor.processQueued());
    }

    /**
     * Queues a test notification for the admin who calls it, on every channel that reaches them (#176). The worker
     * sends it like any other; the answer names the channels, so a missing one shows a channel that is off or an
     * account that is not linked.
     */
    @PostMapping("/test")
    ApiResponse<NotificationTestResponse> sendTestNotification() {
        return ApiResponse.of(new NotificationTestResponse(
                notificationOutboxService.createTestNotification(currentUserProvider.requireProfileId())));
    }
}

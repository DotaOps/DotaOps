package si.um.feri.dotaops.backend.notification.web;

import java.util.List;
import java.util.UUID;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;

import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.common.api.ApiResponse;
import si.um.feri.dotaops.backend.notification.service.NotificationService;

/**
 * The signed-in user's own in-app notifications. Every route reads or changes only rows whose recipient is the
 * caller's profile; another user's notification is 404.
 */
@Validated
@RestController
@RequestMapping("/api/me/notifications")
public class NotificationController {

    private final NotificationService notificationService;

    public NotificationController(NotificationService notificationService) {
        this.notificationService = notificationService;
    }

    @GetMapping
    ApiResponse<List<NotificationResponse>> listMyNotifications(
            @RequestParam(name = "limit", required = false) Integer limit
    ) {
        return ApiResponse.of(notificationService.listCurrentUserNotifications(limit));
    }

    /** The inbox: one page, newest first, and the unread count (36. Implementiraj Notification Inbox). */
    @GetMapping("/inbox")
    ApiResponse<NotificationInboxResponse> inbox(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "" + NotificationService.DEFAULT_INBOX_SIZE)
            @Min(1) @Max(NotificationService.MAX_INBOX_SIZE) int size
    ) {
        return ApiResponse.of(notificationService.inbox(page, size));
    }

    @GetMapping("/unread-count")
    ApiResponse<NotificationUnreadCountResponse> unreadCount() {
        return ApiResponse.of(notificationService.unreadCount());
    }

    @PostMapping("/{notificationId}/read")
    ApiResponse<NotificationResponse> markRead(@PathVariable UUID notificationId) {
        return ApiResponse.of(notificationService.markRead(notificationId));
    }

    @PostMapping("/read-all")
    ApiResponse<NotificationsReadResponse> markAllRead() {
        return ApiResponse.of(notificationService.markAllRead());
    }
}

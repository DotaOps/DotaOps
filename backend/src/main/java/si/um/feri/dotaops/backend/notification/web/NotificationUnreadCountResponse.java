package si.um.feri.dotaops.backend.notification.web;

/** {@code GET /api/me/notifications/unread-count}: the signed-in user's unread in-app notifications, for the header. */
public record NotificationUnreadCountResponse(long unreadCount) {
}

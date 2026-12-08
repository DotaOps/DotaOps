package si.um.feri.dotaops.backend.notification.web;

import java.util.List;

import si.um.feri.dotaops.backend.common.pagination.PageMeta;

/**
 * {@code GET /api/me/notifications/inbox}: one page of the signed-in user's in-app notifications, newest first, and
 * how many of all of them are unread (36. Implementiraj Notification Inbox in admin diagnostiko).
 */
public record NotificationInboxResponse(
        List<NotificationInboxItem> items,
        PageMeta page,
        long unreadCount
) {
}

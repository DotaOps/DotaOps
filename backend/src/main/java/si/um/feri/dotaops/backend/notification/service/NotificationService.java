package si.um.feri.dotaops.backend.notification.service;

import java.util.List;
import java.util.UUID;

import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.common.pagination.PageMeta;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository;
import si.um.feri.dotaops.backend.notification.repository.NotificationOutboxRepository.InAppCounts;
import si.um.feri.dotaops.backend.notification.web.NotificationInboxItem;
import si.um.feri.dotaops.backend.notification.web.NotificationInboxResponse;
import si.um.feri.dotaops.backend.notification.web.NotificationResponse;
import si.um.feri.dotaops.backend.notification.web.NotificationUnreadCountResponse;
import si.um.feri.dotaops.backend.notification.web.NotificationsReadResponse;

@Service
public class NotificationService {

    private static final int DEFAULT_LIMIT = 50;
    private static final int MAX_LIMIT = 100;
    public static final int DEFAULT_INBOX_SIZE = 20;
    public static final int MAX_INBOX_SIZE = 50;

    private final NotificationOutboxRepository notificationOutboxRepository;
    private final CurrentUserProvider currentUserProvider;

    public NotificationService(
            NotificationOutboxRepository notificationOutboxRepository,
            CurrentUserProvider currentUserProvider
    ) {
        this.notificationOutboxRepository = notificationOutboxRepository;
        this.currentUserProvider = currentUserProvider;
    }

    @Transactional(readOnly = true)
    public List<NotificationResponse> listCurrentUserNotifications(Integer limit) {
        UUID profileId = currentUserProvider.requireProfileId();
        return notificationOutboxRepository.findInAppByRecipientProfileId(profileId, safeLimit(limit))
                .stream()
                .map(NotificationResponse::from)
                .toList();
    }

    /**
     * One page of the signed-in user's in-app notifications, newest first, with the unread count over all of them.
     * The count and the page are read in one snapshot, so they agree. A page past the end is empty.
     */
    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public NotificationInboxResponse inbox(int page, int size) {
        UUID profileId = currentUserProvider.requireProfileId();
        int safeSize = Math.max(1, Math.min(size, MAX_INBOX_SIZE));
        int safePage = Math.max(0, page);
        InAppCounts counts = notificationOutboxRepository.countInApp(profileId);
        long offset = (long) safePage * safeSize;

        List<NotificationInboxItem> items = offset >= counts.total()
                ? List.of()
                : notificationOutboxRepository.findInAppPage(profileId, (int) offset, safeSize).stream()
                        .map(NotificationInboxItem::from)
                        .toList();
        int totalPages = (int) ((counts.total() + safeSize - 1) / safeSize);

        return new NotificationInboxResponse(
                items,
                new PageMeta(safePage, safeSize, counts.total(), totalPages, offset + safeSize < counts.total(), safePage > 0),
                counts.unread());
    }

    /** The signed-in user's unread in-app notifications (the header's badge). */
    @Transactional(readOnly = true)
    public NotificationUnreadCountResponse unreadCount() {
        UUID profileId = currentUserProvider.requireProfileId();
        return new NotificationUnreadCountResponse(notificationOutboxRepository.countInApp(profileId).unread());
    }

    @Transactional
    public NotificationResponse markRead(UUID notificationId) {
        UUID profileId = currentUserProvider.requireProfileId();
        return notificationOutboxRepository.markRead(notificationId, profileId)
                .map(NotificationResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Notification", "id", notificationId));
    }

    @Transactional
    public NotificationsReadResponse markAllRead() {
        UUID profileId = currentUserProvider.requireProfileId();
        return new NotificationsReadResponse(notificationOutboxRepository.markAllRead(profileId));
    }

    private int safeLimit(Integer limit) {
        if (limit == null) {
            return DEFAULT_LIMIT;
        }

        return Math.max(1, Math.min(limit, MAX_LIMIT));
    }
}

package si.um.feri.dotaops.backend.notification.web;

import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;

/**
 * One notification in the inbox. The recipient sees the title, the message and the read marker, and the target the
 * notification links to; the outbox payload, channel and delivery fields stay with the admin
 * (docs/reference/security-and-role-model.md §11.2).
 */
public record NotificationInboxItem(
        UUID id,
        NotificationType type,
        String title,
        String message,
        OffsetDateTime readAt,
        OffsetDateTime createdAt,
        Target target
) {

    /**
     * What the notification is about, read from the payload: the tournament and, for a scheduled match, the match.
     * Each field is {@code null} when the payload has no valid value for it.
     */
    @Schema(name = "NotificationInboxTarget")
    public record Target(UUID tournamentId, String tournamentSlug, UUID matchId) {
    }

    public static NotificationInboxItem from(NotificationOutbox notification) {
        Map<String, Object> payload = notification.payload();
        return new NotificationInboxItem(
                notification.id(),
                notification.type(),
                notification.title(),
                notification.message(),
                notification.readAt(),
                notification.createdAt(),
                new Target(uuid(payload.get("tournamentId")), slug(payload.get("tournamentSlug")),
                        uuid(payload.get("matchId"))));
    }

    private static UUID uuid(Object value) {
        if (!(value instanceof String text)) {
            return null;
        }
        try {
            return UUID.fromString(text);
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    /** Only a slug the tournament table would accept, so the link cannot carry anything else. */
    private static String slug(Object value) {
        return value instanceof String text && text.matches("[a-z0-9]+(?:-[a-z0-9]+)*") ? text : null;
    }
}

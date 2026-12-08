package si.um.feri.dotaops.backend.notification.web;

import java.util.List;

import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;

/**
 * @param channels the channels a test notification was queued for: always {@code in_app}, and {@code email} or
 *                 {@code discord} when that channel is on and reaches the caller
 */
public record NotificationTestResponse(List<NotificationChannel> channels) {
}

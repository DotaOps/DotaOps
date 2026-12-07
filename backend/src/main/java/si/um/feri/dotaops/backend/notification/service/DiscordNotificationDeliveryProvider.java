package si.um.feri.dotaops.backend.notification.service;

import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;

/** No discord transport exists yet (#176). A row on this channel fails for good instead of passing as delivered. */
@Component
public class DiscordNotificationDeliveryProvider implements NotificationDeliveryProvider {

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.DISCORD;
    }

    @Override
    public void deliver(NotificationOutbox notification) {
        throw NotificationDeliveryException.notConfigured("Discord");
    }
}

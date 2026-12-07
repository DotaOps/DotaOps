package si.um.feri.dotaops.backend.notification.service;

/**
 * A delivery attempt failed. {@code permanent} failures (no provider configured, a rejected recipient) end the row in
 * 'failed' at once; transient ones (a timeout, a 5xx) are retried with backoff up to the attempt limit.
 */
public class NotificationDeliveryException extends RuntimeException {

    private final boolean permanent;

    public NotificationDeliveryException(String message, boolean permanent) {
        super(message);
        this.permanent = permanent;
    }

    public static NotificationDeliveryException notConfigured(String channel) {
        return new NotificationDeliveryException(channel + " delivery is not configured.", true);
    }

    public boolean permanent() {
        return permanent;
    }
}

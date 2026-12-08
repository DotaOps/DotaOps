package si.um.feri.dotaops.backend.notification.service;

import java.time.Duration;

/**
 * A delivery attempt failed. {@code permanent} failures (no provider configured, a rejected recipient) end the row in
 * 'failed' at once; transient ones (a timeout, a 5xx, a rate limit) are retried with backoff up to the attempt limit,
 * and not before {@code retryAfter} when the provider named a wait.
 *
 * <p>The message is stored in {@code notification_outbox.last_error} and logged, so it is always text written here:
 * never a recipient's address, a key or token, or the provider's own answer.
 */
public class NotificationDeliveryException extends RuntimeException {

    private final boolean permanent;
    private final transient Duration retryAfter;

    public NotificationDeliveryException(String message, boolean permanent) {
        this(message, permanent, null);
    }

    private NotificationDeliveryException(String message, boolean permanent, Duration retryAfter) {
        super(message);
        this.permanent = permanent;
        this.retryAfter = retryAfter;
    }

    public static NotificationDeliveryException notConfigured(String channel) {
        return new NotificationDeliveryException(channel + " delivery is not configured.", true);
    }

    public static NotificationDeliveryException permanent(String message) {
        return new NotificationDeliveryException(message, true);
    }

    public static NotificationDeliveryException retryable(String message) {
        return new NotificationDeliveryException(message, false);
    }

    /** A transient failure whose retry must wait at least {@code retryAfter} (a provider's rate limit). */
    public static NotificationDeliveryException retryable(String message, Duration retryAfter) {
        boolean usable = retryAfter != null && !retryAfter.isNegative() && !retryAfter.isZero();
        return new NotificationDeliveryException(message, false, usable ? retryAfter : null);
    }

    public boolean permanent() {
        return permanent;
    }

    /** The wait the provider asked for, or {@code null} when it named none. */
    public Duration retryAfter() {
        return retryAfter;
    }
}

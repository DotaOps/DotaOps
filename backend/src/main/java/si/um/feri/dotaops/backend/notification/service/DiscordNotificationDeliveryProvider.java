package si.um.feri.dotaops.backend.notification.service;

import java.nio.ByteBuffer;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository;
import si.um.feri.dotaops.backend.notification.service.DiscordApiClient.Answer;
import si.um.feri.dotaops.backend.notification.service.DiscordApiClient.DiscordUnreachableException;
import si.um.feri.dotaops.backend.notification.service.NotificationMessageComposer.DiscordMessage;

/**
 * Sends a Discord row as a direct message from the DotaOps bot to the recipient's linked account (#176): one row, one
 * message, one person. Nothing is posted to a shared channel.
 *
 * <p>The notification id is the message's {@code nonce} with {@code enforce_nonce}: a retry within Discord's nonce
 * window (a few minutes) returns the first message instead of posting a second. {@code allowed_mentions} is empty, so
 * a team named {@code @everyone} pings nobody.
 */
@Component
public class DiscordNotificationDeliveryProvider implements NotificationDeliveryProvider {

    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordNotificationDeliveryProvider.class);

    /** Discord: the recipient closed direct messages from server members, or blocked the bot. */
    private static final int CANNOT_MESSAGE_USER = 50007;
    /** Discord: the bot and the recipient share no server. */
    private static final int NO_MUTUAL_GUILDS = 50278;
    private static final int UNKNOWN_USER = 10013;
    /** Discord: the bot is opening direct messages too fast. */
    private static final int OPENING_DMS_TOO_FAST = 40003;
    private static final int EMBED_COLOR = 0xC23C2A;

    private final NotificationChannelProperties.Discord settings;
    private final NotificationRecipientRepository recipients;
    private final NotificationMessageComposer composer;
    private final DiscordApiClient discord;

    public DiscordNotificationDeliveryProvider(
            NotificationChannelProperties properties,
            NotificationRecipientRepository recipients,
            NotificationMessageComposer composer,
            DiscordApiClient discord
    ) {
        this.settings = properties.discord();
        this.recipients = recipients;
        this.composer = composer;
        this.discord = discord;
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.DISCORD;
    }

    @Override
    public void deliver(NotificationOutbox notification) {
        if (!settings.deliveryReady()) {
            throw NotificationDeliveryException.notConfigured("Discord");
        }
        String userId = recipients.findContact(notification.recipientProfileId()).discordUserId();
        if (!DiscordApiClient.isSnowflake(userId)) {
            throw NotificationDeliveryException.permanent("The recipient has no linked Discord account.");
        }

        try {
            Answer channel = discord.openDirectMessage(userId);
            if (!channel.ok()) {
                throw failure(channel);
            }
            String channelId = channel.text("id");
            if (!DiscordApiClient.isSnowflake(channelId)) {
                throw NotificationDeliveryException.retryable("Discord's answer could not be read.");
            }

            Answer sent = discord.createMessage(channelId, message(notification));
            if (!sent.ok()) {
                throw failure(sent);
            }
        } catch (DiscordUnreachableException exception) {
            throw NotificationDeliveryException.retryable(exception.getMessage());
        }
        LOGGER.info("Notification {} was sent as a Discord direct message.", notification.id());
    }

    private Map<String, Object> message(NotificationOutbox notification) {
        DiscordMessage content = composer.discord(notification);
        Map<String, Object> embed = new LinkedHashMap<>();
        embed.put("title", content.title());
        embed.put("description", content.description());
        embed.put("url", content.url());
        embed.put("color", EMBED_COLOR);

        Map<String, Object> message = new LinkedHashMap<>();
        message.put("embeds", List.of(embed));
        message.put("allowed_mentions", Map.of("parse", List.of()));
        message.put("nonce", nonce(notification.id()));
        message.put("enforce_nonce", true);
        return message;
    }

    /** The notification id in 22 characters; Discord allows a nonce 25. */
    static String nonce(UUID notificationId) {
        ByteBuffer bytes = ByteBuffer.allocate(16)
                .putLong(notificationId.getMostSignificantBits())
                .putLong(notificationId.getLeastSignificantBits());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.array());
    }

    /**
     * Rate limits and 5xx are retried, a rate limit not before Discord's {@code retry_after}. A rejected bot token
     * is retried too: it fails every row alike, and the retries give time to fix it. A recipient the bot cannot
     * message (closed direct messages, no shared server, an unknown account) ends the row, as does any other 4xx.
     */
    private NotificationDeliveryException failure(Answer answer) {
        int status = answer.status();
        int code = answer.code();
        if (status == 429) {
            return NotificationDeliveryException.retryable("Discord is rate limiting the bot.", answer.retryAfter());
        }
        if (code == OPENING_DMS_TOO_FAST) {
            return NotificationDeliveryException.retryable(
                    "Discord is limiting how fast the bot opens direct messages.", answer.retryAfter());
        }
        if (status >= 500) {
            return NotificationDeliveryException.retryable("Discord failed (HTTP %d).".formatted(status));
        }
        if (status == 401) {
            return NotificationDeliveryException.retryable("Discord rejected the bot token.");
        }
        return switch (code) {
            case CANNOT_MESSAGE_USER -> NotificationDeliveryException.permanent(
                    "The recipient does not accept direct messages from the bot.");
            case NO_MUTUAL_GUILDS -> NotificationDeliveryException.permanent(
                    "The recipient shares no Discord server with the bot.");
            case UNKNOWN_USER -> NotificationDeliveryException.permanent(
                    "Discord does not know the linked account.");
            default -> NotificationDeliveryException.permanent(
                    "Discord rejected the message (HTTP %d, code %d).".formatted(status, code));
        };
    }
}

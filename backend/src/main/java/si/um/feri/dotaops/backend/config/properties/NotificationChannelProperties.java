package si.um.feri.dotaops.backend.config.properties;

import java.time.Duration;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.util.StringUtils;

/**
 * Settings of the email and Discord notification channels (37. Implementiraj email in Discord notification
 * providerja). Every secret comes from the environment; a channel that is off or incomplete delivers nothing.
 *
 * @param frontendBaseUrl the site the links in a message lead to
 * @param email           email through Resend's HTTP API
 * @param discord         direct messages from the DotaOps bot, and the OAuth client users link their account with
 */
@ConfigurationProperties(prefix = "dotaops.notifications")
public record NotificationChannelProperties(
        String frontendBaseUrl,
        Email email,
        Discord discord
) {

    private static final Duration DEFAULT_CONNECT_TIMEOUT = Duration.ofSeconds(2);
    private static final Duration DEFAULT_READ_TIMEOUT = Duration.ofSeconds(5);

    public NotificationChannelProperties {
        frontendBaseUrl = withoutTrailingSlash(text(frontendBaseUrl, "http://localhost:3000"));
        email = email == null ? new Email(null, null, null, null, null, null) : email;
        discord = discord == null
                ? new Discord(null, null, null, null, null, null, null, null, null, null, null)
                : discord;
    }

    public static NotificationChannelProperties defaults() {
        return new NotificationChannelProperties(null, null, null);
    }

    /**
     * @param enabled        the switch of the channel
     * @param apiKey         a sending-only Resend key
     * @param from           the sender, for example {@code DotaOps <onboarding@resend.dev>}
     * @param apiBaseUrl     Resend's API; tests point it at a fake
     * @param connectTimeout connect timeout of one request
     * @param readTimeout    read timeout of one request
     */
    public record Email(
            Boolean enabled,
            String apiKey,
            String from,
            String apiBaseUrl,
            Duration connectTimeout,
            Duration readTimeout
    ) {

        public Email {
            enabled = Boolean.TRUE.equals(enabled);
            apiKey = text(apiKey, null);
            from = text(from, null);
            apiBaseUrl = withoutTrailingSlash(text(apiBaseUrl, "https://api.resend.com"));
            connectTimeout = positive(connectTimeout, DEFAULT_CONNECT_TIMEOUT);
            readTimeout = positive(readTimeout, DEFAULT_READ_TIMEOUT);
        }

        /** On and complete: the provider may send. */
        public boolean ready() {
            return enabled && apiKey != null && from != null;
        }
    }

    /**
     * @param enabled        the switch of the channel
     * @param botToken       the bot's token; the bot sends the direct messages
     * @param clientId       OAuth client id of the same Discord application
     * @param clientSecret   OAuth client secret; it also signs the link state
     * @param guildId        the DotaOps server; a user who links an account is added to it
     * @param redirectUrl    the frontend page Discord returns the user to
     * @param apiBaseUrl     Discord's API; tests point it at a fake
     * @param authorizeUrl   Discord's OAuth consent page
     * @param stateTtl       how long a started link may take
     * @param connectTimeout connect timeout of one request
     * @param readTimeout    read timeout of one request
     */
    public record Discord(
            Boolean enabled,
            String botToken,
            String clientId,
            String clientSecret,
            String guildId,
            String redirectUrl,
            String apiBaseUrl,
            String authorizeUrl,
            Duration stateTtl,
            Duration connectTimeout,
            Duration readTimeout
    ) {

        public Discord {
            enabled = Boolean.TRUE.equals(enabled);
            botToken = text(botToken, null);
            clientId = text(clientId, null);
            clientSecret = text(clientSecret, null);
            guildId = text(guildId, null);
            redirectUrl = text(redirectUrl, "http://localhost:3000/auth/discord/callback");
            apiBaseUrl = withoutTrailingSlash(text(apiBaseUrl, "https://discord.com/api/v10"));
            authorizeUrl = text(authorizeUrl, "https://discord.com/oauth2/authorize");
            stateTtl = positive(stateTtl, Duration.ofMinutes(10));
            connectTimeout = positive(connectTimeout, DEFAULT_CONNECT_TIMEOUT);
            readTimeout = positive(readTimeout, DEFAULT_READ_TIMEOUT);
        }

        /** On with a bot token: the provider may send. */
        public boolean deliveryReady() {
            return enabled && botToken != null;
        }

        /** Sending works and the OAuth client and server are set: users may link an account. */
        public boolean linkReady() {
            return deliveryReady() && clientId != null && clientSecret != null && guildId != null;
        }
    }

    private static String text(String value, String fallback) {
        return StringUtils.hasText(value) ? value.trim() : fallback;
    }

    private static String withoutTrailingSlash(String value) {
        return value.endsWith("/") ? value.substring(0, value.length() - 1) : value;
    }

    private static Duration positive(Duration value, Duration fallback) {
        return value == null || value.isZero() || value.isNegative() ? fallback : value;
    }
}

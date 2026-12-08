package si.um.feri.dotaops.backend.notification.service;

import java.net.URLEncoder;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Map;
import java.util.function.Consumer;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.MissingNode;

import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;

/**
 * The few Discord API calls DotaOps makes (#176): as the bot, open a direct message channel, post a message and add a
 * user to the DotaOps server; for a user who is linking an account, exchange the OAuth code and read who they are.
 *
 * <p>Every call returns the status and JSON body as an {@link Answer}; callers decide what a failure means. A call
 * that gets no answer throws {@link DiscordUnreachableException}, whose message names no URL or token.
 */
@Component
public class DiscordApiClient {

    private static final Pattern SNOWFLAKE = Pattern.compile("[0-9]{15,22}");
    private static final Duration LONGEST_RETRY_AFTER = Duration.ofDays(1);
    private static final int BODY_LIMIT = 64 * 1024;

    private final NotificationChannelProperties.Discord settings;
    private final String userAgent;
    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public DiscordApiClient(
            NotificationChannelProperties properties,
            @Qualifier("discordRestClientBuilder") RestClient.Builder restClientBuilder
    ) {
        this.settings = properties.discord();
        // Discord asks bots for this form: DiscordBot (url, version).
        this.userAgent = "DiscordBot (" + properties.frontendBaseUrl() + ", 1.0)";
        this.restClient = restClientBuilder.build();
    }

    /** True for a Discord id (a snowflake): digits only, so it is safe in a path. */
    public static boolean isSnowflake(String value) {
        return value != null && SNOWFLAKE.matcher(value).matches();
    }

    /** As the bot: the direct message channel with a user; Discord returns the same channel every time. */
    public Answer openDirectMessage(String userId) {
        return send(HttpMethod.POST, "/users/@me/channels", this::asBot, json(Map.of("recipient_id", userId)),
                MediaType.APPLICATION_JSON);
    }

    /** As the bot: a message in a channel. */
    public Answer createMessage(String channelId, Map<String, Object> message) {
        return send(HttpMethod.POST, "/channels/{channelId}/messages", this::asBot, json(message),
                MediaType.APPLICATION_JSON, channelId);
    }

    /** As the bot: adds the user to the DotaOps server with their own {@code guilds.join} grant. */
    public Answer addGuildMember(String userId, String userAccessToken) {
        return send(HttpMethod.PUT, "/guilds/{guildId}/members/{userId}", this::asBot,
                json(Map.of("access_token", userAccessToken)), MediaType.APPLICATION_JSON, settings.guildId(), userId);
    }

    /** Exchanges the code Discord gave the user's browser for that user's access token. */
    public Answer exchangeCode(String code) {
        String form = "grant_type=authorization_code"
                + "&code=" + URLEncoder.encode(code, StandardCharsets.UTF_8)
                + "&redirect_uri=" + URLEncoder.encode(settings.redirectUrl(), StandardCharsets.UTF_8);
        return send(HttpMethod.POST, "/oauth2/token",
                headers -> headers.setBasicAuth(settings.clientId(), settings.clientSecret()),
                form.getBytes(StandardCharsets.UTF_8), MediaType.APPLICATION_FORM_URLENCODED);
    }

    /** Who the access token belongs to. */
    public Answer currentUser(String userAccessToken) {
        return send(HttpMethod.GET, "/users/@me", headers -> headers.setBearerAuth(userAccessToken), null, null);
    }

    private void asBot(HttpHeaders headers) {
        headers.set(HttpHeaders.AUTHORIZATION, "Bot " + settings.botToken());
    }

    /**
     * Calls the Discord API. Ids go in as variables of {@code pathTemplate}, never into the string itself: the HTTP
     * client metrics tag each call with its template, so a user or channel id must not be part of it (#184).
     */
    private Answer send(
            HttpMethod method,
            String pathTemplate,
            Consumer<HttpHeaders> authorization,
            byte[] body,
            MediaType contentType,
            Object... pathVariables
    ) {
        try {
            RestClient.RequestBodySpec request = restClient.method(method)
                    .uri(settings.apiBaseUrl() + pathTemplate, pathVariables)
                    .headers(authorization)
                    .header(HttpHeaders.USER_AGENT, userAgent);
            if (body != null) {
                request.contentType(contentType).body(body);
            }
            return request.exchange((sent, response) -> new Answer(
                    response.getStatusCode().value(),
                    response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER),
                    parse(new String(response.getBody().readNBytes(BODY_LIMIT), StandardCharsets.UTF_8))));
        } catch (RestClientException exception) {
            throw new DiscordUnreachableException();
        }
    }

    private JsonNode parse(String body) {
        if (body == null || body.isBlank()) {
            return MissingNode.getInstance();
        }
        try {
            return objectMapper.readTree(body);
        } catch (JsonProcessingException exception) {
            return MissingNode.getInstance();
        }
    }

    private byte[] json(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException exception) {
            throw new IllegalStateException("A Discord request could not be built.");
        }
    }

    /**
     * @param status           HTTP status
     * @param retryAfterHeader the {@code Retry-After} header, in seconds, when Discord sent one
     * @param body             the JSON body, or a missing node when there was none
     */
    public record Answer(int status, String retryAfterHeader, JsonNode body) {

        public boolean ok() {
            return status >= 200 && status < 300;
        }

        /** Discord's JSON error code (50007, 40003, ...), or 0 when the body has none. */
        public int code() {
            return body.path("code").asInt(0);
        }

        /** A text field of the body, or {@code null}. */
        public String text(String field) {
            String value = body.path(field).asText("");
            return value.isBlank() ? null : value;
        }

        /** The wait Discord asked for: {@code retry_after} of the body, else the header; {@code null} when neither. */
        public Duration retryAfter() {
            double seconds = body.path("retry_after").asDouble(Double.NaN);
            if (Double.isNaN(seconds) && retryAfterHeader != null) {
                try {
                    seconds = Double.parseDouble(retryAfterHeader.trim());
                } catch (NumberFormatException exception) {
                    return null;
                }
            }
            if (Double.isNaN(seconds) || seconds <= 0) {
                return null;
            }
            if (seconds > LONGEST_RETRY_AFTER.toSeconds()) {
                return LONGEST_RETRY_AFTER;
            }
            return Duration.ofMillis((long) Math.ceil(seconds * 1000));
        }
    }

    /** Discord gave no answer: a timeout, a refused connection or a broken response. */
    public static class DiscordUnreachableException extends RuntimeException {

        public DiscordUnreachableException() {
            super("Discord could not be reached.");
        }
    }
}

package si.um.feri.dotaops.backend.notification.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import io.micrometer.core.instrument.observation.DefaultMeterObservationHandler;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.micrometer.observation.ObservationRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.NotificationConfig;
import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationStatus;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository.NotificationContact;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Reply;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #176: the Discord provider against a fake of Discord's API on a local port: the direct message it really sends as
 * the bot, and how it reads each answer Discord gives a bot that tries to message a user.
 */
class DiscordNotificationDeliveryProviderTest {

    private static final UUID NOTIFICATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-08T12:00:00Z");
    private static final String DISCORD_USER_ID = "123456789012345678";
    private static final String DM_CHANNEL_ID = "876543210987654321";
    private static final String BOT_TOKEN = "test-bot-token";
    private static final String OPEN_DM = "/users/@me/channels";
    private static final String POST_MESSAGE = "/channels/" + DM_CHANNEL_ID + "/messages";

    private final FakeHttpApi discord = new FakeHttpApi();
    private final NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void stopTheFake() {
        discord.close();
    }

    /** #184: the HTTP client metrics name each Discord route, never the user, the channel or the bot token. */
    @Test
    void theClientMetricsNameTheRouteButNoUserChannelOrToken() {
        recipientHasLinkedAccount();
        discord.respond(this::working);
        SimpleMeterRegistry meters = new SimpleMeterRegistry();
        ObservationRegistry observations = ObservationRegistry.create();
        observations.observationConfig().observationHandler(new DefaultMeterObservationHandler(meters));

        assertThatCode(() -> provider(true, BOT_TOKEN, observations).deliver(notification()))
                .doesNotThrowAnyException();

        List<String> tags = meters.find("http.client.requests").timers().stream()
                .flatMap(timer -> timer.getId().getTags().stream())
                .map(tag -> tag.getKey() + "=" + tag.getValue())
                .toList();
        assertThat(tags).contains("uri=/users/@me/channels", "uri=/channels/{channelId}/messages");
        assertThat(String.join(" ", tags)).doesNotContain(DISCORD_USER_ID, DM_CHANNEL_ID, BOT_TOKEN);
    }

    @Test
    void sendsTheNotificationAsADirectMessageFromTheBot() throws Exception {
        recipientHasLinkedAccount();
        discord.respond(this::working);

        assertThatCode(() -> provider(true, BOT_TOKEN).deliver(notification())).doesNotThrowAnyException();

        assertThat(discord.requests()).extracting(Request::method, Request::path)
                .containsExactly(
                        tuple("POST", OPEN_DM),
                        tuple("POST", POST_MESSAGE));
        assertThat(discord.requests()).allSatisfy(request -> {
            assertThat(request.header("Authorization")).isEqualTo("Bot " + BOT_TOKEN);
            assertThat(request.header("User-Agent")).isEqualTo("DiscordBot (https://dotaops.example, 1.0)");
            assertThat(request.header("Content-Type")).startsWith("application/json");
        });

        JsonNode channel = objectMapper.readTree(discord.requests().get(0).body());
        assertThat(channel.path("recipient_id").asText()).isEqualTo(DISCORD_USER_ID);

        JsonNode message = objectMapper.readTree(discord.requests().get(1).body());
        assertThat(message.path("embeds")).hasSize(1);
        JsonNode embed = message.path("embeds").get(0);
        assertThat(embed.path("title").asText()).isEqualTo("Team approved");
        assertThat(embed.path("url").asText()).isEqualTo("https://dotaops.example/turnirji/zabji-pokal");
        assertThat(embed.path("description").asText())
                .isEqualTo("Your team Čuki Šiške was approved for the tournament Žabji pokal.\n\n"
                        + "[Open tournament](https://dotaops.example/turnirji/zabji-pokal)");
        // No plain content: nothing outside the embed could ping or be read as a command.
        assertThat(message.has("content")).isFalse();
        assertThat(message.path("allowed_mentions").path("parse").isArray()).isTrue();
        assertThat(message.path("allowed_mentions").path("parse")).isEmpty();
        assertThat(message.path("enforce_nonce").asBoolean()).isTrue();
        assertThat(message.path("nonce").asText())
                .isEqualTo(DiscordNotificationDeliveryProvider.nonce(NOTIFICATION_ID))
                .hasSize(22);
    }

    /** Discord takes a nonce of at most 25 characters; each notification has its own. */
    @Test
    void theNonceIsTheNotificationIdInDiscordsLimit() {
        String nonce = DiscordNotificationDeliveryProvider.nonce(NOTIFICATION_ID);

        assertThat(nonce).hasSize(22).matches("[A-Za-z0-9_-]+");
        assertThat(nonce).isEqualTo(DiscordNotificationDeliveryProvider.nonce(NOTIFICATION_ID));
        assertThat(nonce).isNotEqualTo(DiscordNotificationDeliveryProvider.nonce(PROFILE_ID));
    }

    /** Acceptance: a provider that is switched off never marks a row delivered. */
    @Test
    void aChannelThatIsOffFailsForGoodAndCallsNobody() {
        recipientHasLinkedAccount();

        NotificationDeliveryException failure = failureOf(provider(false, BOT_TOKEN));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("Discord delivery is not configured.");
        assertThat(discord.requests()).isEmpty();
        verify(recipients, never()).findContact(any());
    }

    @Test
    void aChannelWithoutItsBotTokenFailsForGoodAndCallsNobody() {
        recipientHasLinkedAccount();

        NotificationDeliveryException failure = failureOf(provider(true, null));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("Discord delivery is not configured.");
        assertThat(discord.requests()).isEmpty();
    }

    @Test
    void aRecipientWithoutALinkedAccountFailsForGood() {
        when(recipients.findContact(PROFILE_ID)).thenReturn(new NotificationContact("captain@example.test", null));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("The recipient has no linked Discord account.");
        assertThat(discord.requests()).isEmpty();
    }

    /** The stored id goes into a request path later, so anything that is not a Discord id is refused here. */
    @Test
    void aStoredIdThatIsNotADiscordIdIsNeverSent() {
        when(recipients.findContact(PROFILE_ID)).thenReturn(new NotificationContact(null, "../guilds/1/bans"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isTrue();
        assertThat(discord.requests()).isEmpty();
    }

    /** The user closed direct messages from server members, or blocked the bot: retrying cannot help. */
    @Test
    void aRecipientWhoDoesNotTakeDirectMessagesFailsForGood() {
        recipientHasLinkedAccount();
        discord.respond(request -> OPEN_DM.equals(request.path())
                ? FakeHttpApi.json(200, "{\"id\":\"" + DM_CHANNEL_ID + "\",\"type\":1}")
                : FakeHttpApi.json(403, "{\"message\":\"Cannot send messages to this user\",\"code\":50007}"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("The recipient does not accept direct messages from the bot.");
    }

    /** The user left the DotaOps server after linking. */
    @Test
    void aRecipientWhoSharesNoServerWithTheBotFailsForGood() {
        recipientHasLinkedAccount();
        discord.respond(request -> OPEN_DM.equals(request.path())
                ? FakeHttpApi.json(200, "{\"id\":\"" + DM_CHANNEL_ID + "\",\"type\":1}")
                : FakeHttpApi.json(403, "{\"message\":\"No mutual guilds\",\"code\":50278}"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("The recipient shares no Discord server with the bot.");
    }

    @Test
    void anAccountDiscordDoesNotKnowFailsForGoodBeforeAnyMessage() {
        recipientHasLinkedAccount();
        discord.respond(request -> FakeHttpApi.json(404, "{\"message\":\"Unknown User\",\"code\":10013}"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("Discord does not know the linked account.");
        assertThat(discord.requests()).extracting(Request::path).containsExactly(OPEN_DM);
    }

    /** Discord's rate limit names the wait in the body, in seconds with a fraction; the row waits at least that. */
    @Test
    void aRateLimitIsRetriedAfterTheWaitDiscordNames() {
        recipientHasLinkedAccount();
        discord.respond(request -> OPEN_DM.equals(request.path())
                ? FakeHttpApi.json(200, "{\"id\":\"" + DM_CHANNEL_ID + "\",\"type\":1}")
                : FakeHttpApi.json(429,
                        "{\"message\":\"You are being rate limited.\",\"retry_after\":64.57,\"global\":false}",
                        Map.of("Retry-After", "65")));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure.retryAfter()).isEqualTo(Duration.ofMillis(64_570));
        assertThat(failure).hasMessage("Discord is rate limiting the bot.");
    }

    @Test
    void aRateLimitWithOnlyTheHeaderUsesTheHeader() {
        recipientHasLinkedAccount();
        discord.respond(request -> FakeHttpApi.json(429, "", Map.of("Retry-After", "3")));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure.retryAfter()).isEqualTo(Duration.ofSeconds(3));
    }

    /** Discord limits how fast a bot opens direct messages (40003) with a 4xx that is not a 429; it passes in time. */
    @Test
    void openingDirectMessagesTooFastIsRetried() {
        recipientHasLinkedAccount();
        discord.respond(request -> FakeHttpApi.json(403,
                "{\"message\":\"You are opening direct messages too fast.\",\"code\":40003}"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("Discord is limiting how fast the bot opens direct messages.");
    }

    @Test
    void aDiscordErrorIsRetried() {
        recipientHasLinkedAccount();
        discord.respond(request -> FakeHttpApi.json(502, "<html>Bad Gateway</html>"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("Discord failed (HTTP 502).");
    }

    /** A rejected token fails every row alike; the rows wait for it to be fixed. The token is never quoted. */
    @Test
    void aRejectedBotTokenIsRetriedAndNeverQuoted() {
        recipientHasLinkedAccount();
        discord.respond(request -> FakeHttpApi.json(401, "{\"message\":\"401: Unauthorized\",\"code\":0}"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("Discord rejected the bot token.");
        assertThat(failure.getMessage()).doesNotContain(BOT_TOKEN);
    }

    /** Any other rejection is about this message; only Discord's numbers are kept, not its text. */
    @Test
    void anyOtherRejectionFailsForGoodWithOnlyDiscordsNumbers() {
        recipientHasLinkedAccount();
        discord.respond(request -> OPEN_DM.equals(request.path())
                ? FakeHttpApi.json(200, "{\"id\":\"" + DM_CHANNEL_ID + "\",\"type\":1}")
                : FakeHttpApi.json(400,
                        "{\"message\":\"Invalid Form Body\",\"code\":50035,\"errors\":{\"embeds\":\"too long\"}}"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("Discord rejected the message (HTTP 400, code 50035).");
    }

    @Test
    void anAnswerWithoutAChannelIdIsRetriedAndNothingIsPosted() {
        recipientHasLinkedAccount();
        discord.respond(request -> FakeHttpApi.json(200, "{\"id\":\"../../webhooks/1\"}"));

        NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("Discord's answer could not be read.");
        assertThat(discord.requests()).extracting(Request::path).containsExactly(OPEN_DM);
    }

    @Test
    void discordThatDoesNotAnswerInTimeIsRetried() {
        recipientHasLinkedAccount();
        CountDownLatch release = new CountDownLatch(1);
        discord.respond(request -> {
            holdUntil(release);
            return working(request);
        });

        try {
            NotificationDeliveryException failure = failureOf(provider(true, BOT_TOKEN));

            assertThat(failure.permanent()).isFalse();
            assertThat(failure).hasMessage("Discord could not be reached.");
        } finally {
            release.countDown();
        }
    }

    /**
     * Acceptance: a retry makes no second delivery. The answer to the first message is lost, the row is retried, and
     * the second request carries the same nonce with {@code enforce_nonce}, by which Discord returns the first
     * message instead of posting another.
     */
    @Test
    void aRetrySendsTheSameNonce() throws Exception {
        recipientHasLinkedAccount();
        DiscordNotificationDeliveryProvider provider = provider(true, BOT_TOKEN);
        discord.respond(request -> OPEN_DM.equals(request.path()) ? working(request) : FakeHttpApi.json(503, "{}"));
        failureOf(provider);
        discord.respond(this::working);

        provider.deliver(notification());

        var messages = discord.requests().stream().filter(request -> POST_MESSAGE.equals(request.path())).toList();
        assertThat(messages).hasSize(2);
        assertThat(objectMapper.readTree(messages.get(0).body()).path("nonce").asText())
                .isEqualTo(objectMapper.readTree(messages.get(1).body()).path("nonce").asText());
        assertThat(messages.get(0).body()).isEqualTo(messages.get(1).body());
    }

    private Reply working(Request request) {
        if (OPEN_DM.equals(request.path())) {
            return FakeHttpApi.json(200, "{\"id\":\"" + DM_CHANNEL_ID + "\",\"type\":1}");
        }
        if (POST_MESSAGE.equals(request.path())) {
            return FakeHttpApi.json(200, "{\"id\":\"998877665544332211\",\"channel_id\":\"" + DM_CHANNEL_ID + "\"}");
        }
        return FakeHttpApi.json(404, "{\"message\":\"404: Not Found\",\"code\":0}");
    }

    private void recipientHasLinkedAccount() {
        when(recipients.findContact(PROFILE_ID)).thenReturn(new NotificationContact(null, DISCORD_USER_ID));
    }

    private NotificationDeliveryException failureOf(DiscordNotificationDeliveryProvider provider) {
        NotificationDeliveryException failure = catchThrowableOfType(
                NotificationDeliveryException.class, () -> provider.deliver(notification()));
        assertThat(failure).as("the delivery must fail").isNotNull();
        return failure;
    }

    private DiscordNotificationDeliveryProvider provider(boolean enabled, String botToken) {
        return provider(enabled, botToken, ObservationRegistry.NOOP);
    }

    private DiscordNotificationDeliveryProvider provider(
            boolean enabled,
            String botToken,
            ObservationRegistry observations
    ) {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                "https://dotaops.example",
                null,
                new NotificationChannelProperties.Discord(
                        enabled, botToken, null, null, null, null, discord.baseUrl(), null, null,
                        Duration.ofSeconds(2), Duration.ofMillis(300)));
        RestClient.Builder client = NotificationConfig.restClientBuilder(
                        properties.discord().connectTimeout(), properties.discord().readTimeout())
                .observationRegistry(observations);
        return new DiscordNotificationDeliveryProvider(
                properties,
                recipients,
                new NotificationMessageComposer(properties),
                new DiscordApiClient(properties, client));
    }

    private static NotificationOutbox notification() {
        return new NotificationOutbox(
                NOTIFICATION_ID,
                PROFILE_ID,
                NotificationType.TEAM_APPLICATION_APPROVED,
                NotificationChannel.DISCORD,
                "Team approved",
                "Your team Čuki Šiške was approved for the tournament Žabji pokal.",
                Map.of("tournamentSlug", "zabji-pokal"),
                NotificationStatus.PROCESSING,
                0,
                null,
                NOW,
                null,
                null,
                NOW,
                NOW);
    }

    /** Holds the fake provider's answer until the test lets it go, so the client's read timeout always comes first. */
    private static void holdUntil(CountDownLatch release) {
        try {
            release.await(10, TimeUnit.SECONDS);
        } catch (InterruptedException exception) {
            Thread.currentThread().interrupt();
        }
    }
}

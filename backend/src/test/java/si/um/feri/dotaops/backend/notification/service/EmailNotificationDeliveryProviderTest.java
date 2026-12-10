package si.um.feri.dotaops.backend.notification.service;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.config.NotificationConfig;
import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationStatus;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository.NotificationContact;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Request;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #176: the email provider against a fake of Resend's API on a local port, so the request it really sends and its
 * reading of every kind of answer are checked without an account or a key.
 */
class EmailNotificationDeliveryProviderTest {

    private static final UUID NOTIFICATION_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-12-08T12:00:00Z");
    private static final String ADDRESS = "captain@example.test";
    private static final String API_KEY = "re_test_only_key";
    private static final String SENDER = "DotaOps <onboarding@resend.dev>";

    private final FakeHttpApi resend = new FakeHttpApi();
    private final NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @AfterEach
    void stopTheFake() {
        resend.close();
    }

    @Test
    void sendsTheNotificationToTheRecipientsAddress() throws Exception {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));

        assertThatCode(() -> provider(true, API_KEY).deliver(notification())).doesNotThrowAnyException();

        assertThat(resend.requests()).hasSize(1);
        Request request = resend.requests().get(0);
        assertThat(request.method()).isEqualTo("POST");
        assertThat(request.path()).isEqualTo("/emails");
        assertThat(request.header("Authorization")).isEqualTo("Bearer " + API_KEY);
        assertThat(request.header("Idempotency-Key")).isEqualTo(NOTIFICATION_ID.toString());
        assertThat(request.header("Content-Type")).startsWith("application/json");
        assertThat(request.header("User-Agent")).isEqualTo("dotaops-backend");

        JsonNode body = objectMapper.readTree(request.body());
        assertThat(body.path("from").asText()).isEqualTo(SENDER);
        assertThat(body.path("to")).hasSize(1);
        assertThat(body.path("to").get(0).asText()).isEqualTo(ADDRESS);
        assertThat(body.path("subject").asText()).isEqualTo("DotaOps: Team approved");
        // Slovene letters in team and tournament names arrive as written: the body is sent as UTF-8.
        assertThat(body.path("text").asText())
                .startsWith("Your team Čuki Šiške was approved for the tournament Žabji pokal.")
                .contains("Open tournament: https://dotaops.example/turnirji/zabji-pokal");
        assertThat(body.path("html").asText()).contains("Čuki Šiške").contains("Žabji pokal");
        assertThat(body.has("cc")).isFalse();
        assertThat(body.has("bcc")).isFalse();
    }

    /** Acceptance: a provider that is switched off never marks a row delivered. */
    @Test
    void aChannelThatIsOffFailsForGoodAndCallsNobody() {
        recipientHasAddress();

        NotificationDeliveryException failure = failureOf(provider(false, API_KEY));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("Email delivery is not configured.");
        assertThat(resend.requests()).isEmpty();
        verify(recipients, never()).findContact(any());
    }

    /** Acceptance: nor does one that is switched on without its key. */
    @Test
    void aChannelWithoutItsKeyFailsForGoodAndCallsNobody() {
        recipientHasAddress();

        NotificationDeliveryException failure = failureOf(provider(true, "  "));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("Email delivery is not configured.");
        assertThat(resend.requests()).isEmpty();
    }

    /** A profile that signs in only with Steam has no address. */
    @Test
    void aRecipientWithoutAnAddressFailsForGood() {
        when(recipients.findContact(PROFILE_ID)).thenReturn(NotificationContact.NONE);

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("The recipient has no email address.");
        assertThat(resend.requests()).isEmpty();
    }

    @Test
    void aRateLimitIsRetriedAfterTheWaitResendNames() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(429,
                "{\"statusCode\":429,\"name\":\"rate_limit_exceeded\",\"message\":\"Too many requests.\"}",
                Map.of("Retry-After", "7")));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure.retryAfter()).isEqualTo(Duration.ofSeconds(7));
        assertThat(failure).hasMessage("The email provider is limiting requests (rate_limit_exceeded).");
    }

    @Test
    void aRateLimitWithoutAUsableWaitFallsBackToTheBackoff() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(429, "{\"name\":\"daily_quota_exceeded\"}",
                Map.of("Retry-After", "soon")));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure.retryAfter()).isNull();
        assertThat(failure).hasMessage("The email provider is limiting requests (daily_quota_exceeded).");
    }

    @Test
    void aProviderErrorIsRetried() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(503, "<html>Service Unavailable</html>"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("The email provider failed (HTTP 503).");
    }

    /**
     * A rejected key fails every row alike, so it is retried: the rows wait for the key to be fixed instead of all
     * ending as failed at once. The 401 must stay readable although the request carried a body.
     */
    @Test
    void aRejectedKeyIsRetriedAndNeverQuoted() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(401,
                "{\"statusCode\":401,\"name\":\"missing_api_key\",\"message\":\"Missing API key " + API_KEY + "\"}"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("The email provider rejected the API key (missing_api_key).");
        assertThat(failure.getMessage()).doesNotContain(API_KEY);
    }

    @Test
    void anInvalidKeyAnsweredWith403IsRetriedToo() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(403, "{\"name\":\"invalid_api_key\",\"message\":\"API key is invalid\"}"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("The email provider rejected the API key (invalid_api_key).");
    }

    /**
     * Resend's test sender writes only to the account's own address and says so with the address in the text. The row
     * ends, and only the error's name is kept: the text would put an address into {@code last_error} and the logs.
     */
    @Test
    void aRejectedMessageFailsForGoodWithoutTheProvidersText() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(403,
                "{\"statusCode\":403,\"name\":\"validation_error\",\"message\":\"You can only send testing emails to "
                        + "your own email address (owner@example.test), not " + ADDRESS + ".\"}"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("The email provider rejected the message (HTTP 403, validation_error).");
        assertThat(failure.getMessage()).doesNotContain("@").doesNotContain(API_KEY);
    }

    /** An error name is kept only when it looks like one; anything else could carry what the text carries. */
    @Test
    void anErrorNameThatIsNotAPlainNameIsNotKept() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(422, "{\"name\":\"Invalid `to`: " + ADDRESS + "\"}"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("The email provider rejected the message (HTTP 422, unknown_error).");
    }

    @Test
    void anAnswerThatIsNotJsonIsStillClassifiedByItsStatus() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(400, "Bad Request"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure).hasMessage("The email provider rejected the message (HTTP 400, unknown_error).");
    }

    /** Resend answers 409 while the first request with this key is still being handled; the retry settles it. */
    @Test
    void aRequestThatIsStillBeingHandledIsRetried() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(409, "{\"name\":\"concurrent_idempotent_requests\"}"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("The email provider is still handling this message.");
    }

    /** The same key with another body is not this message any more; retrying it would never pass. */
    @Test
    void aKeyReusedWithAnotherBodyFailsForGood() {
        recipientHasAddress();
        resend.respond(request -> FakeHttpApi.json(409, "{\"name\":\"invalid_idempotent_request\"}"));

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isTrue();
        assertThat(failure)
                .hasMessage("The email provider rejected the message (HTTP 409, invalid_idempotent_request).");
    }

    @Test
    void aProviderThatDoesNotAnswerInTimeIsRetried() {
        recipientHasAddress();
        CountDownLatch release = new CountDownLatch(1);
        resend.respond(request -> {
            holdUntil(release);
            return FakeHttpApi.json(200, "{\"id\":\"late\"}");
        });

        try {
            NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

            assertThat(failure.permanent()).isFalse();
            assertThat(failure).hasMessage("The email provider could not be reached.");
        } finally {
            release.countDown();
        }
    }

    @Test
    void aProviderThatCannotBeReachedIsRetriedWithoutNamingItsAddress() {
        recipientHasAddress();
        String deadUrl = resend.baseUrl();
        resend.close();

        NotificationDeliveryException failure = failureOf(provider(true, API_KEY));

        assertThat(failure.permanent()).isFalse();
        assertThat(failure).hasMessage("The email provider could not be reached.");
        assertThat(failure.getMessage()).doesNotContain(deadUrl);
        assertThat(failure.getCause()).isNull();
    }

    /**
     * Acceptance: a retry makes no second delivery. The answer to the first request is lost, the row is retried, and
     * the second request carries the same key, by which Resend returns the first email instead of sending another.
     */
    @Test
    void aRetrySendsTheSameIdempotencyKey() {
        recipientHasAddress();
        EmailNotificationDeliveryProvider provider = provider(true, API_KEY);
        resend.respond(request -> FakeHttpApi.json(502, "{}"));
        failureOf(provider);
        resend.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));

        provider.deliver(notification());

        assertThat(resend.requests()).hasSize(2);
        assertThat(resend.requests()).extracting(request -> request.header("Idempotency-Key"))
                .containsOnly(NOTIFICATION_ID.toString());
        assertThat(resend.requests().get(0).body()).isEqualTo(resend.requests().get(1).body());
    }

    private void recipientHasAddress() {
        when(recipients.findContact(PROFILE_ID)).thenReturn(new NotificationContact(ADDRESS, null));
    }

    private NotificationDeliveryException failureOf(EmailNotificationDeliveryProvider provider) {
        NotificationDeliveryException failure = catchThrowableOfType(
                NotificationDeliveryException.class, () -> provider.deliver(notification()));
        assertThat(failure).as("the delivery must fail").isNotNull();
        return failure;
    }

    private EmailNotificationDeliveryProvider provider(boolean enabled, String apiKey) {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                "https://dotaops.example",
                new NotificationChannelProperties.Email(
                        enabled, apiKey, SENDER, resend.baseUrl() + "/", Duration.ofSeconds(2), Duration.ofMillis(300)),
                null);
        return new EmailNotificationDeliveryProvider(
                properties,
                recipients,
                new NotificationMessageComposer(properties),
                NotificationConfig.restClientBuilder(
                        properties.email().connectTimeout(), properties.email().readTimeout()));
    }

    private static NotificationOutbox notification() {
        return new NotificationOutbox(
                NOTIFICATION_ID,
                PROFILE_ID,
                NotificationType.TEAM_APPLICATION_APPROVED,
                NotificationChannel.EMAIL,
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

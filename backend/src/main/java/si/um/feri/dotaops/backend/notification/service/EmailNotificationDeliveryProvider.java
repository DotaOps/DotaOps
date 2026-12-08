package si.um.feri.dotaops.backend.notification.service;

import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestClientException;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository;
import si.um.feri.dotaops.backend.notification.service.NotificationMessageComposer.EmailMessage;

/**
 * Sends an email row through Resend's HTTP API (#176). SMTP is not used: the hosted backend's plan blocks its ports.
 *
 * <p>The notification id is the request's {@code Idempotency-Key}, so a retry after an answer that never arrived does
 * not send a second email while Resend remembers the key. The address is looked up now and is never logged or stored
 * with the row. Resend's error text can quote an address, so only its error name reaches {@code last_error}.
 */
@Component
public class EmailNotificationDeliveryProvider implements NotificationDeliveryProvider {

    private static final Logger LOGGER = LoggerFactory.getLogger(EmailNotificationDeliveryProvider.class);
    private static final Pattern ERROR_NAME = Pattern.compile("[a-z_]{1,60}");
    private static final Set<String> KEY_ERRORS = Set.of("missing_api_key", "invalid_api_key", "restricted_api_key");
    private static final Duration LONGEST_RETRY_AFTER = Duration.ofDays(1);
    private static final int BODY_LIMIT = 64 * 1024;

    private final NotificationChannelProperties.Email settings;
    private final NotificationRecipientRepository recipients;
    private final NotificationMessageComposer composer;
    private final RestClient restClient;
    private final ObjectMapper objectMapper = new ObjectMapper();

    public EmailNotificationDeliveryProvider(
            NotificationChannelProperties properties,
            NotificationRecipientRepository recipients,
            NotificationMessageComposer composer,
            @Qualifier("emailRestClientBuilder") RestClient.Builder restClientBuilder
    ) {
        this.settings = properties.email();
        this.recipients = recipients;
        this.composer = composer;
        this.restClient = restClientBuilder.build();
    }

    @Override
    public NotificationChannel channel() {
        return NotificationChannel.EMAIL;
    }

    @Override
    public void deliver(NotificationOutbox notification) {
        if (!settings.ready()) {
            throw NotificationDeliveryException.notConfigured("Email");
        }
        String address = recipients.findContact(notification.recipientProfileId()).email();
        if (address == null) {
            throw NotificationDeliveryException.permanent("The recipient has no email address.");
        }

        Answer answer = send(notification, address);
        if (answer.status() >= 200 && answer.status() < 300) {
            LOGGER.info("Notification {} was accepted by the email provider.", notification.id());
            return;
        }
        throw failure(answer);
    }

    private Answer send(NotificationOutbox notification, String address) {
        EmailMessage message = composer.email(notification);
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("from", settings.from());
        body.put("to", List.of(address));
        body.put("subject", message.subject());
        body.put("text", message.text());
        body.put("html", message.html());

        try {
            return restClient.post()
                    .uri(settings.apiBaseUrl() + "/emails")
                    .header(HttpHeaders.AUTHORIZATION, "Bearer " + settings.apiKey())
                    .header(HttpHeaders.USER_AGENT, "dotaops-backend")
                    .header("Idempotency-Key", notification.id().toString())
                    .contentType(MediaType.APPLICATION_JSON)
                    .body(json(body))
                    .exchange((request, response) -> new Answer(
                            response.getStatusCode().value(),
                            response.getHeaders().getFirst(HttpHeaders.RETRY_AFTER),
                            new String(response.getBody().readNBytes(BODY_LIMIT), StandardCharsets.UTF_8)));
        } catch (RestClientException exception) {
            throw NotificationDeliveryException.retryable("The email provider could not be reached.");
        }
    }

    /**
     * 429 and 5xx are retried, a 429 not before its {@code Retry-After}. A rejected key is retried too: it fails
     * every row alike, and the retries give time to fix it before the rows are given up. Any other 4xx is about this
     * message (an address the test sender may not write to, a bad sender) and ends the row.
     */
    private NotificationDeliveryException failure(Answer answer) {
        int status = answer.status();
        String name = errorName(answer.body());
        if (status == 429) {
            return NotificationDeliveryException.retryable(
                    "The email provider is limiting requests (%s).".formatted(name), retryAfter(answer.retryAfter()));
        }
        if (status >= 500) {
            return NotificationDeliveryException.retryable("The email provider failed (HTTP %d).".formatted(status));
        }
        if (status == 401 || KEY_ERRORS.contains(name)) {
            return NotificationDeliveryException.retryable(
                    "The email provider rejected the API key (%s).".formatted(name));
        }
        if (status == 409 && "concurrent_idempotent_requests".equals(name)) {
            return NotificationDeliveryException.retryable("The email provider is still handling this message.");
        }
        return NotificationDeliveryException.permanent(
                "The email provider rejected the message (HTTP %d, %s).".formatted(status, name));
    }

    /** Resend names each error ({@code validation_error}, {@code rate_limit_exceeded}); anything else is unknown. */
    private String errorName(String body) {
        try {
            String name = objectMapper.readTree(body).path("name").asText("");
            return ERROR_NAME.matcher(name).matches() ? name : "unknown_error";
        } catch (JsonProcessingException | RuntimeException exception) {
            return "unknown_error";
        }
    }

    private static Duration retryAfter(String seconds) {
        if (seconds == null) {
            return null;
        }
        try {
            Duration wait = Duration.ofMillis(Math.round(Double.parseDouble(seconds.trim()) * 1000));
            return wait.compareTo(LONGEST_RETRY_AFTER) > 0 ? LONGEST_RETRY_AFTER : wait;
        } catch (NumberFormatException | ArithmeticException exception) {
            return null;
        }
    }

    private byte[] json(Map<String, Object> body) {
        try {
            return objectMapper.writeValueAsBytes(body);
        } catch (JsonProcessingException exception) {
            throw NotificationDeliveryException.permanent("The email could not be built.");
        }
    }

    private record Answer(int status, String retryAfter, String body) {
    }
}

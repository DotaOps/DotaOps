package si.um.feri.dotaops.backend.common.observability;

import java.nio.charset.StandardCharsets;
import java.util.Map;

import ch.qos.logback.classic.Level;
import ch.qos.logback.classic.LoggerContext;
import ch.qos.logback.classic.spi.LoggingEvent;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.event.KeyValuePair;
import org.springframework.boot.logging.logback.StructuredLogEncoder;
import org.springframework.core.env.Environment;
import org.springframework.mock.env.MockEnvironment;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * The JSON log line the hosted backend writes ({@code logging.structured.format.console=ecs}), produced by Spring
 * Boot's own encoder with the customizer from application.properties: secrets are gone from the message, from
 * key-value pairs and from stack traces, and the correlation id is a field of its own.
 */
class StructuredLogRedactionTest {

    private final LoggerContext context = new LoggerContext();
    private final StructuredLogEncoder encoder = new StructuredLogEncoder();

    @BeforeEach
    void startEncoder() {
        MockEnvironment environment = new MockEnvironment()
                .withProperty("logging.structured.json.customizer", RedactingJsonMembersCustomizer.class.getName())
                .withProperty("logging.structured.ecs.service.name", "dotaops-backend");
        context.putObject(Environment.class.getName(), environment);
        encoder.setContext(context);
        encoder.setFormat("ecs");
        encoder.start();
    }

    @AfterEach
    void stopEncoder() {
        encoder.stop();
        context.stop();
    }

    @Test
    void secretsAreRedactedInEveryStringField() {
        LoggingEvent event = new LoggingEvent(
                StructuredLogRedactionTest.class.getName(),
                context.getLogger("si.um.feri.dotaops.backend.notification"),
                Level.WARN,
                "Discord call failed with Authorization: Bot MTA1Njc4OTAxMjM0NTY3ODkw.Gabcde.xyz for player@example.com",
                new IllegalStateException("Resend refused key re_AbCdEfGh12345678ijkl"),
                null);
        event.setMDCPropertyMap(Map.of("correlationId", "request-12345678", "job", "notification-outbox-worker"));
        event.addKeyValuePair(new KeyValuePair("callback", "https://dotaops.example/auth?code=one-time-code"));

        String json = new String(encoder.encode(event), StandardCharsets.UTF_8);

        assertThat(json)
                .startsWith("{")
                .contains("\"service\":{\"name\":\"dotaops-backend\"", "request-12345678", "notification-outbox-worker",
                        "Bot [REDACTED]", "[REDACTED_EMAIL]", "code=[REDACTED]")
                .doesNotContain("MTA1Njc4OTAxMjM0NTY3ODkw", "player@example.com", "re_AbCdEfGh12345678ijkl",
                        "one-time-code");
    }

    @Test
    void ordinaryLinesAreLeftAlone() {
        LoggingEvent event = new LoggingEvent(
                StructuredLogRedactionTest.class.getName(),
                context.getLogger("si.um.feri.dotaops.backend.opendota"),
                Level.INFO,
                "Import 7f9c processed match 8123456789 in 412 ms",
                null,
                null);
        event.setMDCPropertyMap(Map.of());

        String json = new String(encoder.encode(event), StandardCharsets.UTF_8);

        assertThat(json).contains("\"message\":\"Import 7f9c processed match 8123456789 in 412 ms\"");
    }
}

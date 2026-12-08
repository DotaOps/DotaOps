package si.um.feri.dotaops.backend.common.observability;

import java.util.List;

import ch.qos.logback.classic.Logger;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.slf4j.LoggerFactory;
import org.slf4j.event.KeyValuePair;

import si.um.feri.dotaops.backend.web.ClientErrorReport;

import static org.assertj.core.api.Assertions.assertThat;

class ClientErrorRecorderTest {

    private final SimpleMeterRegistry registry = new SimpleMeterRegistry();
    private final ClientErrorRecorder recorder = new ClientErrorRecorder(registry);
    private final Logger logger = (Logger) LoggerFactory.getLogger("dotaops.frontend");
    private final ListAppender<ILoggingEvent> appender = new ListAppender<>();

    @BeforeEach
    void captureLogs() {
        appender.start();
        logger.addAppender(appender);
    }

    @AfterEach
    void stopCapturing() {
        logger.detachAppender(appender);
    }

    @Test
    void queryStringsAndFragmentsAreCutFromUrlsAndPaths() {
        assertThat(ClientErrorRecorder.clean("/invitations/accept?token=raw-secret#step-2", 200))
                .isEqualTo("/invitations/accept");
        assertThat(ClientErrorRecorder.clean(
                "at render (https://dotaops.example/_next/static/chunk.js?v=3:12:7)", 500))
                .isEqualTo("at render (https://dotaops.example/_next/static/chunk.js)");
    }

    @Test
    void aQuestionMarkInOrdinaryTextStays() {
        assertThat(ClientErrorRecorder.clean("Cannot read properties of undefined (reading 'id')? retry", 500))
                .isEqualTo("Cannot read properties of undefined (reading 'id')? retry");
    }

    @Test
    void longTextsAreShortenedAndSecretsRedacted() {
        assertThat(ClientErrorRecorder.clean("x".repeat(600), ClientErrorRecorder.MAX_MESSAGE))
                .hasSize(ClientErrorRecorder.MAX_MESSAGE + 1)
                .endsWith("…");
        assertThat(ClientErrorRecorder.clean("Failed for player@example.com with Bearer abcdefgh12345678", 500))
                .isEqualTo("Failed for [REDACTED_EMAIL] with Bearer [REDACTED]");
        assertThat(ClientErrorRecorder.clean("   ", 10)).isNull();
        assertThat(ClientErrorRecorder.clean(null, 10)).isNull();
    }

    @Test
    void aReportIsCountedByKindAndLoggedWithoutSecrets() {
        recorder.record(new ClientErrorReport(
                "unhandledrejection",
                "Request to /api/me?access_token=leaked failed for player@example.com",
                "Error: boom\n    at load (https://dotaops.example/app.js?sig=abc:1:2)",
                "/teams/join?token=raw-invitation-token",
                "2026.12.1"));
        recorder.record(new ClientErrorReport("error", "TypeError", null, null, null));

        assertThat(registry.get("dotaops.frontend.errors").tag("kind", "unhandledrejection").counter().count())
                .isEqualTo(1.0);
        assertThat(registry.get("dotaops.frontend.errors").tag("kind", "error").counter().count()).isEqualTo(1.0);

        ILoggingEvent event = appender.list.getFirst();
        List<KeyValuePair> pairs = event.getKeyValuePairs();
        String everything = event.getFormattedMessage() + " " + pairs;
        assertThat(everything)
                .contains("/teams/join", "/api/me", "2026.12.1", "[REDACTED_EMAIL]")
                .doesNotContain("raw-invitation-token", "leaked", "player@example.com", "sig=abc");
        assertThat(pairs).extracting(pair -> pair.key)
                .containsExactly("frontend.kind", "frontend.path", "frontend.release", "frontend.stack");
    }
}

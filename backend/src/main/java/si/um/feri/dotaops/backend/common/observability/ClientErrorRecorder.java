package si.um.feri.dotaops.backend.common.observability;

import java.util.regex.Pattern;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.web.ClientErrorReport;

/**
 * Logs a frontend error and counts it (#184). Query strings and fragments are cut from every URL (they can carry
 * invitation tokens or sign-in codes), long texts are shortened, and everything goes through {@link LogRedaction}
 * before it is logged, so even the readable local log format stays clean.
 */
@Component
public class ClientErrorRecorder {

    static final int MAX_MESSAGE = 500;
    static final int MAX_STACK = 4000;
    static final int MAX_PATH = 200;

    private static final Logger LOGGER = LoggerFactory.getLogger("dotaops.frontend");
    /** A URL or path and its query string or fragment; the URL or path stays, the rest goes. */
    private static final Pattern URL_QUERY = Pattern.compile("((?:https?://|/)[^\\s?#)'\"]*)[?#][^\\s)'\"]*");

    private final MeterRegistry meterRegistry;

    public ClientErrorRecorder(MeterRegistry meterRegistry) {
        this.meterRegistry = meterRegistry;
    }

    public void record(ClientErrorReport report) {
        String path = clean(report.path(), MAX_PATH);
        String message = clean(report.message(), MAX_MESSAGE);
        String stack = clean(report.stack(), MAX_STACK);
        Counter.builder("dotaops.frontend.errors")
                .description("Errors the browser reported, by kind.")
                .tag("kind", report.kind())
                .register(meterRegistry)
                .increment();
        LOGGER.atWarn()
                .addKeyValue("frontend.kind", report.kind())
                .addKeyValue("frontend.path", path == null ? "" : path)
                .addKeyValue("frontend.release", report.release() == null ? "" : report.release())
                .addKeyValue("frontend.stack", stack == null ? "" : stack)
                .log("Frontend {} on {}: {}", report.kind(), path == null ? "an unknown page" : path, message);
    }

    static String clean(String text, int maxLength) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String withoutQueries = URL_QUERY.matcher(text.strip()).replaceAll("$1");
        String shortened = withoutQueries.length() > maxLength
                ? withoutQueries.substring(0, maxLength) + "…"
                : withoutQueries;
        return LogRedaction.redact(shortened);
    }
}

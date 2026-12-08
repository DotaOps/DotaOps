package si.um.feri.dotaops.backend.common.observability;

import org.springframework.boot.json.JsonWriter;
import org.springframework.boot.logging.structured.StructuredLoggingJsonMembersCustomizer;

/**
 * Runs every string of a structured (JSON) log line through {@link LogRedaction}: the message, the stack trace, the
 * MDC values and key-value pairs (#184). Registered with {@code logging.structured.json.customizer}.
 */
public class RedactingJsonMembersCustomizer implements StructuredLoggingJsonMembersCustomizer<Object> {

    @Override
    public void customize(JsonWriter.Members<Object> members) {
        members.applyingValueProcessor(JsonWriter.ValueProcessor.of(String.class, LogRedaction::redact));
    }
}

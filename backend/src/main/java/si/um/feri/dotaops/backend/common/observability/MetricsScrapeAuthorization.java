package si.um.feri.dotaops.backend.common.observability;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.function.Supplier;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpHeaders;
import org.springframework.security.authorization.AuthorizationDecision;
import org.springframework.security.authorization.AuthorizationManager;
import org.springframework.security.authorization.AuthorizationResult;
import org.springframework.security.core.Authentication;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import si.um.feri.dotaops.backend.config.properties.ObservabilityProperties;

/**
 * Lets a Prometheus scraper read {@code /actuator/prometheus} with {@code Authorization: Bearer <token>} (#184). The
 * token is compared in constant time; without a configured token nobody may read the metrics.
 */
public class MetricsScrapeAuthorization implements AuthorizationManager<RequestAuthorizationContext> {

    private static final String BEARER = "Bearer ";

    private final byte[] expected;

    public MetricsScrapeAuthorization(ObservabilityProperties properties) {
        this.expected = properties.metricsScrapeEnabled()
                ? properties.metricsScrapeToken().getBytes(StandardCharsets.UTF_8)
                : null;
    }

    @Override
    public AuthorizationResult authorize(Supplier<? extends Authentication> authentication,
            RequestAuthorizationContext context) {
        return new AuthorizationDecision(matches(context.getRequest()));
    }

    boolean matches(HttpServletRequest request) {
        String header = request.getHeader(HttpHeaders.AUTHORIZATION);
        if (expected == null || header == null || !header.startsWith(BEARER)) {
            return false;
        }
        byte[] presented = header.substring(BEARER.length()).trim().getBytes(StandardCharsets.UTF_8);
        return MessageDigest.isEqual(expected, presented);
    }
}

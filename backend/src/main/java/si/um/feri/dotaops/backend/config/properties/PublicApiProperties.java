package si.um.feri.dotaops.backend.config.properties;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Limits for the public, login-free API under {@code /api/public/} (security model section 12, rule 9).
 *
 * @param requestsPerMinute requests one client IP address may make per minute. The address comes from
 *                          {@code ClientIpAddressResolver}; server-rendered requests count against the visitor only
 *                          when the frontend server is a trusted proxy ({@link ClientAddressProperties}).
 */
@ConfigurationProperties(prefix = "dotaops.public-api")
public record PublicApiProperties(Integer requestsPerMinute) {

    public static final int DEFAULT_REQUESTS_PER_MINUTE = 600;

    public PublicApiProperties {
        requestsPerMinute = requestsPerMinute == null || requestsPerMinute < 1
                ? DEFAULT_REQUESTS_PER_MINUTE
                : requestsPerMinute;
    }
}

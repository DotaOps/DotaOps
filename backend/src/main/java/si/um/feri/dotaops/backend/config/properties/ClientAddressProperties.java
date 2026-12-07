package si.um.feri.dotaops.backend.config.properties;

import java.util.List;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Who may name the client address of a request (security model section 12, rule 9).
 *
 * @param trustedProxies IP addresses or CIDR ranges of the proxies in front of the backend, such as the host's load
 *                       balancer or a frontend server on the same machine. {@code X-Forwarded-For} and
 *                       {@code X-Real-IP} count only on a request that arrives from one of them. Default: loopback.
 * @param proxyKey       a shared secret of the frontend server, for a frontend whose address is not fixed (Vercel).
 *                       A request that carries it in {@code X-DotaOps-Proxy-Key} names its visitor in
 *                       {@code X-DotaOps-Client-IP}. Empty: off. At least 32 characters when set.
 */
@ConfigurationProperties(prefix = "dotaops.client-address")
public record ClientAddressProperties(List<String> trustedProxies, String proxyKey) {

    public static final List<String> DEFAULT_TRUSTED_PROXIES = List.of("127.0.0.0/8", "::1");
    public static final int MIN_PROXY_KEY_LENGTH = 32;

    public ClientAddressProperties {
        List<String> cleaned = trustedProxies == null
                ? List.of()
                : trustedProxies.stream()
                        .map(String::trim)
                        .filter(proxy -> !proxy.isBlank())
                        .toList();
        trustedProxies = cleaned.isEmpty() ? DEFAULT_TRUSTED_PROXIES : cleaned;
        proxyKey = proxyKey == null || proxyKey.isBlank() ? null : proxyKey.trim();
        if (proxyKey != null && proxyKey.length() < MIN_PROXY_KEY_LENGTH) {
            throw new IllegalArgumentException(
                    "dotaops.client-address.proxy-key must be at least " + MIN_PROXY_KEY_LENGTH + " characters.");
        }
    }

    public static ClientAddressProperties defaults() {
        return new ClientAddressProperties(null, null);
    }
}

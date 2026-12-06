package si.um.feri.dotaops.backend.common.security;

import java.net.InetAddress;
import java.net.UnknownHostException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.config.properties.ClientAddressProperties;

/**
 * The client address that the per-address rate limits count. {@code X-Forwarded-For} and {@code X-Real-IP} are read
 * only when the request comes from a trusted proxy ({@code dotaops.client-address.trusted-proxies}); otherwise a client
 * could pick any address it likes. The forwarded chain is read from the right: each trusted hop is skipped and the
 * first address that is not a trusted proxy is the client. A frontend server whose address is not fixed instead
 * names the visitor in {@code X-DotaOps-Client-IP}, which counts only with the shared proxy key. Only IP literals are
 * accepted, so nothing here does a DNS lookup.
 */
@Component
public class ClientIpAddressResolver {

    private static final String UNKNOWN_CLIENT_IP = "unknown";
    private static final String OCTET = "(25[0-5]|2[0-4]\\d|1\\d\\d|[1-9]?\\d)";
    private static final Pattern IPV4 = Pattern.compile(OCTET + "(\\." + OCTET + "){3}");
    // Starts with a hex digit or a colon and holds a colon: the JDK then parses it as an IPv6 literal or rejects it,
    // without a lookup.
    private static final Pattern IPV6 = Pattern.compile("(?=[0-9A-Fa-f:.]*:)[0-9A-Fa-f:][0-9A-Fa-f:.]*");

    static final String PROXY_KEY_HEADER = "X-DotaOps-Proxy-Key";
    static final String CLIENT_IP_HEADER = "X-DotaOps-Client-IP";

    private final List<AddressRange> trustedProxies;
    private final byte[] proxyKey;

    /** Trusts loopback only. */
    public ClientIpAddressResolver() {
        this(ClientAddressProperties.defaults());
    }

    @Autowired
    public ClientIpAddressResolver(ClientAddressProperties properties) {
        this.trustedProxies = properties.trustedProxies().stream()
                .map(AddressRange::parse)
                .toList();
        this.proxyKey = properties.proxyKey() == null ? null : properties.proxyKey().getBytes(StandardCharsets.UTF_8);
    }

    public String resolve(HttpServletRequest request) {
        Optional<InetAddress> namedByFrontend = visitorNamedByFrontend(request);
        if (namedByFrontend.isPresent()) {
            return namedByFrontend.get().getHostAddress();
        }

        String remoteAddress = request.getRemoteAddr();
        Optional<InetAddress> remote = parseLiteral(remoteAddress);
        if (remote.isEmpty()) {
            return StringUtils.hasText(remoteAddress) ? remoteAddress.trim() : UNKNOWN_CLIENT_IP;
        }
        if (!isTrustedProxy(remote.get())) {
            return remote.get().getHostAddress();
        }

        List<String> chain = forwardedChain(request);
        InetAddress client = remote.get();
        for (int index = chain.size() - 1; index >= 0; index--) {
            Optional<InetAddress> hop = parseLiteral(chain.get(index));
            if (hop.isEmpty()) {
                // A trusted proxy did not write this entry, so nothing to its left can be trusted either.
                break;
            }
            client = hop.get();
            if (!isTrustedProxy(client)) {
                break;
            }
        }
        return client.getHostAddress();
    }

    /** The visitor the frontend server named, when the request carries the configured proxy key. */
    private Optional<InetAddress> visitorNamedByFrontend(HttpServletRequest request) {
        String presentedKey = request.getHeader(PROXY_KEY_HEADER);
        if (proxyKey == null || presentedKey == null) {
            return Optional.empty();
        }
        if (!MessageDigest.isEqual(proxyKey, presentedKey.trim().getBytes(StandardCharsets.UTF_8))) {
            return Optional.empty();
        }
        return parseLiteral(request.getHeader(CLIENT_IP_HEADER));
    }

    /** Every {@code X-Forwarded-For} entry in order (left = farthest), or {@code X-Real-IP} when there is none. */
    private List<String> forwardedChain(HttpServletRequest request) {
        List<String> chain = new ArrayList<>();
        for (String header : Collections.list(request.getHeaders("X-Forwarded-For"))) {
            for (String entry : header.split(",")) {
                if (StringUtils.hasText(entry)) {
                    chain.add(entry.trim());
                }
            }
        }
        if (chain.isEmpty()) {
            String realIp = request.getHeader("X-Real-IP");
            if (StringUtils.hasText(realIp)) {
                chain.add(realIp.trim());
            }
        }
        return chain;
    }

    private boolean isTrustedProxy(InetAddress address) {
        return trustedProxies.stream().anyMatch(range -> range.contains(address));
    }

    /** An IPv4 or IPv6 literal, optionally with a port ({@code 1.2.3.4:80}, {@code [::1]:80}); never a host name. */
    static Optional<InetAddress> parseLiteral(String value) {
        if (!StringUtils.hasText(value)) {
            return Optional.empty();
        }
        String text = value.trim();
        if (text.startsWith("[")) {
            int end = text.indexOf(']');
            if (end < 0) {
                return Optional.empty();
            }
            text = text.substring(1, end);
        } else if (text.indexOf(':') > 0 && text.indexOf(':') == text.lastIndexOf(':')) {
            text = text.substring(0, text.indexOf(':'));
        }
        if (!IPV4.matcher(text).matches() && !IPV6.matcher(text).matches()) {
            return Optional.empty();
        }
        try {
            return Optional.of(InetAddress.getByName(text));
        } catch (UnknownHostException exception) {
            return Optional.empty();
        }
    }

    private record AddressRange(byte[] network, int prefixLength) {

        static AddressRange parse(String text) {
            String[] parts = text.trim().split("/", 2);
            InetAddress address = parseLiteral(parts[0])
                    .orElseThrow(() -> new IllegalArgumentException("Not an IP address or CIDR range: " + text));
            byte[] network = address.getAddress();
            int maxPrefix = network.length * 8;
            int prefixLength;
            try {
                prefixLength = parts.length == 2 ? Integer.parseInt(parts[1].trim()) : maxPrefix;
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("Not an IP address or CIDR range: " + text);
            }
            if (prefixLength < 0 || prefixLength > maxPrefix) {
                throw new IllegalArgumentException("Not an IP address or CIDR range: " + text);
            }
            return new AddressRange(network, prefixLength);
        }

        boolean contains(InetAddress address) {
            byte[] candidate = address.getAddress();
            if (candidate.length != network.length) {
                return false;
            }
            int fullBytes = prefixLength / 8;
            for (int index = 0; index < fullBytes; index++) {
                if (candidate[index] != network[index]) {
                    return false;
                }
            }
            int remainingBits = prefixLength % 8;
            if (remainingBits == 0) {
                return true;
            }
            int mask = 0xFF << (8 - remainingBits) & 0xFF;
            return (candidate[fullBytes] & mask) == (network[fullBytes] & mask);
        }
    }
}

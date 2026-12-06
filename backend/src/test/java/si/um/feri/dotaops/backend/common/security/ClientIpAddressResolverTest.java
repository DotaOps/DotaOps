package si.um.feri.dotaops.backend.common.security;

import java.util.List;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import si.um.feri.dotaops.backend.config.properties.ClientAddressProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ClientIpAddressResolverTest {

    private static final String PROXY_KEY = "test-proxy-key-aaaaaaaaaaaaaaaaaaaaaaaaaa";

    private final ClientIpAddressResolver resolver = new ClientIpAddressResolver();

    @Test
    void fromATrustedProxyTheRightmostForwardedAddressIsTheClient() {
        MockHttpServletRequest request = request("127.0.0.1");
        request.addHeader("X-Forwarded-For", "198.51.100.10, 203.0.113.20");

        // The left entry came from the client itself; only the one the proxy added counts.
        assertThat(resolver.resolve(request)).isEqualTo("203.0.113.20");
    }

    @Test
    void forwardedHeadersFromAnyOtherAddressAreIgnored() {
        MockHttpServletRequest forwarded = request("203.0.113.5");
        forwarded.addHeader("X-Forwarded-For", "198.51.100.10");
        MockHttpServletRequest realIp = request("203.0.113.5");
        realIp.addHeader("X-Real-IP", "198.51.100.10");

        assertThat(resolver.resolve(forwarded)).isEqualTo("203.0.113.5");
        assertThat(resolver.resolve(realIp)).isEqualTo("203.0.113.5");
    }

    @Test
    void trustedHopsAreSkippedFromTheRight() {
        ClientIpAddressResolver behindTwoProxies = new ClientIpAddressResolver(
                new ClientAddressProperties(List.of("127.0.0.0/8", "10.0.0.0/8"), null));
        MockHttpServletRequest request = request("127.0.0.1");
        request.addHeader("X-Forwarded-For", "192.0.2.1, 198.51.100.7, 10.1.2.3");

        assertThat(behindTwoProxies.resolve(request)).isEqualTo("198.51.100.7");
    }

    @Test
    void everyForwardedForHeaderIsReadInOrder() {
        MockHttpServletRequest request = request("127.0.0.1");
        request.addHeader("X-Forwarded-For", "192.0.2.1");
        request.addHeader("X-Forwarded-For", "198.51.100.8");

        assertThat(resolver.resolve(request)).isEqualTo("198.51.100.8");
    }

    @Test
    void realIpCountsOnlyWithoutForwardedFor() {
        MockHttpServletRequest realIpOnly = request("127.0.0.1");
        realIpOnly.addHeader("X-Real-IP", "198.51.100.9");
        MockHttpServletRequest both = request("127.0.0.1");
        both.addHeader("X-Real-IP", "198.51.100.9");
        both.addHeader("X-Forwarded-For", "203.0.113.30");

        assertThat(resolver.resolve(realIpOnly)).isEqualTo("198.51.100.9");
        assertThat(resolver.resolve(both)).isEqualTo("203.0.113.30");
    }

    @Test
    void anEntryThatIsNotAnAddressEndsTheChain() {
        ClientIpAddressResolver behindTwoProxies = new ClientIpAddressResolver(
                new ClientAddressProperties(List.of("127.0.0.0/8", "10.0.0.0/8"), null));
        MockHttpServletRequest request = request("127.0.0.1");
        request.addHeader("X-Forwarded-For", "203.0.113.40, evil.example, 10.0.0.1");

        // Host names are never looked up; the last trusted hop is the best known address.
        assertThat(behindTwoProxies.resolve(request)).isEqualTo("10.0.0.1");
    }

    @Test
    void portsAndIpv6AreUnderstood() {
        MockHttpServletRequest ipv4WithPort = request("127.0.0.1");
        ipv4WithPort.addHeader("X-Forwarded-For", "203.0.113.9:5000");
        MockHttpServletRequest ipv6WithPort = request("0:0:0:0:0:0:0:1");
        ipv6WithPort.addHeader("X-Forwarded-For", "[2001:db8::1]:443");

        assertThat(resolver.resolve(ipv4WithPort)).isEqualTo("203.0.113.9");
        assertThat(resolver.resolve(ipv6WithPort)).isEqualTo("2001:db8:0:0:0:0:0:1");
    }

    @Test
    void rangesMatchByPrefix() {
        ClientIpAddressResolver behindRange = new ClientIpAddressResolver(
                new ClientAddressProperties(List.of("192.168.4.0/22"), null));
        MockHttpServletRequest inside = request("192.168.7.255");
        inside.addHeader("X-Forwarded-For", "198.51.100.11");
        MockHttpServletRequest outside = request("192.168.8.1");
        outside.addHeader("X-Forwarded-For", "198.51.100.11");

        assertThat(behindRange.resolve(inside)).isEqualTo("198.51.100.11");
        assertThat(behindRange.resolve(outside)).isEqualTo("192.168.8.1");
    }

    @Test
    void fallsBackToRemoteAddress() {
        assertThat(resolver.resolve(request("127.0.0.1"))).isEqualTo("127.0.0.1");
    }

    @Test
    void theFrontendNamesTheVisitorOnlyWithTheProxyKey() {
        ClientIpAddressResolver withKey = new ClientIpAddressResolver(new ClientAddressProperties(null, PROXY_KEY));
        MockHttpServletRequest withTheKey = request("203.0.113.60");
        withTheKey.addHeader("X-DotaOps-Proxy-Key", PROXY_KEY);
        withTheKey.addHeader("X-DotaOps-Client-IP", "198.51.100.12");
        MockHttpServletRequest wrongKey = request("203.0.113.60");
        wrongKey.addHeader("X-DotaOps-Proxy-Key", PROXY_KEY.replace('a', 'b'));
        wrongKey.addHeader("X-DotaOps-Client-IP", "198.51.100.12");
        MockHttpServletRequest noKey = request("203.0.113.60");
        noKey.addHeader("X-DotaOps-Client-IP", "198.51.100.12");

        assertThat(withKey.resolve(withTheKey)).isEqualTo("198.51.100.12");
        assertThat(withKey.resolve(wrongKey)).isEqualTo("203.0.113.60");
        assertThat(withKey.resolve(noKey)).isEqualTo("203.0.113.60");
        // Without a configured key the header means nothing, whatever key a request presents.
        assertThat(resolver.resolve(withTheKey)).isEqualTo("203.0.113.60");
    }

    @Test
    void aShortProxyKeyStopsTheStart() {
        assertThatThrownBy(() -> new ClientAddressProperties(null, "too-short"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThat(new ClientAddressProperties(null, " ").proxyKey()).isNull();
    }

    @Test
    void anInvalidTrustedProxyStopsTheStart() {
        assertThatThrownBy(() -> new ClientIpAddressResolver(
                new ClientAddressProperties(List.of("proxy.example"), null)))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new ClientIpAddressResolver(
                new ClientAddressProperties(List.of("10.0.0.0/33"), null)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void anEmptyListMeansLoopbackOnly() {
        assertThat(new ClientAddressProperties(List.of(" "), null).trustedProxies())
                .isEqualTo(ClientAddressProperties.DEFAULT_TRUSTED_PROXIES);
    }

    private static MockHttpServletRequest request(String remoteAddress) {
        MockHttpServletRequest request = new MockHttpServletRequest();
        request.setRemoteAddr(remoteAddress);
        return request;
    }
}

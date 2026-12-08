package si.um.feri.dotaops.backend.common.observability;

import java.time.Duration;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.access.intercept.RequestAuthorizationContext;

import si.um.feri.dotaops.backend.config.properties.ObservabilityProperties;

import static org.assertj.core.api.Assertions.assertThat;

class MetricsScrapeAuthorizationTest {

    private static final String TOKEN = "scrape-token-0123456789abcdef";

    @Test
    void theConfiguredBearerTokenIsAllowed() {
        MetricsScrapeAuthorization authorization = authorization(TOKEN);

        assertThat(allowed(authorization, "Bearer " + TOKEN)).isTrue();
    }

    @Test
    void aMissingWrongOrDifferentlyShapedCredentialIsDenied() {
        MetricsScrapeAuthorization authorization = authorization(TOKEN);

        assertThat(allowed(authorization, null)).isFalse();
        assertThat(allowed(authorization, "Bearer wrong-token")).isFalse();
        assertThat(allowed(authorization, "Bearer " + TOKEN + "x")).isFalse();
        assertThat(allowed(authorization, TOKEN)).isFalse();
        assertThat(allowed(authorization, "Basic " + TOKEN)).isFalse();
    }

    @Test
    void withoutAConfiguredTokenNobodyMayScrape() {
        MetricsScrapeAuthorization authorization = authorization("");

        assertThat(allowed(authorization, "Bearer ")).isFalse();
        assertThat(allowed(authorization, "Bearer anything")).isFalse();
        assertThat(allowed(authorization(null), "Bearer null")).isFalse();
    }

    private static MetricsScrapeAuthorization authorization(String token) {
        return new MetricsScrapeAuthorization(new ObservabilityProperties(token, Duration.ofSeconds(15)));
    }

    private static boolean allowed(MetricsScrapeAuthorization authorization, String header) {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/actuator/prometheus");
        if (header != null) {
            request.addHeader("Authorization", header);
        }
        return authorization.authorize(() -> null, new RequestAuthorizationContext(request)).isGranted();
    }
}

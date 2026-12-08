package si.um.feri.dotaops.backend.config;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.availability.AvailabilityChangeEvent;
import org.springframework.boot.availability.LivenessState;
import org.springframework.boot.availability.ReadinessState;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.ApplicationContext;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Health groups, the protected Prometheus endpoint and frontend error reports (46. Uvedi observability, health,
 * metrics in SLO, #184). The database-dependent parts (readiness going down, queue gauge values, correlation through
 * the workers) are in ObservabilityIntegrationTest.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("test")
@ContextConfiguration(initializers = MainObservabilitySettings.class)
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "dotaops.observability.metrics-scrape-token=" + ObservabilityEndpointsTest.SCRAPE_TOKEN,
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE,
        "dotaops.steam.session.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.steam.session.ttl=1h"
})
class ObservabilityEndpointsTest {

    static final String SCRAPE_TOKEN = "test-scrape-token-0123456789";

    private static final String VALID_REPORT = """
            {"kind":"error","message":"TypeError: x is undefined","stack":"at a (https://app.test/a.js:1:2)",
             "path":"/teams/7","release":"2026.12.1"}
            """;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private ApplicationContext context;

    @Test
    void livenessAndReadinessArePublicGroups() throws Exception {
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
        mockMvc.perform(get("/actuator/health/readiness/db"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aBackendThatRefusesTrafficIsAliveButNotReady() throws Exception {
        AvailabilityChangeEvent.publish(context, ReadinessState.REFUSING_TRAFFIC);
        try {
            mockMvc.perform(get("/actuator/health/readiness"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("OUT_OF_SERVICE"));
            mockMvc.perform(get("/api/health"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("unavailable"));
            mockMvc.perform(get("/actuator/health/liveness"))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.status").value("UP"));
        } finally {
            AvailabilityChangeEvent.publish(context, ReadinessState.ACCEPTING_TRAFFIC);
        }
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("ok"));
    }

    @Test
    void aBrokenBackendFailsLivenessWhileReadinessOnlyFollowsTraffic() throws Exception {
        AvailabilityChangeEvent.publish(context, LivenessState.BROKEN);
        try {
            mockMvc.perform(get("/actuator/health/liveness"))
                    .andExpect(status().isServiceUnavailable())
                    .andExpect(jsonPath("$.status").value("DOWN"));
            mockMvc.perform(get("/actuator/health/readiness"))
                    .andExpect(status().isOk());
        } finally {
            AvailabilityChangeEvent.publish(context, LivenessState.CORRECT);
        }
    }

    @Test
    void healthDoesNotShowComponentDetailsToAnonymousCallers() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(jsonPath("$.components").doesNotExist())
                .andExpect(jsonPath("$.details").doesNotExist());
    }

    @Test
    void prometheusNeedsTheScrapeToken() throws Exception {
        mockMvc.perform(get("/actuator/prometheus"))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer wrong-token"))
                .andExpect(status().isUnauthorized());
        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + SupabaseJwtTestSupport.SECRET))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theScraperReadsTheDashboardMetrics() throws Exception {
        mockMvc.perform(get("/api/health")).andExpect(status().isOk());

        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + SCRAPE_TOKEN))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("http_server_requests_seconds_bucket")))
                .andExpect(content().string(containsString("application=\"dotaops-backend\"")))
                .andExpect(content().string(containsString("hikaricp_connections_pending")))
                .andExpect(content().string(containsString("dotaops_imports_queue")))
                .andExpect(content().string(containsString("dotaops_notifications_outbox")))
                .andExpect(content().string(not(containsString(SCRAPE_TOKEN))));
    }

    @Test
    void otherActuatorEndpointsStayClosed() throws Exception {
        mockMvc.perform(get("/actuator/env").header("Authorization", "Bearer " + SCRAPE_TOKEN))
                .andExpect(status().is4xxClientError());
        mockMvc.perform(get("/actuator/metrics").header("Authorization", "Bearer " + SCRAPE_TOKEN))
                .andExpect(status().is4xxClientError());
    }

    @Test
    void aFrontendErrorReportIsAcceptedWithoutLogin() throws Exception {
        mockMvc.perform(post("/api/client-errors")
                        .with(from("198.51.100.10"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REPORT))
                .andExpect(status().isAccepted());

        mockMvc.perform(get("/actuator/prometheus").header("Authorization", "Bearer " + SCRAPE_TOKEN))
                .andExpect(content().string(containsString("dotaops_frontend_errors_total{application=\"dotaops-backend\",kind=\"error\"}")));
    }

    @Test
    void aMalformedReportIsRejected() throws Exception {
        mockMvc.perform(post("/api/client-errors")
                        .with(from("198.51.100.11"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"keylogger\",\"message\":\"x\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/client-errors")
                        .with(from("198.51.100.11"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"error\",\"message\":\"" + "x".repeat(2001) + "\"}"))
                .andExpect(status().isBadRequest());
        mockMvc.perform(post("/api/client-errors")
                        .with(from("198.51.100.11"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"kind\":\"error\",\"message\":\"x\",\"release\":\"1.0; rm -rf\"}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void oneAddressMaySendThirtyReportsInTenMinutes() throws Exception {
        for (int i = 0; i < 30; i++) {
            mockMvc.perform(post("/api/client-errors")
                            .with(from("198.51.100.12"))
                            .contentType(MediaType.APPLICATION_JSON)
                            .content(VALID_REPORT))
                    .andExpect(status().isAccepted());
        }
        mockMvc.perform(post("/api/client-errors")
                        .with(from("198.51.100.12"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REPORT))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"));
        mockMvc.perform(post("/api/client-errors")
                        .with(from("198.51.100.13"))
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(VALID_REPORT))
                .andExpect(status().isAccepted());
    }

    private static RequestPostProcessor from(String address) {
        return request -> {
            request.setRemoteAddr(address);
            return request;
        };
    }
}

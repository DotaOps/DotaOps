package si.um.feri.dotaops.backend.common.security;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.analytics.service.AnalyticsQueryService;
import si.um.feri.dotaops.backend.auth.repository.AuthenticatedProfileRepository;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** The public API's per-IP rate limit (security model section 12, rule 9), here lowered to three requests a minute. */
@SpringBootTest(classes = {BackendApplication.class, PublicApiRateLimitTest.PublicApiRateLimitTestConfig.class})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "dotaops.public-api.requests-per-minute=3",
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE,
        "dotaops.steam.session.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.steam.session.ttl=1h"
})
class PublicApiRateLimitTest {

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AnalyticsQueryService analyticsQueryService;

    @Autowired
    private AuthenticatedProfileRepository authenticatedProfileRepository;

    @BeforeEach
    void setUp() {
        Mockito.reset(analyticsQueryService, authenticatedProfileRepository);
        when(authenticatedProfileRepository.findByAuthUserId(any())).thenReturn(Optional.empty());
        when(analyticsQueryService.heroMetrics(any())).thenReturn(List.of());
    }

    @Test
    void fourthRequestInAMinuteFromOneAddressIsRejectedBeforeTheQuery() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get("/api/public/analytics/heroes").header("X-Forwarded-For", "203.0.113.7"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/public/analytics/heroes").header("X-Forwarded-For", "203.0.113.7"))
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value("RATE_LIMITED"))
                .andExpect(jsonPath("$.message").value("Too many requests from this IP address. Try again in a minute."));
        verify(analyticsQueryService, times(3)).heroMetrics(any());

        // Another address has its own budget.
        mockMvc.perform(get("/api/public/analytics/heroes").header("X-Forwarded-For", "203.0.113.8"))
                .andExpect(status().isOk());
    }

    @Test
    void aClientCannotPickANewAddressWithForwardedHeaders() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get("/api/public/analytics/heroes")
                            .header("X-Forwarded-For", "198.51.100." + i)
                            .with(request -> {
                                request.setRemoteAddr("203.0.113.50");
                                return request;
                            }))
                    .andExpect(status().isOk());
        }

        // The request does not come from a trusted proxy, so the header is ignored and the address is still spent.
        mockMvc.perform(get("/api/public/analytics/heroes")
                        .header("X-Forwarded-For", "198.51.100.99")
                        .with(request -> {
                            request.setRemoteAddr("203.0.113.50");
                            return request;
                        }))
                .andExpect(status().isTooManyRequests());
    }

    @Test
    void limitCoversEveryPublicPath() throws Exception {
        for (int i = 0; i < 3; i++) {
            mockMvc.perform(get("/api/public/analytics/heroes").header("X-Forwarded-For", "203.0.113.9"))
                    .andExpect(status().isOk());
        }

        mockMvc.perform(get("/api/public/tournaments").header("X-Forwarded-For", "203.0.113.9"))
                .andExpect(status().isTooManyRequests());
        mockMvc.perform(get("/api/public/analytics/players").header("X-Forwarded-For", "203.0.113.9"))
                .andExpect(status().isTooManyRequests());
        verify(analyticsQueryService, never()).playerMetrics(any());
    }

    @TestConfiguration
    static class PublicApiRateLimitTestConfig {

        /** A fixed clock, so the four requests never straddle a minute boundary. */
        @Bean
        @Primary
        RequestRateLimiter fixedClockRequestRateLimiter() {
            return new RequestRateLimiter(Clock.fixed(Instant.parse("2026-12-06T12:00:30Z"), ZoneOffset.UTC));
        }

        @Bean
        @Primary
        AnalyticsQueryService analyticsQueryService() {
            return Mockito.mock(AnalyticsQueryService.class);
        }

        @Bean
        @Primary
        AuthenticatedProfileRepository authenticatedProfileRepository() {
            return Mockito.mock(AuthenticatedProfileRepository.class);
        }
    }
}

package si.um.feri.dotaops.backend.integration;

import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

import jakarta.servlet.http.Cookie;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.HttpHeaders;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.auth.steam.domain.SteamAuthResult;
import si.um.feri.dotaops.backend.auth.steam.service.SteamSessionTokenService;
import si.um.feri.dotaops.backend.common.error.RateLimitExceededException;
import si.um.feri.dotaops.backend.common.security.PostgresRateLimitCounterStore;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * #147 against Postgres: logout revokes the Steam session, cookie writes need an allowed origin, a spoofed
 * {@code X-Forwarded-For} does not escape the limit, and two backend instances share one count.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE,
        "dotaops.steam.session.jwt-secret=" + SteamSessionSecurityIntegrationTest.STEAM_SECRET,
        "dotaops.cors.allowed-origin-patterns=http://localhost:3000"
})
class SteamSessionSecurityIntegrationTest extends PostgresIntegrationTestSupport {

    static final String STEAM_SECRET = "steam-session-integration-secret-0123456789";
    private static final String ALLOWED_ORIGIN = "http://localhost:3000";
    private static final int STEAM_LOGIN_LIMIT = 20;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private SteamSessionTokenService tokenService;

    private UUID profileId;

    @BeforeEach
    void seedSteamPlayer() {
        profileId = upsertProfile(UUID.randomUUID(), "player");
    }

    @Test
    void anOldCookieIsUnauthorizedAfterLogout() throws Exception {
        Cookie cookie = sessionCookie();
        Cookie copy = new Cookie(cookie.getName(), cookie.getValue());
        mockMvc.perform(get("/api/me/profile").cookie(cookie)).andExpect(status().isOk());

        mockMvc.perform(post("/api/auth/steam/logout").cookie(cookie).header(HttpHeaders.ORIGIN, ALLOWED_ORIGIN))
                .andExpect(status().isOk());

        mockMvc.perform(get("/api/me/profile").cookie(copy))
                .andExpect(status().isUnauthorized())
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
        assertThat(jdbcTemplate.queryForObject(
                "select count(*) from private.steam_session_revocations where profile_id = ?",
                Integer.class,
                profileId)).isOne();
    }

    @Test
    void aCrossOriginCookieWriteIsRefusedAndRevokesNothing() throws Exception {
        Cookie cookie = sessionCookie();

        mockMvc.perform(post("/api/auth/steam/logout")
                        .cookie(cookie)
                        .header(HttpHeaders.ORIGIN, "https://attacker.example"))
                .andExpect(status().isForbidden());

        mockMvc.perform(get("/api/me/profile").cookie(cookie)).andExpect(status().isOk());
    }

    /** The request comes from an untrusted address, so its X-Forwarded-For is ignored and every request counts. */
    @Test
    void aSpoofedForwardedForIsStillRateLimited() throws Exception {
        String clientAddress = randomTestNetAddress();
        for (int attempt = 1; attempt <= STEAM_LOGIN_LIMIT + 1; attempt++) {
            int forgedOctet = attempt;
            var response = mockMvc.perform(get("/api/auth/steam/login")
                            .with(request -> {
                                request.setRemoteAddr(clientAddress);
                                return request;
                            })
                            .header("X-Forwarded-For", "198.51.100." + forgedOctet))
                    .andReturn()
                    .getResponse();
            if (attempt <= STEAM_LOGIN_LIMIT) {
                assertThat(response.getStatus()).as("attempt %d", attempt).isEqualTo(302);
            } else {
                assertThat(response.getStatus()).isEqualTo(429);
                assertThat(response.getContentAsString()).contains("\"code\":\"RATE_LIMITED\"");
            }
        }
    }

    /** Two backend instances on one database share the count. */
    @Test
    void twoLimiterInstancesShareTheCount() {
        RequestRateLimiter first = new RequestRateLimiter(new PostgresRateLimitCounterStore(jdbcTemplate));
        RequestRateLimiter second = new RequestRateLimiter(new PostgresRateLimitCounterStore(jdbcTemplate));
        String clientAddress = randomTestNetAddress();

        for (int attempt = 1; attempt <= STEAM_LOGIN_LIMIT; attempt++) {
            (attempt % 2 == 0 ? first : second).checkSteamLogin(clientAddress);
        }

        assertThatThrownBy(() -> first.checkSteamLogin(clientAddress)).isInstanceOf(RateLimitExceededException.class);
        assertThatThrownBy(() -> second.checkSteamLogin(clientAddress)).isInstanceOf(RateLimitExceededException.class);
    }

    private Cookie sessionCookie() {
        String token = tokenService.createToken(new SteamAuthResult(
                uniqueSteamId64(), profileId, null, false, false, "Steam Player", null, null, null));
        return new Cookie("dotaops_steam_session", token);
    }

    /** A random address in 2001:db8::/32, the documentation range, so reruns on one database never share a count. */
    private static String randomTestNetAddress() {
        ThreadLocalRandom random = ThreadLocalRandom.current();
        return "2001:db8:%x:%x::1".formatted(random.nextInt(0x10000), random.nextInt(0x10000));
    }
}

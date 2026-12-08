package si.um.feri.dotaops.backend.analytics.web;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedProfile;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.repository.AuthenticatedProfileRepository;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;

/**
 * 22. Uskladi analytics filtre, URL in authorization: every analytics route answers an invalid filter the same way,
 * 400 VALIDATION_FAILED naming the parameter, before any data is read. An invalid combination (from not before to,
 * camelCase and snake_case spellings that disagree) is 400 BAD_REQUEST. Neither answer carries data.
 */
@SpringBootTest(classes = {BackendApplication.class, AnalyticsFilterContractTest.Config.class})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.flyway.enabled=false",
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE,
        "dotaops.steam.session.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.steam.session.ttl=1h"
})
class AnalyticsFilterContractTest {

    private static final UUID PLAYER_AUTH = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ADMIN_AUTH = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String ID = "33333333-3333-4333-8333-333333333333";
    private static final String OTHER_ID = "44444444-4444-4444-8444-444444444444";
    private static final ObjectMapper JSON = new ObjectMapper();

    /** Analytics routes that take the shared filters, with the role that passes their role gate. */
    private static final Map<String, UUID> ROUTES = Map.ofEntries(
            Map.entry("/api/me/analytics", PLAYER_AUTH),
            Map.entry("/api/me/analytics/heroes", PLAYER_AUTH),
            Map.entry("/api/me/analytics/progress", PLAYER_AUTH),
            Map.entry("/api/me/analytics/insights", PLAYER_AUTH),
            Map.entry("/api/me/analytics/snapshot", PLAYER_AUTH),
            Map.entry("/api/me/analytics/form", PLAYER_AUTH),
            Map.entry("/api/me/analytics/heroes/" + ID + "/mastery", PLAYER_AUTH),
            Map.entry("/api/me/analytics/heroes/v2", PLAYER_AUTH),
            Map.entry("/api/teams/" + ID + "/analytics", PLAYER_AUTH),
            Map.entry("/api/analytics/compare/teams?teamAId=" + ID + "&teamBId=" + OTHER_ID, PLAYER_AUTH),
            Map.entry("/api/analytics/compare/players?profileAId=" + ID + "&profileBId=" + OTHER_ID, PLAYER_AUTH),
            Map.entry("/api/organizer/analytics", ADMIN_AUTH),
            Map.entry("/api/public/analytics/players", PLAYER_AUTH),
            Map.entry("/api/public/analytics/teams", PLAYER_AUTH),
            Map.entry("/api/public/analytics/heroes", PLAYER_AUTH));

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthenticatedProfileRepository authenticatedProfileRepository;

    @BeforeEach
    void setUp() {
        Mockito.reset(authenticatedProfileRepository);
        when(authenticatedProfileRepository.findByAuthUserId(PLAYER_AUTH)).thenReturn(Optional.of(
                new AuthenticatedProfile(UUID.randomUUID(), PLAYER_AUTH, "Player", ProfileRole.PLAYER)));
        when(authenticatedProfileRepository.findByAuthUserId(ADMIN_AUTH)).thenReturn(Optional.of(
                new AuthenticatedProfile(UUID.randomUUID(), ADMIN_AUTH, "Admin", ProfileRole.ADMIN)));
    }

    @Test
    void aMalformedFilterIsAFieldValidationErrorOnEveryRoute() throws Exception {
        List<String> problems = new ArrayList<>();
        Map<String, String> invalid = Map.of(
                "teamId", "not-a-uuid",
                "tournamentId", "42",
                "from", "yesterday");

        for (Map.Entry<String, UUID> route : ROUTES.entrySet()) {
            for (Map.Entry<String, String> parameter : invalid.entrySet()) {
                if (parameter.getKey().equals("teamId") && (route.getKey().startsWith("/api/teams/")
                        || route.getKey().startsWith("/api/analytics/compare/teams"))) {
                    continue; // the team is the path variable, or Team Compare takes no teamId filter
                }
                String uri = route.getKey() + (route.getKey().contains("?") ? "&" : "?")
                        + parameter.getKey() + "=" + parameter.getValue();
                MockHttpServletResponse response = perform(uri, route.getValue());
                JsonNode body = JSON.readTree(response.getContentAsString());
                if (response.getStatus() != 400
                        || !"VALIDATION_FAILED".equals(body.path("code").asText())
                        || !parameter.getKey().equals(body.path("errors").path(0).path("field").asText())
                        || body.has("data")) {
                    problems.add(uri + " -> " + response.getStatus() + " " + response.getContentAsString());
                }
            }
        }

        assertThat(problems).isEmpty();
    }

    @Test
    void anInvalidCombinationIsABadRequestOnEveryRoute() throws Exception {
        List<String> problems = new ArrayList<>();
        String now = Instant.parse("2026-12-01T00:00:00Z").toString();

        for (Map.Entry<String, UUID> route : ROUTES.entrySet()) {
            String separator = route.getKey().contains("?") ? "&" : "?";
            for (String query : List.of(
                    "from=" + now + "&to=" + now,
                    "tournamentId=" + ID + "&tournament_id=" + UUID.randomUUID())) {
                String uri = route.getKey() + separator + query;
                MockHttpServletResponse response = perform(uri, route.getValue());
                JsonNode body = JSON.readTree(response.getContentAsString());
                if (response.getStatus() != 400 || !"BAD_REQUEST".equals(body.path("code").asText())
                        || body.has("data")) {
                    problems.add(uri + " -> " + response.getStatus() + " " + response.getContentAsString());
                }
            }
        }

        assertThat(problems).isEmpty();
    }

    @Test
    void personalAnalyticsRefuseAnotherProfileWithoutData() throws Exception {
        for (String route : List.of("/api/me/analytics/snapshot", "/api/me/analytics/form", "/api/me/analytics",
                "/api/me/analytics/heroes/v2")) {
            MockHttpServletResponse response = perform(route + "?profileId=" + UUID.randomUUID(), PLAYER_AUTH);
            JsonNode body = JSON.readTree(response.getContentAsString());

            assertThat(response.getStatus()).as(route).isEqualTo(403);
            assertThat(body.path("code").asText()).as(route).isEqualTo("FORBIDDEN");
            assertThat(body.has("data")).as(route).isFalse();
        }
    }

    private MockHttpServletResponse perform(String uri, UUID authUserId) throws Exception {
        return mockMvc.perform(get(uri)
                        .header("Authorization", "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now())))
                .andReturn()
                .getResponse();
    }

    @TestConfiguration
    static class Config {

        @Bean
        @Primary
        AuthenticatedProfileRepository authenticatedProfileRepository() {
            return Mockito.mock(AuthenticatedProfileRepository.class);
        }
    }
}

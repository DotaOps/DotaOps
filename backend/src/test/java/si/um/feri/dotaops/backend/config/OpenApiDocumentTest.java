package si.um.feri.dotaops.backend.config;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.databind.node.ObjectNode;
import io.swagger.v3.core.util.Json;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.Mockito;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.domain.AuthenticatedProfile;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.repository.AuthenticatedProfileRepository;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.common.api.DeprecatedRouteFilter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.request;

/**
 * #182: the OpenAPI document is generated from the running backend and must equal {@code docs/api/openapi.json}.
 *
 * <p>To refresh the committed file after an API change, run:
 * {@code ./mvnw test -Dspring.profiles.active=test -Dtest=OpenApiDocumentTest -Dopenapi.update=true}
 *
 * <p>The other tests validate the document and check it against runtime behaviour: every route it calls public
 * answers an anonymous caller without 401, every protected route answers 401 with the documented error body, and a
 * player is refused (403) where the document does not list the player role.
 */
@SpringBootTest(classes = {BackendApplication.class, OpenApiDocumentTest.OpenApiDocumentTestConfig.class})
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "springdoc.api-docs.enabled=true",
        "spring.flyway.enabled=false",
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE,
        "dotaops.steam.session.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.steam.session.ttl=1h"
})
class OpenApiDocumentTest {

    static final Path COMMITTED = Path.of("..", "docs", "api", "openapi.json");
    static final Path GENERATED = Path.of("target", "openapi.json");

    private static final UUID AUTH_USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final String SAMPLE_ID = "00000000-0000-4000-8000-000000000000";
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{([^}]+)}");
    private static final Set<String> AREAS = Set.of("public", "auth", "me", "player", "organizer", "admin");

    /** Canonical routes of docs/api/tournament-match-api.md that the document must contain. */
    private static final List<String> CANONICAL = List.of(
            "GET /api/public/tournaments",
            "GET /api/public/tournaments/{tournamentIdOrSlug}",
            "GET /api/public/tournaments/{tournamentId}/teams",
            "GET /api/public/tournaments/{tournamentId}/groups",
            "GET /api/public/tournaments/{tournamentId}/standings",
            "GET /api/public/tournaments/{tournamentId}/matches",
            "GET /api/public/tournaments/{tournamentId}/bracket",
            "GET /api/public/tournaments/{tournamentId}/metrics",
            "GET /api/public/tournament-groups/{groupId}/standings",
            "GET /api/public/matches/{matchId}",
            "GET /api/public/games",
            "GET /api/public/games/{dotaMatchId}",
            "POST /api/tournaments/{tournamentId}/registrations",
            "POST /api/tournaments/{tournamentId}/registrations/{registrationId}/check-in",
            "GET /api/teams/{teamId}/tournament-registrations",
            "POST /api/organizer/tournaments",
            "POST /api/organizer/tournaments/{tournamentId}/bracket/generate",
            "POST /api/organizer/tournaments/{tournamentId}/bracket/reset",
            "PATCH /api/organizer/matches/{matchId}/result",
            "POST /api/organizer/matches/{matchId}/games");

    private static final ObjectMapper CANONICAL_JSON = new ObjectMapper()
            .enable(SerializationFeature.INDENT_OUTPUT)
            .enable(SerializationFeature.ORDER_MAP_ENTRIES_BY_KEYS);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private AuthenticatedProfileRepository authenticatedProfileRepository;

    @BeforeEach
    void setUp() {
        Mockito.reset(authenticatedProfileRepository);
        when(authenticatedProfileRepository.findByAuthUserId(AUTH_USER_ID)).thenReturn(Optional.of(
                new AuthenticatedProfile(PROFILE_ID, AUTH_USER_ID, "Player", ProfileRole.PLAYER)));
    }

    @Test
    void theCommittedDocumentMatchesTheBackend() throws Exception {
        String generated = generatedDocument();
        Files.createDirectories(GENERATED.getParent());
        Files.writeString(GENERATED, generated, StandardCharsets.UTF_8);

        if (Boolean.getBoolean("openapi.update")) {
            Files.writeString(COMMITTED, generated, StandardCharsets.UTF_8);
            return;
        }

        assertThat(Files.exists(COMMITTED))
                .as("docs/api/openapi.json is missing; generate it with -Dopenapi.update=true")
                .isTrue();
        String committed = Files.readString(COMMITTED, StandardCharsets.UTF_8).replace("\r\n", "\n");
        if (!committed.equals(generated)) {
            fail("docs/api/openapi.json differs from the backend's API. The generated document is in "
                    + "backend/target/openapi.json. If the change is intended, run: ./mvnw test "
                    + "-Dspring.profiles.active=test -Dtest=OpenApiDocumentTest -Dopenapi.update=true");
        }
    }

    @Test
    void theDocumentIsValidAndComplete() throws Exception {
        OpenAPI openApi = Json.mapper().readValue(generatedDocument(), OpenAPI.class);
        JsonNode tree = CANONICAL_JSON.readTree(generatedDocument());
        List<String> problems = new ArrayList<>();
        Set<String> operationIds = new HashSet<>();

        assertThat(openApi.getOpenapi()).startsWith("3.");
        assertThat(openApi.getPaths()).isNotEmpty();

        openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
            String name = method + " " + path;
            if (operation.getOperationId() == null || !operationIds.add(operation.getOperationId())) {
                problems.add(name + ": missing or repeated operationId " + operation.getOperationId());
            }
            if (operation.getTags() == null || operation.getTags().size() != 1
                    || !AREAS.contains(operation.getTags().getFirst())) {
                problems.add(name + ": needs exactly one area tag, has " + operation.getTags());
            }
            if (operation.getResponses() == null || operation.getResponses().keySet().stream()
                    .noneMatch(code -> code.startsWith("2"))) {
                problems.add(name + ": no success response");
            }
            if (isProtected(operation) && !operation.getResponses().containsKey("401")) {
                problems.add(name + ": protected but no 401 response");
            }
            Matcher variables = PATH_VARIABLE.matcher(path);
            while (variables.find()) {
                String variable = variables.group(1);
                boolean declared = operation.getParameters() != null && operation.getParameters().stream()
                        .anyMatch(parameter -> "path".equals(parameter.getIn())
                                && variable.equals(parameter.getName()));
                if (!declared) {
                    problems.add(name + ": path variable {" + variable + "} is not declared");
                }
            }
            if (path.startsWith("/api/public/") && isProtected(operation)) {
                problems.add(name + ": a /api/public route must not need a login");
            }
            if (path.startsWith("/api/admin/") && roles(operation).stream().anyMatch(role -> !role.equals("admin"))) {
                problems.add(name + ": an admin route allows " + roles(operation));
            }
        }));

        tree.findValues("$ref").forEach(ref -> {
            String pointer = ref.asText().replaceFirst("^#", "");
            if (tree.at(pointer).isMissingNode()) {
                problems.add("unresolved reference " + ref.asText());
            }
        });

        for (String route : CANONICAL) {
            String[] parts = route.split(" ", 2);
            PathItem item = openApi.getPaths().get(parts[1]);
            Operation operation = item == null ? null
                    : item.readOperationsMap().get(PathItem.HttpMethod.valueOf(parts[0]));
            if (operation == null) {
                problems.add("canonical route missing: " + route);
            } else if (Boolean.TRUE.equals(operation.getDeprecated())) {
                problems.add("canonical route marked deprecated: " + route);
            }
        }

        DeprecatedRouteFilter.ROUTES.forEach(route -> {
            boolean documentedDeprecated = openApi.getPaths().entrySet().stream()
                    .filter(entry -> matches(route.pattern(), entry.getKey()))
                    .map(entry -> entry.getValue().readOperationsMap().get(PathItem.HttpMethod.valueOf(
                            route.method().name())))
                    .anyMatch(operation -> operation != null && Boolean.TRUE.equals(operation.getDeprecated()));
            if (!documentedDeprecated) {
                problems.add("deprecated route not marked deprecated: " + route.method() + " " + route.pattern());
            }
        });

        assertThat(problems).isEmpty();
    }

    /**
     * Anonymous callers get through on every route the document calls public, and get the documented 401 everywhere
     * else. A player gets 403 where the document does not list the player role.
     */
    @Test
    void documentedAccessMatchesRuntimeBehaviour() throws Exception {
        OpenAPI openApi = Json.mapper().readValue(generatedDocument(), OpenAPI.class);
        List<String> mismatches = new ArrayList<>();
        String playerToken = "Bearer " + SupabaseJwtTestSupport.token(AUTH_USER_ID, Instant.now());

        for (Map.Entry<String, PathItem> entry : openApi.getPaths().entrySet()) {
            String uri = PATH_VARIABLE.matcher(entry.getKey()).replaceAll(SAMPLE_ID);
            for (Map.Entry<PathItem.HttpMethod, Operation> operationEntry
                    : entry.getValue().readOperationsMap().entrySet()) {
                String name = operationEntry.getKey() + " " + entry.getKey();
                Operation operation = operationEntry.getValue();
                if (isSideEffectingAnonymousRoute(name)) {
                    continue;
                }

                MockHttpServletResponse anonymous = perform(operationEntry.getKey(), uri, null);
                if (isProtected(operation)) {
                    if (anonymous.getStatus() != 401) {
                        mismatches.add(name + ": documented as protected, anonymous got " + anonymous.getStatus());
                    } else {
                        JsonNode body = CANONICAL_JSON.readTree(anonymous.getContentAsString());
                        if (!"UNAUTHORIZED".equals(body.path("code").asText()) || !body.has("timestamp")
                                || body.path("status").asInt() != 401) {
                            mismatches.add(name + ": 401 body is not the documented ApiErrorResponse: "
                                    + anonymous.getContentAsString());
                        }
                    }
                    if (!roles(operation).contains("player")) {
                        MockHttpServletResponse player = perform(operationEntry.getKey(), uri, playerToken);
                        if (player.getStatus() != 403) {
                            mismatches.add(name + ": documented without the player role, a player got "
                                    + player.getStatus());
                        }
                    }
                } else if (anonymous.getStatus() == 401 || anonymous.getStatus() == 403) {
                    mismatches.add(name + ": documented as public, anonymous got " + anonymous.getStatus());
                }
            }
        }

        assertThat(mismatches).isEmpty();
    }

    @Test
    void errorExamplesUseTheRuntimeErrorShape() throws Exception {
        JsonNode tree = CANONICAL_JSON.readTree(generatedDocument());
        JsonNode schema = tree.at("/components/schemas/ApiErrorResponse/properties");
        assertThat(schema.fieldNames()).toIterable()
                .containsExactlyInAnyOrder("timestamp", "status", "error", "code", "message", "path", "errors");
        List<String> required = new ArrayList<>();
        tree.at("/components/schemas/ApiErrorResponse/required").forEach(field -> required.add(field.asText()));
        assertThat(required).containsExactlyInAnyOrder("timestamp", "status", "error", "code", "message", "path");

        MockHttpServletResponse response = perform(PathItem.HttpMethod.GET, "/api/me/team/analytics", null);
        JsonNode runtime = CANONICAL_JSON.readTree(response.getContentAsString());
        JsonNode example = tree.at("/components/responses/Unauthorized/content/application~1json/examples/UNAUTHORIZED/value");
        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(runtime.fieldNames()).toIterable()
                .containsExactlyInAnyOrderElementsOf(() -> example.fieldNames());
        assertThat(runtime.path("code").asText()).isEqualTo(example.path("code").asText());
    }

    private String generatedDocument() throws Exception {
        String raw = mockMvc.perform(get("/v3/api-docs")).andReturn().getResponse().getContentAsString();
        JsonNode tree = CANONICAL_JSON.readTree(raw);
        return CANONICAL_JSON.writeValueAsString(sorted(tree)).replace("\r\n", "\n") + "\n";
    }

    private static JsonNode sorted(JsonNode node) {
        if (node.isObject()) {
            ObjectNode sorted = CANONICAL_JSON.createObjectNode();
            List<String> names = new ArrayList<>();
            node.fieldNames().forEachRemaining(names::add);
            names.stream().sorted().forEach(name -> sorted.set(name, sorted(node.get(name))));
            return sorted;
        }
        if (node.isArray()) {
            var array = CANONICAL_JSON.createArrayNode();
            node.forEach(element -> array.add(sorted(element)));
            return array;
        }
        return node;
    }

    private MockHttpServletResponse perform(PathItem.HttpMethod method, String uri, String token) throws Exception {
        MockHttpServletRequestBuilder builder = request(HttpMethod.valueOf(method.name()), uri);
        if (method != PathItem.HttpMethod.GET && method != PathItem.HttpMethod.DELETE) {
            builder.contentType(MediaType.APPLICATION_JSON).content("{}");
        }
        if (token != null) {
            builder.header("Authorization", token);
        }
        return mockMvc.perform(builder).andReturn().getResponse();
    }

    @SuppressWarnings("unchecked")
    private static List<String> roles(Operation operation) {
        Object roles = operation.getExtensions() == null ? null : operation.getExtensions().get("x-dotaops-roles");
        return roles instanceof List<?> list ? (List<String>) list : List.of();
    }

    private static boolean isProtected(Operation operation) {
        return operation.getSecurity() != null && !operation.getSecurity().isEmpty();
    }

    private static boolean matches(String pattern, String documentedPath) {
        return pattern.replaceAll("\\{[^}]+}", "{}").equals(documentedPath.replaceAll("\\{[^}]+}", "{}"));
    }

    /** The Steam login redirects to Steam; the rest are fine to call anonymously. */
    private static boolean isSideEffectingAnonymousRoute(String name) {
        return name.startsWith("GET /api/auth/steam/");
    }

    @TestConfiguration
    static class OpenApiDocumentTestConfig {

        @Bean
        @Primary
        AuthenticatedProfileRepository authenticatedProfileRepository() {
            return Mockito.mock(AuthenticatedProfileRepository.class);
        }
    }
}

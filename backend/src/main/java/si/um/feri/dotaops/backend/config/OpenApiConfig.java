package si.um.feri.dotaops.backend.config;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Pattern;

import io.swagger.v3.core.converter.ModelConverters;
import io.swagger.v3.oas.models.Components;
import io.swagger.v3.oas.models.OpenAPI;
import io.swagger.v3.oas.models.Operation;
import io.swagger.v3.oas.models.PathItem;
import io.swagger.v3.oas.models.examples.Example;
import io.swagger.v3.oas.models.info.Info;
import io.swagger.v3.oas.models.media.Content;
import io.swagger.v3.oas.models.media.MediaType;
import io.swagger.v3.oas.models.media.Schema;
import io.swagger.v3.oas.models.responses.ApiResponses;
import io.swagger.v3.oas.models.security.SecurityRequirement;
import io.swagger.v3.oas.models.security.SecurityScheme;
import io.swagger.v3.oas.models.servers.Server;
import io.swagger.v3.oas.models.tags.Tag;

import org.springdoc.core.customizers.OpenApiCustomizer;
import org.springdoc.core.customizers.OperationCustomizer;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.server.PathContainer;
import org.springframework.security.authentication.AnonymousAuthenticationToken;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.authority.AuthorityUtils;
import org.springframework.security.web.access.WebInvocationPrivilegeEvaluator;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.common.api.DeprecatedRouteFilter;
import si.um.feri.dotaops.backend.common.error.ApiErrorResponse;

/**
 * The OpenAPI document of the API (#182), committed as {@code docs/api/openapi.json}.
 *
 * <p>Every operation gets:
 * <ul>
 *   <li>one area tag (public, auth, me, player, organizer, admin) from its path;</li>
 *   <li>its access, read from the real security rules: no security requirement when anonymous callers pass the role
 *       gate, otherwise the bearer and cookie schemes plus {@code x-dotaops-roles}, the platform roles that pass;</li>
 *   <li>the shared error responses with the {@link ApiErrorResponse} body;</li>
 *   <li>{@code deprecated: true} for the routes in {@link DeprecatedRouteFilter#ROUTES}.</li>
 * </ul>
 * Service-level checks (tournament staff, team captain, ownership) come after the role gate and answer 403 or 404.
 */
@Configuration
public class OpenApiConfig {

    static final String BEARER = "supabaseBearer";
    static final String STEAM_COOKIE = "steamSessionCookie";
    private static final String ERROR_SCHEMA = "ApiErrorResponse";
    private static final String SAMPLE_ID = "00000000-0000-4000-8000-000000000000";
    private static final Pattern PATH_VARIABLE = Pattern.compile("\\{[^}]+}");

    /** Areas by path prefix, first match wins. */
    private static final List<Map.Entry<String, String>> AREAS = List.of(
            Map.entry("/api/public/", "public"),
            Map.entry("/api/health", "public"),
            Map.entry("/api/client-errors", "public"),
            Map.entry("/api/lookups/", "public"),
            Map.entry("/api/auth/", "auth"),
            Map.entry("/api/me/", "me"),
            Map.entry("/api/me", "me"),
            Map.entry("/api/tournaments/{tournamentId}/registrations/{registrationId}/check-in", "organizer"),
            Map.entry("/api/organizer/", "organizer"),
            Map.entry("/api/admin/", "admin"));

    @Bean
    OpenAPI dotaOpsOpenApi() {
        Components components = new Components()
                .addSecuritySchemes(BEARER, new SecurityScheme()
                        .type(SecurityScheme.Type.HTTP)
                        .scheme("bearer")
                        .bearerFormat("JWT")
                        .description("A Supabase access token: `Authorization: Bearer <jwt>`."))
                .addSecuritySchemes(STEAM_COOKIE, new SecurityScheme()
                        .type(SecurityScheme.Type.APIKEY)
                        .in(SecurityScheme.In.COOKIE)
                        .name("dotaops_steam_session")
                        .description("The session cookie set by the Steam sign-in (`/api/auth/steam/callback`)."));

        return new OpenAPI()
                .info(new Info()
                        .title("DotaOps API")
                        .version("v1")
                        .description("""
                                Tournaments, teams, match imports and analytics for Dota 2. A success is \
                                `{"data": ...}`; an error is an `ApiErrorResponse`. Routes under `/api/public` need no \
                                login and are rate limited. See docs/api/README.md."""))
                .servers(List.of(new Server().url("/").description("The backend's own origin")))
                .components(components)
                .tags(List.of(
                        new Tag().name("public").description("No login. Only public tournaments and what is under them."),
                        new Tag().name("auth").description("Steam sign-in and session."),
                        new Tag().name("me").description("The signed-in user's own data."),
                        new Tag().name("player").description("Signed-in actions on teams, registrations and profiles, "
                                + "and older public reads."),
                        new Tag().name("organizer").description("Tournament management: organizer or admin role, then "
                                + "a staff check per tournament."),
                        new Tag().name("admin").description("Admin only.")));
    }

    /** Stable, unique operation ids: {@code controller.method} without the Controller suffix. */
    @Bean
    OperationCustomizer dotaOpsOperationIds() {
        return (operation, handlerMethod) -> {
            String controller = handlerMethod.getBeanType().getSimpleName().replaceFirst("Controller$", "");
            operation.setOperationId(StringUtils.uncapitalize(controller) + "_" + handlerMethod.getMethod().getName());
            return operation;
        };
    }

    @Bean
    OpenApiCustomizer dotaOpsOperationRules(ObjectProvider<WebInvocationPrivilegeEvaluator> privilegeEvaluator) {
        return openApi -> {
            addErrorResponses(openApi.getComponents());
            WebInvocationPrivilegeEvaluator evaluator = privilegeEvaluator.getIfAvailable();
            DeprecatedRouteFilter deprecatedRoutes = new DeprecatedRouteFilter();

            openApi.getPaths().forEach((path, item) -> item.readOperationsMap().forEach((method, operation) -> {
                String sampleUri = PATH_VARIABLE.matcher(path).replaceAll(SAMPLE_ID);
                operation.setTags(List.of(areaOf(path)));

                List<String> roles = evaluator == null ? List.of() : allowedRoles(evaluator, method, sampleUri);
                boolean anonymous = roles.contains("anonymous");
                if (!anonymous) {
                    operation.setSecurity(List.of(
                            new SecurityRequirement().addList(BEARER),
                            new SecurityRequirement().addList(STEAM_COOKIE)));
                    operation.addExtension("x-dotaops-roles", roles);
                }

                if (deprecatedRoutes.match(method.name(), PathContainer.parsePath(sampleUri)).isPresent()) {
                    operation.setDeprecated(true);
                    operation.setDescription(joined(operation.getDescription(), "Deprecated (#154): removed on "
                            + DeprecatedRouteFilter.SUNSET + ". See docs/api/tournament-match-api.md."));
                }

                addResponses(operation, method, path, anonymous);
            }));
        };
    }

    static String areaOf(String path) {
        return AREAS.stream()
                .filter(area -> path.startsWith(area.getKey()) || path.equals(area.getKey()))
                .map(Map.Entry::getValue)
                .findFirst()
                .orElse("player");
    }

    private static List<String> allowedRoles(
            WebInvocationPrivilegeEvaluator evaluator, PathItem.HttpMethod method, String uri) {
        Authentication anonymous = new AnonymousAuthenticationToken(
                "openapi", "anonymousUser", AuthorityUtils.createAuthorityList("ROLE_ANONYMOUS"));
        if (evaluator.isAllowed("", uri, method.name(), anonymous)) {
            return List.of("anonymous");
        }

        List<String> roles = new ArrayList<>();
        for (ProfileRole role : ProfileRole.values()) {
            Authentication user = UsernamePasswordAuthenticationToken.authenticated(
                    "openapi", null, AuthorityUtils.createAuthorityList("ROLE_AUTHENTICATED", role.authority()));
            if (evaluator.isAllowed("", uri, method.name(), user)) {
                roles.add(role.name().toLowerCase(Locale.ROOT));
            }
        }
        return roles;
    }

    private static void addResponses(Operation operation, PathItem.HttpMethod method, String path, boolean anonymous) {
        ApiResponses responses = operation.getResponses();
        boolean hasInput = operation.getRequestBody() != null
                || (operation.getParameters() != null && !operation.getParameters().isEmpty());
        boolean writes = method != PathItem.HttpMethod.GET && method != PathItem.HttpMethod.HEAD;

        if (hasInput) {
            responses.putIfAbsent("400", ref("BadRequest"));
        }
        if (!anonymous) {
            responses.putIfAbsent("401", ref("Unauthorized"));
            responses.putIfAbsent("403", ref("Forbidden"));
        }
        if (path.contains("{")) {
            responses.putIfAbsent("404", ref("NotFound"));
        }
        if (writes) {
            responses.putIfAbsent("409", ref("Conflict"));
        }
        if (path.startsWith("/api/public/") || path.equals("/api/client-errors")) {
            responses.putIfAbsent("429", ref("TooManyRequests"));
        }
    }

    private static io.swagger.v3.oas.models.responses.ApiResponse ref(String name) {
        return new io.swagger.v3.oas.models.responses.ApiResponse().$ref("#/components/responses/" + name);
    }

    private static void addErrorResponses(Components components) {
        ModelConverters.getInstance().readAll(ApiErrorResponse.class).forEach(components::addSchemas);
        // ApiErrorResponse is written with NON_EMPTY: errors appears only when there are field errors.
        Schema<?> errorSchema = components.getSchemas().get(ERROR_SCHEMA);
        errorSchema.setRequired(List.of("timestamp", "status", "error", "code", "message", "path"));
        Schema<?> fieldErrors = (Schema<?>) errorSchema.getProperties().get("errors");
        if (fieldErrors != null) {
            fieldErrors.setDescription("Field errors of a 400; left out when there are none.");
        }
        Map<String, String[]> errors = new LinkedHashMap<>();
        errors.put("BadRequest", new String[] {"400", "Bad Request", "VALIDATION_FAILED",
                "The request is not valid.", "A path variable, query parameter or body field is invalid."});
        errors.put("Unauthorized", new String[] {"401", "Unauthorized", "UNAUTHORIZED",
                "Authentication is required.", "No valid bearer token or session cookie."});
        errors.put("Forbidden", new String[] {"403", "Forbidden", "FORBIDDEN",
                "You do not have permission to perform this action.",
                "The caller's role, or a staff, captain or ownership check, refuses the action."});
        errors.put("NotFound", new String[] {"404", "Not Found", "RESOURCE_NOT_FOUND",
                "Tournament was not found with id 00000000-0000-4000-8000-000000000000.",
                "The resource does not exist or is not visible to the caller (a hidden tournament is 404, never 403)."});
        errors.put("Conflict", new String[] {"409", "Conflict", "CONFLICT",
                "Registration is closed for this tournament.",
                "The current state does not allow the change (also STALE_STATE and ACTIVE_TEAM_CONFLICT)."});
        errors.put("TooManyRequests", new String[] {"429", "Too Many Requests", "RATE_LIMITED",
                "Too many requests. Try again later.", "The public API's rate limit for this client was exceeded."});

        errors.forEach((name, error) -> {
            Map<String, Object> body = new LinkedHashMap<>();
            body.put("timestamp", "2026-12-08T12:00:00Z");
            body.put("status", Integer.parseInt(error[0]));
            body.put("error", error[1]);
            body.put("code", error[2]);
            body.put("message", error[3]);
            body.put("path", "/api/...");
            if ("VALIDATION_FAILED".equals(error[2])) {
                body.put("errors", List.of(Map.of(
                        "field", "name", "message", "must not be blank", "code", "NotBlank")));
            }
            components.addResponses(name, new io.swagger.v3.oas.models.responses.ApiResponse()
                    .description(error[4])
                    .content(new Content().addMediaType("application/json", new MediaType()
                            .schema(new Schema<>().$ref("#/components/schemas/" + ERROR_SCHEMA))
                            .addExamples(error[2], new Example().value(body)))));
        });
    }

    private static String joined(String existing, String addition) {
        return existing == null || existing.isBlank() ? addition : existing + "\n\n" + addition;
    }
}

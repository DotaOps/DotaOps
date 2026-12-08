package si.um.feri.dotaops.backend.common.api;

import java.io.IOException;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpMethod;
import org.springframework.http.server.PathContainer;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;
import org.springframework.web.util.UriTemplate;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/**
 * Marks the legacy tournament and match routes as deprecated (#154, {@code docs/api/tournament-match-api.md}). Each
 * response gets {@code Deprecation} (RFC 9745), {@code Sunset} (RFC 8594) and, where the canonical route can be
 * filled in from the same path, a {@code Link} to it with {@code rel="successor-version"}. The routes keep their old
 * response shape until they are removed on the sunset date.
 */
@Component
public class DeprecatedRouteFilter extends OncePerRequestFilter {

    /** 7 December 2026, when the canonical routes were chosen. */
    public static final String DEPRECATION = "@1796601600";
    public static final String SUNSET = "Mon, 01 Feb 2027 00:00:00 GMT";

    public record DeprecatedRoute(HttpMethod method, String pattern, String successor) {

        PathPattern pathPattern() {
            return PathPatternParser.defaultInstance.parse(pattern);
        }
    }

    /** The successor is a URI template over the deprecated route's variables, or null when it needs others. */
    public static final List<DeprecatedRoute> ROUTES = List.of(
            new DeprecatedRoute(HttpMethod.GET, "/api/tournaments", "/api/public/tournaments"),
            new DeprecatedRoute(HttpMethod.GET, "/api/tournaments/{slug}", "/api/public/tournaments/{slug}"),
            new DeprecatedRoute(HttpMethod.GET, "/api/tournaments/{tournamentId}/matches",
                    "/api/public/tournaments/{tournamentId}/matches"),
            new DeprecatedRoute(HttpMethod.GET, "/api/tournaments/{tournamentId}/groups",
                    "/api/public/tournaments/{tournamentId}/groups"),
            new DeprecatedRoute(HttpMethod.GET, "/api/tournaments/{tournamentId}/bracket",
                    "/api/public/tournaments/{tournamentId}/bracket"),
            new DeprecatedRoute(HttpMethod.GET, "/api/tournament-groups/{groupId}/teams", null),
            new DeprecatedRoute(HttpMethod.GET, "/api/tournament-groups/{groupId}/standings",
                    "/api/public/tournament-groups/{groupId}/standings"),
            new DeprecatedRoute(HttpMethod.GET, "/api/matches/{matchId}", "/api/public/matches/{matchId}"));

    private static final Logger log = LoggerFactory.getLogger(DeprecatedRouteFilter.class);

    private final List<Map.Entry<DeprecatedRoute, PathPattern>> patterns = ROUTES.stream()
            .map(route -> Map.entry(route, route.pathPattern()))
            .toList();
    private final Set<String> logged = ConcurrentHashMap.newKeySet();

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response, FilterChain chain)
            throws ServletException, IOException {
        PathContainer path = PathContainer.parsePath(request.getRequestURI().substring(request.getContextPath().length()));
        match(request.getMethod(), path).ifPresent(match -> {
            response.setHeader("Deprecation", DEPRECATION);
            response.setHeader("Sunset", SUNSET);
            if (match.successor() != null) {
                response.setHeader("Link", "<" + match.successor() + ">; rel=\"successor-version\"");
            }
            if (logged.add(match.route().pattern())) {
                log.info("Deprecated route {} {} was called; it is removed on {}.",
                        match.route().method(), match.route().pattern(), SUNSET);
            }
        });
        chain.doFilter(request, response);
    }

    public record Match(DeprecatedRoute route, String successor) {
    }

    public Optional<Match> match(String method, PathContainer path) {
        for (Map.Entry<DeprecatedRoute, PathPattern> entry : patterns) {
            DeprecatedRoute route = entry.getKey();
            if (!route.method().matches(method)) {
                continue;
            }
            PathPattern.PathMatchInfo info = entry.getValue().matchAndExtract(path);
            if (info != null) {
                String successor = route.successor() == null
                        ? null
                        : new UriTemplate(route.successor()).expand(info.getUriVariables()).toString();
                return Optional.of(new Match(route, successor));
            }
        }
        return Optional.empty();
    }
}

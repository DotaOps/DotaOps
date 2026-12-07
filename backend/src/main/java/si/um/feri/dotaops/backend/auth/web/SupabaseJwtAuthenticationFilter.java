package si.um.feri.dotaops.backend.auth.web;

import java.io.IOException;
import java.net.URI;
import java.util.Arrays;
import java.util.Optional;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.AuthenticationException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.web.AuthenticationEntryPoint;
import org.springframework.security.web.authentication.WebAuthenticationDetailsSource;
import org.springframework.stereotype.Component;
import org.springframework.http.HttpHeaders;
import org.springframework.util.StringUtils;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.filter.OncePerRequestFilter;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedProfile;
import si.um.feri.dotaops.backend.auth.domain.SupabaseJwtClaims;
import si.um.feri.dotaops.backend.auth.repository.AuthenticatedProfileRepository;
import si.um.feri.dotaops.backend.auth.steam.domain.SteamSessionClaims;
import si.um.feri.dotaops.backend.auth.steam.repository.SteamSessionRevocationRepository;
import si.um.feri.dotaops.backend.auth.steam.service.SteamSessionCookieService;
import si.um.feri.dotaops.backend.auth.steam.service.SteamSessionTokenService;
import si.um.feri.dotaops.backend.auth.service.SupabaseAuthorities;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtVerifier;
import si.um.feri.dotaops.backend.auth.service.SupabasePrincipal;
import si.um.feri.dotaops.backend.common.security.JsonAccessDeniedHandler;
import si.um.feri.dotaops.backend.config.properties.CorsProperties;

@Component
public class SupabaseJwtAuthenticationFilter extends OncePerRequestFilter {

    private static final String AUTHORIZATION_HEADER = "Authorization";
    private static final String BEARER_PREFIX = "Bearer ";

    private final SupabaseJwtVerifier jwtVerifier;
    private final AuthenticatedProfileRepository profileRepository;
    private final SteamSessionTokenService steamSessionTokenService;
    private final SteamSessionCookieService steamSessionCookieService;
    private final SteamSessionRevocationRepository revocationRepository;
    private final CorsConfiguration allowedOrigins;
    private final AuthenticationEntryPoint authenticationEntryPoint;
    private final JsonAccessDeniedHandler accessDeniedHandler;

    public SupabaseJwtAuthenticationFilter(
            SupabaseJwtVerifier jwtVerifier,
            AuthenticatedProfileRepository profileRepository,
            SteamSessionTokenService steamSessionTokenService,
            SteamSessionCookieService steamSessionCookieService,
            SteamSessionRevocationRepository revocationRepository,
            CorsProperties corsProperties,
            AuthenticationEntryPoint authenticationEntryPoint,
            JsonAccessDeniedHandler accessDeniedHandler
    ) {
        this.jwtVerifier = jwtVerifier;
        this.profileRepository = profileRepository;
        this.steamSessionTokenService = steamSessionTokenService;
        this.steamSessionCookieService = steamSessionCookieService;
        this.revocationRepository = revocationRepository;
        this.allowedOrigins = new CorsConfiguration();
        this.allowedOrigins.setAllowedOriginPatterns(corsProperties.allowedOriginPatterns());
        this.authenticationEntryPoint = authenticationEntryPoint;
        this.accessDeniedHandler = accessDeniedHandler;
    }

    @Override
    protected void doFilterInternal(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        String authorizationHeader = request.getHeader(AUTHORIZATION_HEADER);

        if (!StringUtils.hasText(authorizationHeader)) {
            authenticateSteamSessionCookie(request, response, filterChain);
            return;
        }

        if (!authorizationHeader.startsWith(BEARER_PREFIX)) {
            reject(request, response, new BadCredentialsException("Authorization header must use Bearer token."));
            return;
        }

        try {
            SupabaseJwtClaims claims = jwtVerifier.verify(authorizationHeader.substring(BEARER_PREFIX.length()));
            Optional<AuthenticatedProfile> profile = profileRepository.findByAuthUserId(claims.authUserId());
            SupabasePrincipal principal = new SupabasePrincipal(
                    claims.authUserId(),
                    claims.email(),
                    profile,
                    claims);

            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    SupabaseAuthorities.from(profile));
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

            SecurityContextHolder.getContext().setAuthentication(authentication);
            filterChain.doFilter(request, response);
        } catch (AuthenticationException exception) {
            SecurityContextHolder.clearContext();
            reject(request, response, exception);
        }
    }

    private void authenticateSteamSessionCookie(
            HttpServletRequest request,
            HttpServletResponse response,
            FilterChain filterChain
    ) throws ServletException, IOException {
        Optional<String> sessionToken = steamSessionCookie(request);
        if (sessionToken.isEmpty()) {
            filterChain.doFilter(request, response);
            return;
        }

        try {
            SteamSessionClaims claims = steamSessionTokenService.verify(sessionToken.orElseThrow());
            // #147: a cookie is sent with any request to this host, so a cookie-authenticated write must come from
            // an origin on the CORS allow-list. Bearer requests never reach this branch.
            if (!isReadOnly(request.getMethod()) && !hasAllowedOrigin(request)) {
                accessDeniedHandler.handle(request, response, new AccessDeniedException("Request origin is not allowed."));
                return;
            }
            if (revocationRepository.isRevoked(claims.sessionId())) {
                throw new BadCredentialsException("Steam session was signed out.");
            }
            Optional<AuthenticatedProfile> profile = profileRepository.findByProfileId(claims.profileId());
            if (profile.isEmpty()) {
                throw new BadCredentialsException("Steam session profile was not found.");
            }

            SupabasePrincipal principal = new SupabasePrincipal(
                    profile.get().authUserId(),
                    null,
                    profile,
                    null,
                    claims.steamId());
            UsernamePasswordAuthenticationToken authentication = new UsernamePasswordAuthenticationToken(
                    principal,
                    null,
                    SupabaseAuthorities.from(profile));
            authentication.setDetails(new WebAuthenticationDetailsSource().buildDetails(request));

            SecurityContextHolder.getContext().setAuthentication(authentication);
            filterChain.doFilter(request, response);
        } catch (AuthenticationException exception) {
            SecurityContextHolder.clearContext();
            response.addHeader(
                    HttpHeaders.SET_COOKIE,
                    steamSessionCookieService.clearSessionCookie().toString());
            filterChain.doFilter(request, response);
        }
    }

    /** The Origin header, or when a browser leaves it out, the origin of the Referer, must be allowed. */
    private boolean hasAllowedOrigin(HttpServletRequest request) {
        String origin = request.getHeader(HttpHeaders.ORIGIN);
        if (!StringUtils.hasText(origin)) {
            origin = refererOrigin(request.getHeader(HttpHeaders.REFERER));
        }
        return StringUtils.hasText(origin) && !"null".equals(origin) && allowedOrigins.checkOrigin(origin) != null;
    }

    private static String refererOrigin(String referer) {
        if (!StringUtils.hasText(referer)) {
            return null;
        }
        try {
            URI uri = URI.create(referer.trim());
            if (uri.getScheme() == null || uri.getHost() == null) {
                return null;
            }
            return uri.getScheme() + "://" + uri.getHost() + (uri.getPort() == -1 ? "" : ":" + uri.getPort());
        } catch (IllegalArgumentException exception) {
            return null;
        }
    }

    private boolean isReadOnly(String method) {
        return "GET".equals(method) || "HEAD".equals(method) || "OPTIONS".equals(method);
    }

    private Optional<String> steamSessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null || cookies.length == 0) {
            return Optional.empty();
        }

        return Arrays.stream(cookies)
                .filter(cookie -> steamSessionCookieService.cookieName().equals(cookie.getName()))
                .map(Cookie::getValue)
                .filter(StringUtils::hasText)
                .findFirst();
    }

    private void reject(
            HttpServletRequest request,
            HttpServletResponse response,
            AuthenticationException exception
    ) throws IOException, ServletException {
        authenticationEntryPoint.commence(request, response, exception);
    }
}

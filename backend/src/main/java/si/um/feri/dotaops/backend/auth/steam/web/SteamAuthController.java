package si.um.feri.dotaops.backend.auth.steam.web;

import java.net.URI;
import java.util.Arrays;
import java.util.Optional;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;

import org.springframework.http.HttpStatus;
import org.springframework.http.HttpHeaders;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.AuthenticationException;
import org.springframework.util.MultiValueMap;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

import si.um.feri.dotaops.backend.auth.steam.domain.SteamAuthResult;
import si.um.feri.dotaops.backend.auth.steam.domain.SteamSessionClaims;
import si.um.feri.dotaops.backend.auth.steam.repository.SteamSessionRevocationRepository;
import si.um.feri.dotaops.backend.auth.steam.service.SteamAuthService;
import si.um.feri.dotaops.backend.auth.steam.service.SteamSessionCookieService;
import si.um.feri.dotaops.backend.auth.steam.service.SteamSessionTokenService;
import si.um.feri.dotaops.backend.common.api.ApiResponse;

@RestController
@RequestMapping("/api/auth/steam")
public class SteamAuthController {

    private final SteamAuthService steamAuthService;
    private final SteamSessionTokenService steamSessionTokenService;
    private final SteamSessionCookieService steamSessionCookieService;
    private final SteamSessionRevocationRepository revocationRepository;

    public SteamAuthController(
            SteamAuthService steamAuthService,
            SteamSessionTokenService steamSessionTokenService,
            SteamSessionCookieService steamSessionCookieService,
            SteamSessionRevocationRepository revocationRepository
    ) {
        this.steamAuthService = steamAuthService;
        this.steamSessionTokenService = steamSessionTokenService;
        this.steamSessionCookieService = steamSessionCookieService;
        this.revocationRepository = revocationRepository;
    }

    @GetMapping("/login")
    ResponseEntity<Void> login(HttpServletRequest request) {
        URI redirectUri = steamAuthService.beginLogin(request);

        return ResponseEntity.status(HttpStatus.FOUND)
                .location(redirectUri)
                .build();
    }

    @PostMapping("/link")
    ResponseEntity<ApiResponse<SteamLinkStartResponse>> link(HttpServletRequest request) {
        URI redirectUri = steamAuthService.beginProfileLink(request);

        return ResponseEntity.ok(ApiResponse.of(new SteamLinkStartResponse(redirectUri.toString())));
    }

    @GetMapping("/callback")
    ResponseEntity<?> callback(@RequestParam MultiValueMap<String, String> params) {
        SteamAuthResult result = steamAuthService.completeCallback(params);
        String sessionToken = steamSessionTokenService.createToken(result);
        String sessionCookie = steamSessionCookieService.createSessionCookie(sessionToken).toString();
        if (result.redirectUri() != null) {
            return ResponseEntity.status(HttpStatus.FOUND)
                    .header(HttpHeaders.SET_COOKIE, sessionCookie)
                    .location(result.redirectUri())
                    .build();
        }

        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, sessionCookie)
                .body(ApiResponse.of(SteamAuthResponse.from(result)));
    }

    /**
     * Revokes the session the cookie carries (#147), so a copy of the cookie stops working too, then clears it. A
     * missing or invalid cookie is already signed out.
     */
    @PostMapping("/logout")
    ResponseEntity<ApiResponse<SteamLogoutResponse>> logout(HttpServletRequest request) {
        sessionCookie(request).ifPresent(token -> {
            try {
                SteamSessionClaims claims = steamSessionTokenService.verify(token);
                revocationRepository.revoke(claims.sessionId(), claims.profileId(), claims.expiresAt());
            } catch (AuthenticationException ignored) {
                // Nothing to revoke.
            }
        });
        return ResponseEntity.ok()
                .header(HttpHeaders.SET_COOKIE, steamSessionCookieService.clearSessionCookie().toString())
                .body(ApiResponse.of(new SteamLogoutResponse("logged_out")));
    }

    private Optional<String> sessionCookie(HttpServletRequest request) {
        Cookie[] cookies = request.getCookies();
        if (cookies == null) {
            return Optional.empty();
        }
        return Arrays.stream(cookies)
                .filter(cookie -> steamSessionCookieService.cookieName().equals(cookie.getName()))
                .map(Cookie::getValue)
                .filter(value -> value != null && !value.isBlank())
                .findFirst();
    }
}

package si.um.feri.dotaops.backend.auth.steam.service;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.config.properties.SteamAuthProperties;
import si.um.feri.dotaops.backend.config.properties.SteamSessionProperties;
import si.um.feri.dotaops.backend.config.properties.SupabaseAuthProperties;

/**
 * Checks the Steam session settings at startup (#147).
 *
 * <p>A deployment is treated as production when Steam returns to an {@code https} URL. There the backend refuses to
 * start unless {@code STEAM_SESSION_JWT_SECRET} is its own secret of at least 32 bytes (not the Supabase JWT secret,
 * which signs other tokens) and the cookie is {@code Secure}. The cookie is always {@code HttpOnly}. Locally, over
 * {@code http}, a missing secret only turns Steam sign-in off, with a warning.
 */
@Component
public class SteamSessionSettingsCheck implements InitializingBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(SteamSessionSettingsCheck.class);
    private static final int MIN_SECRET_BYTES = 32;

    private final SteamAuthProperties authProperties;
    private final SteamSessionProperties sessionProperties;
    private final SupabaseAuthProperties supabaseProperties;

    public SteamSessionSettingsCheck(
            SteamAuthProperties authProperties,
            SteamSessionProperties sessionProperties,
            SupabaseAuthProperties supabaseProperties
    ) {
        this.authProperties = authProperties;
        this.sessionProperties = sessionProperties;
        this.supabaseProperties = supabaseProperties;
    }

    @Override
    public void afterPropertiesSet() {
        List<String> problems = problems();
        if (problems.isEmpty()) {
            return;
        }
        if (isProduction()) {
            throw new IllegalStateException("Steam session settings are not safe for production: "
                    + String.join(" ", problems));
        }
        LOGGER.warn("Steam session settings: {}", String.join(" ", problems));
    }

    boolean isProduction() {
        String returnUrl = authProperties.returnUrl();
        return returnUrl != null && returnUrl.trim().toLowerCase(Locale.ROOT).startsWith("https://");
    }

    List<String> problems() {
        List<String> problems = new ArrayList<>();
        String secret = sessionProperties.jwtSecret();
        if (!StringUtils.hasText(secret) || secret.getBytes(StandardCharsets.UTF_8).length < MIN_SECRET_BYTES) {
            problems.add("Set STEAM_SESSION_JWT_SECRET to at least %d random bytes; Steam sign-in is off until then."
                    .formatted(MIN_SECRET_BYTES));
        } else if (isProduction() && secret.equals(supabaseProperties.jwtSecret())) {
            problems.add("STEAM_SESSION_JWT_SECRET must differ from SUPABASE_JWT_SECRET.");
        }
        if (isProduction() && !sessionProperties.cookieSecure()) {
            problems.add("Set STEAM_SESSION_COOKIE_SECURE=true when the site is served over https.");
        }
        return problems;
    }
}

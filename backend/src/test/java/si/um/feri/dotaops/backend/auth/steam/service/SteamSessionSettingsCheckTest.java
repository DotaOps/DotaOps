package si.um.feri.dotaops.backend.auth.steam.service;

import java.time.Duration;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.config.properties.SteamAuthProperties;
import si.um.feri.dotaops.backend.config.properties.SteamSessionProperties;
import si.um.feri.dotaops.backend.config.properties.SupabaseAuthProperties;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** #147: production refuses to start with an unsafe Steam session setup; local development only warns. */
class SteamSessionSettingsCheckTest {

    private static final String STEAM_SECRET = "steam-session-secret-0123456789abcdef";
    private static final String SUPABASE_SECRET = "supabase-jwt-secret-0123456789abcdefgh";
    private static final String HTTPS_RETURN = "https://dotaops.example/api/steam/callback";
    private static final String LOCAL_RETURN = "http://localhost:3000/api/steam/callback";

    @Test
    void productionWithItsOwnSecretAndSecureCookieStarts() {
        assertThatCode(() -> check(HTTPS_RETURN, STEAM_SECRET, true).afterPropertiesSet()).doesNotThrowAnyException();
    }

    @Test
    void productionWithoutASecretDoesNotStart() {
        assertThatThrownBy(() -> check(HTTPS_RETURN, "", true).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("STEAM_SESSION_JWT_SECRET");
    }

    @Test
    void productionReusingTheSupabaseSecretDoesNotStart() {
        assertThatThrownBy(() -> check(HTTPS_RETURN, SUPABASE_SECRET, true).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("must differ from SUPABASE_JWT_SECRET");
    }

    @Test
    void productionWithAnInsecureCookieDoesNotStart() {
        assertThatThrownBy(() -> check(HTTPS_RETURN, STEAM_SECRET, false).afterPropertiesSet())
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("STEAM_SESSION_COOKIE_SECURE=true");
    }

    @Test
    void localDevelopmentOnlyWarns() {
        SteamSessionSettingsCheck check = check(LOCAL_RETURN, "", false);

        assertThat(check.isProduction()).isFalse();
        assertThat(check.problems()).hasSize(1);
        assertThatCode(check::afterPropertiesSet).doesNotThrowAnyException();
    }

    private static SteamSessionSettingsCheck check(String returnUrl, String steamSecret, boolean secureCookie) {
        return new SteamSessionSettingsCheck(
                new SteamAuthProperties(null, null, returnUrl, null, null, null, null),
                new SteamSessionProperties(
                        steamSecret, null, null, Duration.ofHours(1), null, null, null, secureCookie, null),
                new SupabaseAuthProperties(SUPABASE_SECRET, null, null, null, null, null));
    }
}

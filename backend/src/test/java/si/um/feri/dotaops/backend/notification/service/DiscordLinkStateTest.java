package si.um.feri.dotaops.backend.notification.service;

import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.time.Instant;
import java.util.Base64;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** #176: the signed OAuth state of a Discord link, which ties a link to the profile that started it. */
class DiscordLinkStateTest {

    private static final UUID PROFILE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
    private static final String SECRET = "test-oauth-client-secret";

    private final DiscordLinkState states = new DiscordLinkState(SECRET, new SecureRandom());

    @Test
    void aStateIsValidForTheProfileThatStartedTheLinkUntilItExpires() {
        String state = states.issue(PROFILE_ID, NOW.plusSeconds(600));

        assertThat(states.valid(state, PROFILE_ID, NOW)).isTrue();
        assertThat(states.valid(state, PROFILE_ID, NOW.plusSeconds(599))).isTrue();
        assertThat(states.valid(state, PROFILE_ID, NOW.plusSeconds(600))).isFalse();
        assertThat(states.valid(state, PROFILE_ID, NOW.plusSeconds(86_400))).isFalse();
    }

    /** Link CSRF: an attacker's state and code, opened in the victim's session, must not link the attacker. */
    @Test
    void aStateStartedByAnotherProfileIsNotValid() {
        String state = states.issue(OTHER_PROFILE_ID, NOW.plusSeconds(600));

        assertThat(states.valid(state, PROFILE_ID, NOW)).isFalse();
    }

    @Test
    void aStateWhoseProfileWasSwappedIsNotValid() {
        String state = states.issue(OTHER_PROFILE_ID, NOW.plusSeconds(600));
        String[] parts = state.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        String swapped = Base64.getUrlEncoder().withoutPadding().encodeToString(
                payload.replace(OTHER_PROFILE_ID.toString(), PROFILE_ID.toString()).getBytes(StandardCharsets.UTF_8));

        assertThat(states.valid(swapped + "." + parts[1], PROFILE_ID, NOW)).isFalse();
    }

    @Test
    void aStateWhoseExpiryWasMovedIsNotValid() {
        Instant expiresAt = NOW.plusSeconds(600);
        String state = states.issue(PROFILE_ID, expiresAt);
        String[] parts = state.split("\\.");
        String payload = new String(Base64.getUrlDecoder().decode(parts[0]), StandardCharsets.UTF_8);
        String later = Base64.getUrlEncoder().withoutPadding().encodeToString(
                payload.replace(":" + expiresAt.getEpochSecond() + ":", ":" + (expiresAt.getEpochSecond() + 86_400)
                        + ":").getBytes(StandardCharsets.UTF_8));

        assertThat(states.valid(later + "." + parts[1], PROFILE_ID, NOW.plusSeconds(700))).isFalse();
    }

    @Test
    void aStateSignedWithAnotherSecretIsNotValid() {
        String forged = new DiscordLinkState("another-secret", new SecureRandom())
                .issue(PROFILE_ID, NOW.plusSeconds(600));

        assertThat(states.valid(forged, PROFILE_ID, NOW)).isFalse();
    }

    @Test
    void anythingThatIsNotAStateIsNotValid() {
        for (String state : new String[] {
                null, "", ".", "..", "abc", "abc.def", "abc.def.ghi", "%%%.%%%", "a".repeat(600),
                Base64.getUrlEncoder().encodeToString((PROFILE_ID + ":9999999999:x").getBytes(StandardCharsets.UTF_8))
                        + "."}) {
            assertThat(states.valid(state, PROFILE_ID, NOW)).as("state %s", state).isFalse();
        }
    }

    /** The state travels in a URL and through Discord, so it must be URL-safe and must not show the secret. */
    @Test
    void aStateIsUrlSafeAndDifferentEveryTime() {
        String first = states.issue(PROFILE_ID, NOW.plusSeconds(600));
        String second = states.issue(PROFILE_ID, NOW.plusSeconds(600));

        assertThat(first).matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+").doesNotContain(SECRET);
        assertThat(first.length()).isLessThanOrEqualTo(512);
        assertThat(first).isNotEqualTo(second);
        assertThat(new String(Base64.getUrlDecoder().decode(first.split("\\.")[0]), StandardCharsets.UTF_8))
                .doesNotContain(SECRET);
    }
}

package si.um.feri.dotaops.backend.common.observability;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import static org.assertj.core.api.Assertions.assertThat;

class LogRedactionTest {

    private static final String JWT = "eyJhbGciOiJIUzI1NiJ9.eyJzdWIiOiIxMjM0NTY3ODkwIn0.dozjgNryP4J3jVmNHl0w5N_XgL0n3I9PlFUP0THsR8U";

    @Test
    void bearerTokensAreRedacted() {
        assertThat(LogRedaction.redact("Authorization: Bearer abc123def456ghi"))
                .isEqualTo("Authorization: Bearer [REDACTED]")
                .doesNotContain("abc123");
        assertThat(LogRedaction.redact("authorization=bearer abc123def456ghi")).doesNotContain("abc123def456ghi");
    }

    @Test
    void discordBotAndBasicCredentialsAreRedacted() {
        assertThat(LogRedaction.redact("Authorization: Bot MTA1Njc4OTAxMjM0NTY3ODkw.Gabcde.xyz"))
                .isEqualTo("Authorization: Bot [REDACTED]");
        assertThat(LogRedaction.redact("Authorization: Basic dXNlcjpwYXNzd29yZDE="))
                .isEqualTo("Authorization: Basic [REDACTED]");
    }

    @Test
    void ordinaryWordsAfterBotOrBasicStay() {
        String text = "Basic configuration loaded; Bot connected successfully";
        assertThat(LogRedaction.redact(text)).isEqualTo(text);
    }

    @Test
    void jwtsAreRedactedAnywhere() {
        assertThat(LogRedaction.redact("session token " + JWT + " expired"))
                .isEqualTo("session token [REDACTED] expired");
    }

    @Test
    void discordBotTokensAreRedacted() {
        // A made-up token in the shape of a Discord bot token, joined at runtime so secret scanners do not flag it.
        String token = String.join(".", "MTA1Njc4OTAxMjM0NTY3ODkwMTI", "GhIjKl", "abcdefghijklmnopqrstuvwxyz0123456");
        assertThat(LogRedaction.redact("token " + token)).doesNotContain(token).contains(LogRedaction.REDACTED);
    }

    @Test
    void providerKeysWithAKnownPrefixAreRedacted() {
        assertThat(LogRedaction.redact("Resend key re_AbCdEfGh12345678ijkl rejected"))
                .isEqualTo("Resend key [REDACTED] rejected");
        assertThat(LogRedaction.redact("using sb_secret_abcdefgh12345678"))
                .isEqualTo("using [REDACTED]");
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "GET /api/invitations/accept?token=raw-token-value&x=1",
            "callback?code=4/0AbCdEf&state=xyz",
            "openid.sig=AbCdEf123%3D&openid.mode=id_res",
            "api_key=k-123456 retry",
            "{password=hunter22, user=a}",
            "refresh_token=r-abcdef"
    })
    void secretParametersAreRedacted(String text) {
        String redacted = LogRedaction.redact(text);
        assertThat(redacted).contains("=" + LogRedaction.REDACTED);
        assertThat(redacted).doesNotContain("raw-token-value", "4/0AbCdEf", "AbCdEf123", "k-123456", "hunter22",
                "r-abcdef");
    }

    @Test
    void parametersThatOnlyEndInASecretNameStay() {
        String text = "monkey=banana passcode=12 hotkey=F5";
        assertThat(LogRedaction.redact(text)).isEqualTo(text);
    }

    @Test
    void secretJsonFieldsAreRedacted() {
        String json = "{\"access_token\":\"abc\",\"password\": \"hunter22\",\"name\":\"Team\"}";
        assertThat(LogRedaction.redact(json))
                .isEqualTo("{\"access_token\":\"[REDACTED]\",\"password\": \"[REDACTED]\",\"name\":\"Team\"}");
    }

    @Test
    void cookieHeadersAreRedacted() {
        assertThat(LogRedaction.redact("Set-Cookie: dotaops_steam_session=abc; Path=/; HttpOnly"))
                .isEqualTo("Set-Cookie: [REDACTED]");
    }

    @Test
    void emailAddressesAreRedacted() {
        assertThat(LogRedaction.redact("Invitation sent to player.one+dota@example.com today"))
                .isEqualTo("Invitation sent to [REDACTED_EMAIL] today");
    }

    @Test
    void harmlessTextIsUnchanged() {
        String text = "Import 7f9c processed match 8123456789 in 412 ms (status=ready, attempt=2)";
        assertThat(LogRedaction.redact(text)).isEqualTo(text);
        assertThat(LogRedaction.redact(null)).isNull();
        assertThat(LogRedaction.redact("ok")).isEqualTo("ok");
    }
}

package si.um.feri.dotaops.backend.notification.service;

import java.util.List;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties.Discord;
import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties.Email;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;

/** #176: a channel that is switched on but incomplete is named at startup, by setting and never by value. */
class NotificationChannelSettingsCheckTest {

    private static final String KEY = "re_test_only_key";
    private static final String BOT_TOKEN = "test-bot-token";
    private static final String CLIENT_SECRET = "test-oauth-client-secret";
    private static final String GUILD_ID = "123456789012345678";

    @Test
    void channelsThatAreOffAreNotAProblem() {
        assertThat(problems(NotificationChannelProperties.defaults())).isEmpty();
        assertThat(NotificationChannelProperties.defaults().email().ready()).isFalse();
        assertThat(NotificationChannelProperties.defaults().discord().deliveryReady()).isFalse();
        assertThat(NotificationChannelProperties.defaults().discord().linkReady()).isFalse();
    }

    /** Secrets left in the environment do nothing while the switch is off. */
    @Test
    void aCompleteChannelWithItsSwitchOffStaysOff() {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                null, email(false, KEY, "DotaOps <onboarding@resend.dev>"), discord(false, BOT_TOKEN, "1", CLIENT_SECRET,
                GUILD_ID));

        assertThat(properties.email().ready()).isFalse();
        assertThat(properties.discord().deliveryReady()).isFalse();
        assertThat(properties.discord().linkReady()).isFalse();
        assertThat(problems(properties)).isEmpty();
    }

    @Test
    void completeChannelsAreReadyAndNotAProblem() {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                null, email(true, KEY, "DotaOps <onboarding@resend.dev>"), discord(true, BOT_TOKEN, "1", CLIENT_SECRET,
                GUILD_ID));

        assertThat(properties.email().ready()).isTrue();
        assertThat(properties.discord().deliveryReady()).isTrue();
        assertThat(properties.discord().linkReady()).isTrue();
        assertThat(problems(properties)).isEmpty();
    }

    @Test
    void emailSwitchedOnWithoutAKeyOrASenderIsNamed() {
        for (Email email : List.of(email(true, null, "DotaOps <onboarding@resend.dev>"), email(true, KEY, " "))) {
            NotificationChannelProperties properties = new NotificationChannelProperties(null, email, null);

            assertThat(properties.email().ready()).isFalse();
            assertThat(problems(properties)).singleElement().asString()
                    .contains("DOTAOPS_NOTIFICATION_EMAIL_ENABLED")
                    .contains("RESEND_API_KEY")
                    .contains("DOTAOPS_NOTIFICATION_EMAIL_FROM")
                    .doesNotContain(KEY);
        }
    }

    @Test
    void discordSwitchedOnWithoutABotTokenIsNamed() {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                null, null, discord(true, "", "1", CLIENT_SECRET, GUILD_ID));

        assertThat(properties.discord().deliveryReady()).isFalse();
        assertThat(properties.discord().linkReady()).isFalse();
        assertThat(problems(properties)).singleElement().asString()
                .contains("DISCORD_BOT_TOKEN")
                .doesNotContain(CLIENT_SECRET);
    }

    /** The bot can send, but nobody can link an account, so no message would ever have a recipient. */
    @Test
    void discordThatCanSendButNotLinkIsNamed() {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                null, null, discord(true, BOT_TOKEN, "1", null, GUILD_ID));

        assertThat(properties.discord().deliveryReady()).isTrue();
        assertThat(properties.discord().linkReady()).isFalse();
        assertThat(problems(properties)).singleElement().asString()
                .contains("DISCORD_OAUTH_CLIENT_ID")
                .contains("DISCORD_OAUTH_CLIENT_SECRET")
                .contains("DISCORD_GUILD_ID")
                .doesNotContain(BOT_TOKEN);
    }

    @Test
    void aServerIdThatIsNotADiscordIdIsNamed() {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                null, null, discord(true, BOT_TOKEN, "1", CLIENT_SECRET, "my-server"));

        assertThat(problems(properties)).singleElement().asString().contains("DISCORD_GUILD_ID");
    }

    /** Email and Discord notifications are an extra: a wrong setting is logged, and the backend still starts. */
    @Test
    void anIncompleteChannelDoesNotStopStartup() {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                null, email(true, null, null), discord(true, null, null, null, null));

        assertThatCode(() -> new NotificationChannelSettingsCheck(properties).afterPropertiesSet())
                .doesNotThrowAnyException();
        assertThat(problems(properties)).hasSize(2);
    }

    private static List<String> problems(NotificationChannelProperties properties) {
        return new NotificationChannelSettingsCheck(properties).problems();
    }

    private static Email email(boolean enabled, String apiKey, String from) {
        return new Email(enabled, apiKey, from, null, null, null);
    }

    private static Discord discord(boolean enabled, String botToken, String clientId, String clientSecret,
            String guildId) {
        return new Discord(enabled, botToken, clientId, clientSecret, guildId, null, null, null, null, null, null);
    }
}

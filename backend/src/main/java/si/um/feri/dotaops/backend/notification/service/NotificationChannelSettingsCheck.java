package si.um.feri.dotaops.backend.notification.service;

import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.InitializingBean;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;

/**
 * Says at startup when a notification channel is switched on but cannot work (#176). Such a channel stays off: no row
 * is queued for it, and a row already in the queue fails as "not configured" instead of passing as delivered. The
 * backend still starts, because notifications by email and Discord are an extra, not a reason to keep the site down.
 */
@Component
public class NotificationChannelSettingsCheck implements InitializingBean {

    private static final Logger LOGGER = LoggerFactory.getLogger(NotificationChannelSettingsCheck.class);

    private final NotificationChannelProperties properties;

    public NotificationChannelSettingsCheck(NotificationChannelProperties properties) {
        this.properties = properties;
    }

    @Override
    public void afterPropertiesSet() {
        problems().forEach(problem -> LOGGER.warn("Notification channels: {}", problem));
        LOGGER.info("Notification channels: email {}, Discord messages {}, Discord linking {}.",
                onOff(properties.email().ready()),
                onOff(properties.discord().deliveryReady()),
                onOff(properties.discord().linkReady()));
    }

    /** What is switched on but incomplete, named by the environment variable to set. Never a value. */
    List<String> problems() {
        List<String> problems = new ArrayList<>();
        NotificationChannelProperties.Email email = properties.email();
        if (email.enabled() && !email.ready()) {
            problems.add("DOTAOPS_NOTIFICATION_EMAIL_ENABLED is true, but RESEND_API_KEY or "
                    + "DOTAOPS_NOTIFICATION_EMAIL_FROM is missing; no email is sent.");
        }

        NotificationChannelProperties.Discord discord = properties.discord();
        if (discord.enabled() && !discord.deliveryReady()) {
            problems.add("DOTAOPS_NOTIFICATION_DISCORD_ENABLED is true, but DISCORD_BOT_TOKEN is missing; "
                    + "no Discord message is sent.");
        } else if (discord.deliveryReady() && !discord.linkReady()) {
            problems.add("Discord messages are on, but DISCORD_OAUTH_CLIENT_ID, DISCORD_OAUTH_CLIENT_SECRET or "
                    + "DISCORD_GUILD_ID is missing; users cannot link a Discord account.");
        } else if (discord.linkReady() && !DiscordApiClient.isSnowflake(discord.guildId())) {
            problems.add("DISCORD_GUILD_ID is not a Discord server id; linking a Discord account will fail.");
        }
        return problems;
    }

    private static String onOff(boolean on) {
        return on ? "on" : "off";
    }
}

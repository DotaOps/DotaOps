package si.um.feri.dotaops.backend.notification.service;

import java.security.SecureRandom;
import java.time.Clock;
import java.util.Optional;
import java.util.UUID;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.HttpStatus;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.web.util.UriComponentsBuilder;

import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.ApiErrorCode;
import si.um.feri.dotaops.backend.common.error.ApiException;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;
import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.repository.DiscordAccountRepository;
import si.um.feri.dotaops.backend.notification.repository.DiscordAccountRepository.LinkedDiscordAccount;
import si.um.feri.dotaops.backend.notification.service.DiscordApiClient.Answer;
import si.um.feri.dotaops.backend.notification.service.DiscordApiClient.DiscordUnreachableException;
import si.um.feri.dotaops.backend.notification.web.DiscordLinkStartResponse;
import si.um.feri.dotaops.backend.notification.web.DiscordLinkStatusResponse;

/**
 * Links the signed-in user's Discord account, so the DotaOps bot can send that user direct messages (#176).
 *
 * <p>{@link #start} answers with Discord's consent page for the scopes {@code identify} and {@code guilds.join}.
 * Discord returns the browser to the frontend, which calls {@link #complete}: the code is exchanged, the account read,
 * the user added to the DotaOps server (the bot can only message people it shares a server with) and the account id
 * saved. The user's access token is used for those two calls and then dropped; nothing of it is stored or logged.
 * The link and a welcome direct message ("Discord connected") are written in one transaction, so a link that is saved
 * always gets its message.
 */
@Service
public class DiscordLinkService {

    private static final Logger LOGGER = LoggerFactory.getLogger(DiscordLinkService.class);
    private static final String SCOPES = "identify guilds.join";
    private static final int NAME_LIMIT = 100;
    /** Discord: the account is in as many servers as Discord allows. */
    private static final int MAX_GUILDS = 30001;
    /** Discord: the account is banned from the server. */
    private static final int BANNED = 40007;

    private final NotificationChannelProperties.Discord settings;
    private final DiscordApiClient discord;
    private final DiscordAccountRepository accounts;
    private final NotificationOutboxService notifications;
    private final CurrentUserProvider currentUserProvider;
    private final RequestRateLimiter rateLimiter;
    private final TransactionOperations transactions;
    private final Clock clock;
    private final DiscordLinkState linkState;

    @Autowired
    public DiscordLinkService(
            NotificationChannelProperties properties,
            DiscordApiClient discord,
            DiscordAccountRepository accounts,
            NotificationOutboxService notifications,
            CurrentUserProvider currentUserProvider,
            RequestRateLimiter rateLimiter,
            PlatformTransactionManager transactionManager
    ) {
        this(properties, discord, accounts, notifications, currentUserProvider, rateLimiter,
                new TransactionTemplate(transactionManager), Clock.systemUTC());
    }

    DiscordLinkService(
            NotificationChannelProperties properties,
            DiscordApiClient discord,
            DiscordAccountRepository accounts,
            NotificationOutboxService notifications,
            CurrentUserProvider currentUserProvider,
            RequestRateLimiter rateLimiter,
            TransactionOperations transactions,
            Clock clock
    ) {
        this.settings = properties.discord();
        this.discord = discord;
        this.accounts = accounts;
        this.notifications = notifications;
        this.currentUserProvider = currentUserProvider;
        this.rateLimiter = rateLimiter;
        this.transactions = transactions;
        this.clock = clock;
        this.linkState = settings.clientSecret() == null
                ? null
                : new DiscordLinkState(settings.clientSecret(), new SecureRandom());
    }

    public DiscordLinkStatusResponse status() {
        return status(currentUserProvider.requireProfileId());
    }

    public DiscordLinkStartResponse start() {
        UUID profileId = currentUserProvider.requireProfileId();
        requireAvailable();
        rateLimiter.checkDiscordLink(profileId);

        String state = linkState.issue(profileId, clock.instant().plus(settings.stateTtl()));
        return new DiscordLinkStartResponse(UriComponentsBuilder.fromUriString(settings.authorizeUrl())
                .queryParam("client_id", settings.clientId())
                .queryParam("response_type", "code")
                .queryParam("redirect_uri", settings.redirectUrl())
                .queryParam("scope", SCOPES)
                .queryParam("state", state)
                .build()
                .encode()
                .toUriString());
    }

    public DiscordLinkStatusResponse complete(String code, String state) {
        UUID profileId = currentUserProvider.requireProfileId();
        requireAvailable();
        rateLimiter.checkDiscordLink(profileId);
        if (!linkState.valid(state, profileId, clock.instant())) {
            throw new BadRequestException(
                    "This Discord link has expired or was started from another account. Start it again from your profile.");
        }

        try {
            Answer token = discord.exchangeCode(code);
            String accessToken = token.ok() ? token.text("access_token") : null;
            if (accessToken == null) {
                throw token.status() >= 400 && token.status() < 500 && token.status() != 429
                        ? new BadRequestException("Discord did not accept this sign-in. Start the link again.")
                        : unavailable();
            }

            Answer user = discord.currentUser(accessToken);
            String discordUserId = user.ok() ? user.text("id") : null;
            if (!DiscordApiClient.isSnowflake(discordUserId)) {
                throw unavailable();
            }

            joinServer(profileId, discordUserId, accessToken);
            String name = displayName(user);
            // Only the database writes are in the transaction, not the calls to Discord above.
            transactions.executeWithoutResult(status -> {
                accounts.link(profileId, discordUserId, name);
                notifications.createDiscordLinkedNotification(profileId, clock.instant());
            });
        } catch (DiscordUnreachableException exception) {
            throw unavailable();
        }

        LOGGER.info("Profile {} linked a Discord account.", profileId);
        return status(profileId);
    }

    public DiscordLinkStatusResponse unlink() {
        UUID profileId = currentUserProvider.requireProfileId();
        if (accounts.unlink(profileId) > 0) {
            LOGGER.info("Profile {} unlinked its Discord account.", profileId);
        }
        return status(profileId);
    }

    /** 201 means the user joined now, 204 that they were a member already. */
    private void joinServer(UUID profileId, String discordUserId, String accessToken) {
        Answer joined = discord.addGuildMember(discordUserId, accessToken);
        if (joined.ok()) {
            return;
        }
        if (joined.code() == MAX_GUILDS) {
            throw new BadRequestException(
                    "Your Discord account is in as many servers as Discord allows, so it cannot join the DotaOps server.");
        }
        if (joined.code() == BANNED) {
            throw new BadRequestException("Your Discord account cannot join the DotaOps server.");
        }
        // Most often the bot is missing from the server or lacks the Create Invite permission there.
        LOGGER.error("The bot could not add profile {} to the DotaOps Discord server (HTTP {}, code {}).",
                profileId, joined.status(), joined.code());
        throw unavailable();
    }

    private DiscordLinkStatusResponse status(UUID profileId) {
        Optional<LinkedDiscordAccount> account = accounts.find(profileId);
        return new DiscordLinkStatusResponse(
                settings.linkReady(),
                account.isPresent(),
                account.map(LinkedDiscordAccount::displayName).orElse(null),
                account.map(LinkedDiscordAccount::linkedAt).orElse(null));
    }

    private void requireAvailable() {
        if (!settings.linkReady()) {
            throw new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.PROVIDER_UNAVAILABLE,
                    "Discord notifications are not set up on this server.");
        }
    }

    private static ApiException unavailable() {
        return new ApiException(HttpStatus.SERVICE_UNAVAILABLE, ApiErrorCode.PROVIDER_UNAVAILABLE,
                "Discord is temporarily unavailable. Try again later.");
    }

    /** The name Discord shows for the account, without control characters, for the profile page. */
    private static String displayName(Answer user) {
        String name = user.text("global_name") != null ? user.text("global_name") : user.text("username");
        if (name == null) {
            return null;
        }
        String clean = name.replaceAll("\\p{Cntrl}+", " ").trim();
        if (clean.isEmpty()) {
            return null;
        }
        return clean.length() > NAME_LIMIT ? clean.substring(0, NAME_LIMIT) : clean;
    }
}

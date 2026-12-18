package si.um.feri.dotaops.backend.notification.service;

import java.net.URI;
import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.InOrder;
import org.springframework.http.HttpStatus;
import org.springframework.transaction.support.SimpleTransactionStatus;
import org.springframework.transaction.support.TransactionCallback;
import org.springframework.transaction.support.TransactionOperations;
import org.springframework.web.util.UriComponentsBuilder;

import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.ApiErrorCode;
import si.um.feri.dotaops.backend.common.error.ApiException;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.security.RequestRateLimiter;
import si.um.feri.dotaops.backend.config.NotificationConfig;
import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.repository.DiscordAccountRepository;
import si.um.feri.dotaops.backend.notification.repository.DiscordAccountRepository.LinkedDiscordAccount;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Reply;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Request;
import si.um.feri.dotaops.backend.notification.web.DiscordLinkStatusResponse;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowableOfType;
import static org.assertj.core.api.Assertions.tuple;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.inOrder;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * #176: linking a Discord account, against a fake of Discord's API on a local port: the OAuth calls it really makes
 * and what it does with each answer. The database side is in {@code DiscordLinkIntegrationTest}.
 */
class DiscordLinkServiceTest {

    private static final UUID PROFILE_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID OTHER_PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
    private static final String CLIENT_ID = "112233445566778899";
    private static final String CLIENT_SECRET = "test-oauth-client-secret";
    private static final String BOT_TOKEN = "test-bot-token";
    private static final String GUILD_ID = "998877665544332211";
    private static final String DISCORD_USER_ID = "123456789012345678";
    private static final String USER_ACCESS_TOKEN = "user-access-token-from-discord";
    private static final String REDIRECT_URL = "https://dotaops.example/auth/discord/callback";
    private static final String TOKEN_PATH = "/oauth2/token";
    private static final String ME_PATH = "/users/@me";
    private static final String JOIN_PATH = "/guilds/" + GUILD_ID + "/members/" + DISCORD_USER_ID;

    private final FakeHttpApi discord = new FakeHttpApi();
    private final DiscordAccountRepository accounts = mock(DiscordAccountRepository.class);
    private final NotificationOutboxService notifications = mock(NotificationOutboxService.class);
    private final CurrentUserProvider currentUser = mock(CurrentUserProvider.class);
    private final RequestRateLimiter rateLimiter = mock(RequestRateLimiter.class);
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void signedIn() {
        when(currentUser.requireProfileId()).thenReturn(PROFILE_ID);
        when(accounts.find(any())).thenReturn(Optional.empty());
    }

    @AfterEach
    void stopTheFake() {
        discord.close();
    }

    @Test
    void startAnswersWithDiscordsConsentPageForThisProfile() {
        String url = service(NOW).start().authorizationUrl();

        var query = UriComponentsBuilder.fromUriString(url).build().getQueryParams();
        assertThat(url).startsWith("https://discord.example/oauth2/authorize?");
        assertThat(query.getFirst("client_id")).isEqualTo(CLIENT_ID);
        assertThat(query.getFirst("response_type")).isEqualTo("code");
        assertThat(decoded(query.getFirst("redirect_uri"))).isEqualTo(REDIRECT_URL);
        // identify: who the account is; guilds.join: the bot may add it to the DotaOps server. Nothing more.
        assertThat(decoded(query.getFirst("scope"))).isEqualTo("identify guilds.join");
        assertThat(query.getFirst("state")).matches("[A-Za-z0-9_-]+\\.[A-Za-z0-9_-]+");
        assertThat(url).doesNotContain(CLIENT_SECRET).doesNotContain(BOT_TOKEN);
        assertThat(URI.create(url)).isNotNull();
        verify(rateLimiter).checkDiscordLink(PROFILE_ID);
        assertThat(discord.requests()).isEmpty();
    }

    @Test
    void completeLinksTheAccountAndAddsItToTheServer() throws Exception {
        discord.respond(this::working);
        linkedAfterwards("Čuki");
        String state = startedState();

        DiscordLinkStatusResponse status = service(NOW.plusSeconds(60)).complete("code-from-discord", state);

        assertThat(discord.requests()).extracting(Request::method, Request::path).containsExactly(
                tuple("POST", TOKEN_PATH), tuple("GET", ME_PATH), tuple("PUT", JOIN_PATH));

        Request token = discord.requests().get(0);
        assertThat(token.header("Authorization")).isEqualTo("Basic " + Base64.getEncoder().encodeToString(
                (CLIENT_ID + ":" + CLIENT_SECRET).getBytes(StandardCharsets.UTF_8)));
        assertThat(token.header("Content-Type")).startsWith("application/x-www-form-urlencoded");
        assertThat(token.body()).isEqualTo("grant_type=authorization_code&code=code-from-discord&redirect_uri="
                + "https%3A%2F%2Fdotaops.example%2Fauth%2Fdiscord%2Fcallback");

        // Who the account is comes from Discord with the user's own token, never from the browser.
        assertThat(discord.requests().get(1).header("Authorization")).isEqualTo("Bearer " + USER_ACCESS_TOKEN);

        Request join = discord.requests().get(2);
        assertThat(join.header("Authorization")).isEqualTo("Bot " + BOT_TOKEN);
        assertThat(objectMapper.readTree(join.body()).path("access_token").asText()).isEqualTo(USER_ACCESS_TOKEN);

        InOrder saved = inOrder(accounts, notifications);
        saved.verify(accounts).link(PROFILE_ID, DISCORD_USER_ID, "Čuki");
        saved.verify(notifications).createDiscordLinkedNotification(PROFILE_ID, NOW.plusSeconds(60));
        assertThat(status.linked()).isTrue();
        assertThat(status.available()).isTrue();
        assertThat(status.displayName()).isEqualTo("Čuki");
        verify(rateLimiter, times(2)).checkDiscordLink(PROFILE_ID);
    }

    /**
     * The link and its welcome message are written in one transaction, which starts only after Discord has answered:
     * no database connection waits on Discord, and a link that rolls back queues no message.
     */
    @Test
    void theLinkAndItsWelcomeMessageAreWrittenInOneTransactionAfterDiscordAnswered() {
        discord.respond(this::working);
        String state = startedState();
        List<String> events = new ArrayList<>();
        TransactionOperations recording = new TransactionOperations() {
            @Override
            public <T> T execute(TransactionCallback<T> action) {
                events.add("begin after " + discord.requests().size() + " Discord calls");
                T result = action.doInTransaction(new SimpleTransactionStatus());
                events.add("commit");
                return result;
            }
        };
        doAnswer(invocation -> {
            events.add("link");
            return null;
        }).when(accounts).link(PROFILE_ID, DISCORD_USER_ID, "Čuki");
        when(notifications.createDiscordLinkedNotification(PROFILE_ID, NOW)).thenAnswer(invocation -> {
            events.add("welcome");
            return true;
        });

        service(NOW, recording).complete("code-from-discord", state);

        assertThat(events).containsExactly("begin after 3 Discord calls", "link", "welcome", "commit");
    }

    /** 204: the user was in the DotaOps server already. */
    @Test
    void anAccountThatIsAlreadyInTheServerIsLinked() {
        discord.respond(request -> JOIN_PATH.equals(request.path()) ? FakeHttpApi.empty(204) : working(request));

        service(NOW).complete("code-from-discord", startedState());

        verify(accounts).link(PROFILE_ID, DISCORD_USER_ID, "Čuki");
    }

    /** An account without a display name is shown by its username; control characters never reach the page. */
    @Test
    void theNameFallsBackToTheUsernameAndIsCleaned() {
        discord.respond(request -> ME_PATH.equals(request.path())
                ? FakeHttpApi.json(200, "{\"id\":\"" + DISCORD_USER_ID
                        + "\",\"username\":\"cuki\\u0000\\n_dota\",\"global_name\":null}")
                : working(request));

        service(NOW).complete("code-from-discord", startedState());

        verify(accounts).link(PROFILE_ID, DISCORD_USER_ID, "cuki _dota");
    }

    /**
     * Link CSRF: an attacker starts a link, approves it with their own Discord account and has the victim open the
     * callback. The victim is signed in, but the state names the attacker's profile, so nothing is linked and
     * Discord is not even asked.
     */
    @Test
    void aLinkStartedFromAnotherProfileIsRefusedBeforeAnyCall() {
        when(currentUser.requireProfileId()).thenReturn(OTHER_PROFILE_ID);
        String attackersState = startedState();
        when(currentUser.requireProfileId()).thenReturn(PROFILE_ID);
        discord.respond(this::working);

        BadRequestException refused = catchThrowableOfType(
                BadRequestException.class, () -> service(NOW).complete("attackers-code", attackersState));

        assertThat(refused).hasMessageContaining("expired or was started from another account");
        assertThat(discord.requests()).isEmpty();
        verify(accounts, never()).link(any(), any(), any());
    }

    @Test
    void aLinkThatTookTooLongIsRefused() {
        String state = startedState();
        discord.respond(this::working);

        BadRequestException refused = catchThrowableOfType(BadRequestException.class,
                () -> service(NOW.plus(Duration.ofMinutes(10))).complete("code-from-discord", state));

        assertThat(refused).isNotNull();
        assertThat(discord.requests()).isEmpty();
        verify(accounts, never()).link(any(), any(), any());
    }

    @Test
    void aStateThatWasNotIssuedHereIsRefused() {
        discord.respond(this::working);

        for (String state : new String[] {"made-up", "abc.def", ""}) {
            assertThat(catchThrowableOfType(BadRequestException.class,
                    () -> service(NOW).complete("code-from-discord", state))).isNotNull();
        }
        assertThat(discord.requests()).isEmpty();
        verify(accounts, never()).link(any(), any(), any());
    }

    /** A code is good once and for a short time; a second use or a made-up one is the user's to redo. */
    @Test
    void aCodeDiscordDoesNotAcceptIsABadRequest() {
        discord.respond(request -> FakeHttpApi.json(400,
                "{\"error\":\"invalid_grant\",\"error_description\":\"Invalid \\\"code\\\" in request.\"}"));

        BadRequestException refused = catchThrowableOfType(
                BadRequestException.class, () -> service(NOW).complete("used-code", startedState()));

        assertThat(refused).hasMessage("Discord did not accept this sign-in. Start the link again.");
        assertThat(discord.requests()).extracting(Request::path).containsExactly(TOKEN_PATH);
        verify(accounts, never()).link(any(), any(), any());
    }

    @Test
    void aTokenEndpointThatFailsIsDiscordsFaultNotTheUsers() {
        for (int status : new int[] {429, 500, 503}) {
            discord.reset();
            discord.respond(request -> FakeHttpApi.json(status, "{}"));

            assertUnavailable(() -> service(NOW).complete("code-from-discord", startedState()));
        }
        verify(accounts, never()).link(any(), any(), any());
    }

    @Test
    void anAnswerWithoutAnAccountIdLinksNothing() {
        discord.respond(request -> ME_PATH.equals(request.path())
                ? FakeHttpApi.json(200, "{\"id\":\"not-an-id\",\"username\":\"cuki\"}")
                : working(request));

        assertUnavailable(() -> service(NOW).complete("code-from-discord", startedState()));

        assertThat(discord.requests()).extracting(Request::path).containsExactly(TOKEN_PATH, ME_PATH);
        verify(accounts, never()).link(any(), any(), any());
    }

    /**
     * The bot can only message people it shares a server with. If it cannot add the user (it is not in the server,
     * or lacks the permission there), the account is not linked: a link that can never deliver would only queue rows
     * that fail.
     */
    @Test
    void anAccountTheBotCannotAddToTheServerIsNotLinked() {
        discord.respond(request -> JOIN_PATH.equals(request.path())
                ? FakeHttpApi.json(403, "{\"message\":\"Missing Permissions\",\"code\":50013}")
                : working(request));

        assertUnavailable(() -> service(NOW).complete("code-from-discord", startedState()));

        verify(accounts, never()).link(any(), any(), any());
        verify(notifications, never()).createDiscordLinkedNotification(any(), any());
    }

    @Test
    void anAccountInTooManyServersIsToldSo() {
        discord.respond(request -> JOIN_PATH.equals(request.path())
                ? FakeHttpApi.json(400, "{\"message\":\"Maximum number of guilds reached (100)\",\"code\":30001}")
                : working(request));

        BadRequestException refused = catchThrowableOfType(
                BadRequestException.class, () -> service(NOW).complete("code-from-discord", startedState()));

        assertThat(refused).hasMessageContaining("as many servers as Discord allows");
        verify(accounts, never()).link(any(), any(), any());
    }

    @Test
    void anAccountBannedFromTheServerIsNotLinked() {
        discord.respond(request -> JOIN_PATH.equals(request.path())
                ? FakeHttpApi.json(403, "{\"message\":\"The user is banned from this guild.\",\"code\":40007}")
                : working(request));

        BadRequestException refused = catchThrowableOfType(
                BadRequestException.class, () -> service(NOW).complete("code-from-discord", startedState()));

        assertThat(refused).hasMessage("Your Discord account cannot join the DotaOps server.");
        verify(accounts, never()).link(any(), any(), any());
    }

    @Test
    void anAccountThatBelongsToAnotherProfileIsAConflict() {
        discord.respond(this::working);
        doThrow(new ConflictException("This Discord account is already connected to another DotaOps profile."))
                .when(accounts).link(PROFILE_ID, DISCORD_USER_ID, "Čuki");

        ConflictException conflict = catchThrowableOfType(
                ConflictException.class, () -> service(NOW).complete("code-from-discord", startedState()));

        assertThat(conflict).hasMessage("This Discord account is already connected to another DotaOps profile.");
        // The bot would otherwise greet the account's owner on behalf of another profile.
        verify(notifications, never()).createDiscordLinkedNotification(any(), any());
    }

    @Test
    void discordThatCannotBeReachedIsUnavailableWithoutDetails() {
        String state = startedState();
        discord.close();

        ApiException unavailable = assertUnavailable(() -> service(NOW).complete("code-from-discord", state));

        assertThat(unavailable.getMessage())
                .doesNotContain("127.0.0.1")
                .doesNotContain(CLIENT_SECRET)
                .doesNotContain(BOT_TOKEN);
        verify(accounts, never()).link(any(), any(), any());
    }

    /** No error the user can see may carry the user's Discord token, the client secret or the bot token. */
    @Test
    void noFailureQuotesASecret() {
        String state = startedState();
        for (String failingPath : new String[] {TOKEN_PATH, ME_PATH, JOIN_PATH}) {
            discord.respond(request -> failingPath.equals(request.path())
                    ? FakeHttpApi.json(403, "{\"message\":\"" + USER_ACCESS_TOKEN + " " + CLIENT_SECRET + " "
                            + BOT_TOKEN + "\",\"code\":50001}")
                    : working(request));

            ApiException failure = catchThrowableOfType(
                    ApiException.class, () -> service(NOW).complete("code-from-discord", state));

            assertThat(failure).as("a failure of %s", failingPath).isNotNull();
            assertThat(failure.getMessage())
                    .doesNotContain(USER_ACCESS_TOKEN)
                    .doesNotContain(CLIENT_SECRET)
                    .doesNotContain(BOT_TOKEN);
        }
    }

    @Test
    void linkingIsUnavailableUntilTheChannelIsComplete() {
        DiscordLinkService notSetUp = new DiscordLinkService(
                NotificationChannelProperties.defaults(), null, accounts, notifications, currentUser, rateLimiter,
                TransactionOperations.withoutTransaction(), Clock.fixed(NOW, ZoneOffset.UTC));

        assertThat(notSetUp.status().available()).isFalse();
        ApiException start = assertUnavailable(notSetUp::start);
        assertThat(start).hasMessage("Discord notifications are not set up on this server.");
        assertUnavailable(() -> notSetUp.complete("code", "state"));
        verify(rateLimiter, never()).checkDiscordLink(any());
    }

    /** Unlinking needs nothing from Discord, so it works even when the channel is switched off. */
    @Test
    void unlinkRemovesTheAccountAndAnswersWithTheStatus() {
        when(accounts.unlink(PROFILE_ID)).thenReturn(1);

        DiscordLinkStatusResponse status = service(NOW).unlink();

        verify(accounts).unlink(PROFILE_ID);
        assertThat(status.linked()).isFalse();
        assertThat(discord.requests()).isEmpty();
    }

    @Test
    void statusShowsTheLinkedAccountsNameButNotItsId() {
        OffsetDateTime linkedAt = OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC);
        when(accounts.find(PROFILE_ID))
                .thenReturn(Optional.of(new LinkedDiscordAccount(DISCORD_USER_ID, "Čuki", linkedAt)));

        DiscordLinkStatusResponse status = service(NOW).status();

        assertThat(status).isEqualTo(new DiscordLinkStatusResponse(true, true, "Čuki", linkedAt));
        assertThat(status.toString()).doesNotContain(DISCORD_USER_ID);
    }

    private String startedState() {
        String url = service(NOW).start().authorizationUrl();
        return UriComponentsBuilder.fromUriString(url).build().getQueryParams().getFirst("state");
    }

    /** From the moment the account is linked, the repository finds it. */
    private void linkedAfterwards(String name) {
        doAnswer(invocation -> {
            when(accounts.find(PROFILE_ID)).thenReturn(Optional.of(new LinkedDiscordAccount(
                    DISCORD_USER_ID, name, OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC))));
            return null;
        }).when(accounts).link(PROFILE_ID, DISCORD_USER_ID, name);
    }

    private ApiException assertUnavailable(Runnable call) {
        ApiException failure = catchThrowableOfType(ApiException.class, call::run);
        assertThat(failure).as("the call must fail").isNotNull();
        assertThat(failure.getStatus()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
        assertThat(failure.getCode()).isEqualTo(ApiErrorCode.PROVIDER_UNAVAILABLE);
        return failure;
    }

    private Reply working(Request request) {
        if (TOKEN_PATH.equals(request.path())) {
            return FakeHttpApi.json(200, "{\"access_token\":\"" + USER_ACCESS_TOKEN
                    + "\",\"token_type\":\"Bearer\",\"expires_in\":604800,\"scope\":\"identify guilds.join\"}");
        }
        if (ME_PATH.equals(request.path())) {
            return FakeHttpApi.json(200, "{\"id\":\"" + DISCORD_USER_ID
                    + "\",\"username\":\"cuki_dota\",\"global_name\":\"Čuki\"}");
        }
        if (JOIN_PATH.equals(request.path())) {
            return FakeHttpApi.json(201, "{\"user\":{\"id\":\"" + DISCORD_USER_ID + "\"}}");
        }
        return FakeHttpApi.json(404, "{\"message\":\"404: Not Found\",\"code\":0}");
    }

    private DiscordLinkService service(Instant now) {
        return service(now, TransactionOperations.withoutTransaction());
    }

    private DiscordLinkService service(Instant now, TransactionOperations transactions) {
        NotificationChannelProperties properties = new NotificationChannelProperties(
                "https://dotaops.example",
                null,
                new NotificationChannelProperties.Discord(
                        true, BOT_TOKEN, CLIENT_ID, CLIENT_SECRET, GUILD_ID, REDIRECT_URL, discord.baseUrl(),
                        "https://discord.example/oauth2/authorize", Duration.ofMinutes(10), Duration.ofSeconds(2),
                        Duration.ofMillis(500)));
        return new DiscordLinkService(
                properties,
                new DiscordApiClient(properties, NotificationConfig.restClientBuilder(
                        properties.discord().connectTimeout(), properties.discord().readTimeout())),
                accounts,
                notifications,
                currentUser,
                rateLimiter,
                transactions,
                Clock.fixed(now, ZoneOffset.UTC));
    }

    private static String decoded(String value) {
        return URLDecoder.decode(value, StandardCharsets.UTF_8);
    }
}

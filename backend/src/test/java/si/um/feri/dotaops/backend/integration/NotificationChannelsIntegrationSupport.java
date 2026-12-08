package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.context.TestPropertySource;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi;

/**
 * The backend on a real database with the email and Discord channels switched on (#176) and pointed at two fake APIs
 * on local ports, one standing in for Resend and one for Discord. No call leaves the machine, and the keys are
 * test-only values that a developer's {@code .env} cannot replace.
 *
 * <p>The fakes live as long as the test JVM, so the test classes that extend this one share one Spring context; each
 * test starts with empty fakes.
 *
 * <p>Each test class carries {@code @EnabledIfEnvironmentVariable} for {@code SUPABASE_DB_URL} itself: JUnit does not
 * inherit that condition from a superclass, and without it the class would run, and fail, in the unit test job.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
abstract class NotificationChannelsIntegrationSupport extends PostgresIntegrationTestSupport {

    protected static final String SITE = "https://dotaops.example";
    protected static final String EMAIL_KEY = "re_test_only_key";
    protected static final String EMAIL_SENDER = "DotaOps <onboarding@resend.dev>";
    protected static final String BOT_TOKEN = "test-bot-token";
    protected static final String CLIENT_ID = "112233445566778899";
    protected static final String CLIENT_SECRET = "test-oauth-client-secret";
    protected static final String GUILD_ID = "998877665544332211";
    protected static final String REDIRECT_URL = SITE + "/auth/discord/callback";

    protected static final FakeHttpApi RESEND = new FakeHttpApi();
    protected static final FakeHttpApi DISCORD = new FakeHttpApi();

    @DynamicPropertySource
    static void channelsOnAgainstTheFakes(DynamicPropertyRegistry registry) {
        registry.add("dotaops.notifications.frontend-base-url", () -> SITE);
        registry.add("dotaops.notifications.email.enabled", () -> "true");
        registry.add("dotaops.notifications.email.api-key", () -> EMAIL_KEY);
        registry.add("dotaops.notifications.email.from", () -> EMAIL_SENDER);
        registry.add("dotaops.notifications.email.api-base-url", RESEND::baseUrl);
        registry.add("dotaops.notifications.discord.enabled", () -> "true");
        registry.add("dotaops.notifications.discord.bot-token", () -> BOT_TOKEN);
        registry.add("dotaops.notifications.discord.client-id", () -> CLIENT_ID);
        registry.add("dotaops.notifications.discord.client-secret", () -> CLIENT_SECRET);
        registry.add("dotaops.notifications.discord.guild-id", () -> GUILD_ID);
        registry.add("dotaops.notifications.discord.redirect-url", () -> REDIRECT_URL);
        registry.add("dotaops.notifications.discord.api-base-url", DISCORD::baseUrl);
        registry.add("dotaops.notifications.discord.authorize-url", () -> "https://discord.example/oauth2/authorize");
        registry.add("dotaops.notifications.discord.state-ttl", () -> "10m");
    }

    @BeforeEach
    void emptyTheFakes() {
        RESEND.reset();
        DISCORD.reset();
    }

    /** A Discord account id nobody else in the database has. */
    protected static String uniqueDiscordUserId() {
        long value = Math.abs(UUID.randomUUID().getLeastSignificantBits() % 100_000_000_000_000_000L);
        return "1" + String.format("%017d", value);
    }

    protected static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }

    /** Runs the body in a transaction that is always rolled back; the requests and the processor join it. */
    protected void rolledBack(ThrowingBody body) {
        inRolledBackTransaction(() -> {
            try {
                body.run();
            } catch (RuntimeException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return null;
        });
    }

    @FunctionalInterface
    protected interface ThrowingBody {
        void run() throws Exception;
    }
}

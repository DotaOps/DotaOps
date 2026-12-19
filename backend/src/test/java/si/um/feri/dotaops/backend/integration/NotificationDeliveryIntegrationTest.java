package si.um.feri.dotaops.backend.integration;

import java.nio.ByteBuffer;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.notification.repository.DiscordAccountRepository;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxProcessor;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxService;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Reply;
import si.um.feri.dotaops.backend.notification.support.FakeHttpApi.Request;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistration;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistrationStatus;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Email and Discord delivery (37. Implementiraj email in Discord notification providerja) from the event to the
 * provider's API, on a real database and against fakes of Resend and Discord: one event becomes one row per channel,
 * the worker's run sends each row once, a transient failure is retried without a second delivery, a permanent one
 * ends the row, and no address or key is stored with a row.
 */
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class NotificationDeliveryIntegrationTest extends NotificationChannelsIntegrationSupport {

    private static final String DM_CHANNEL_ID = "876543210987654321";

    @Autowired
    private NotificationOutboxService notifications;

    @Autowired
    private NotificationOutboxProcessor processor;

    @Autowired
    private DiscordAccountRepository discordAccounts;

    @Autowired
    private MockMvc mockMvc;

    private final ObjectMapper objectMapper = new ObjectMapper();

    /** Acceptance: a notification is delivered by email and on Discord. */
    @Test
    void anApprovedRegistrationIsDeliveredInAppByEmailAndAsADiscordMessage() {
        rolledBack(() -> {
            Recipient captain = captainWithEmailAndDiscord();
            RESEND.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));
            DISCORD.respond(NotificationDeliveryIntegrationTest::workingDiscord);

            notifications.createTeamApplicationApprovedNotification(registration(captain.profileId()));
            process(captain.profileId());

            assertThat(rows(captain.profileId())).extracting(Row::channel, Row::status)
                    .containsExactlyInAnyOrder(
                            tuple("in_app", "delivered"),
                            tuple("email", "delivered"),
                            tuple("discord", "delivered"));

            Row emailRow = row(captain.profileId(), "email");
            List<Request> emails = emailsFor(emailRow.id());
            assertThat(emails).hasSize(1);
            assertThat(emails.get(0).header("Authorization")).isEqualTo("Bearer " + EMAIL_KEY);
            JsonNode email = objectMapper.readTree(emails.get(0).body());
            assertThat(email.path("from").asText()).isEqualTo(EMAIL_SENDER);
            assertThat(email.path("to")).hasSize(1);
            assertThat(email.path("to").get(0).asText()).isEqualTo(captain.email());
            assertThat(email.path("subject").asText()).isEqualTo("DotaOps: Team approved");
            assertThat(email.path("text").asText())
                    .contains("Your team Čuki Šiške was approved for the tournament Žabji pokal.")
                    .contains("Open tournament: " + SITE + "/turnirji/zabji-pokal");

            Row discordRow = row(captain.profileId(), "discord");
            List<Request> opened = DISCORD.requests().stream()
                    .filter(request -> "/users/@me/channels".equals(request.path()))
                    .filter(request -> request.body().contains(captain.discordUserId()))
                    .toList();
            assertThat(opened).hasSize(1);
            assertThat(opened.get(0).header("Authorization")).isEqualTo("Bot " + BOT_TOKEN);
            List<JsonNode> messages = messagesFor(discordRow.id());
            assertThat(messages).hasSize(1);
            assertThat(messages.get(0).path("embeds").get(0).path("title").asText()).isEqualTo("Team approved");
            assertThat(messages.get(0).path("embeds").get(0).path("url").asText())
                    .isEqualTo(SITE + "/turnirji/zabji-pokal");
            assertThat(messages.get(0).path("enforce_nonce").asBoolean()).isTrue();

            // A second run finds nothing to send: a delivered row is never sent again.
            process(captain.profileId());
            assertThat(emailsFor(emailRow.id())).hasSize(1);
            assertThat(messagesFor(discordRow.id())).hasSize(1);
        });
    }

    /**
     * Acceptance: a test notification is delivered by email and on Discord. An admin asks for one, it goes to that
     * admin on every channel that reaches them, and each asking is a new event.
     */
    @Test
    void anAdminsTestNotificationIsDeliveredOnEveryChannel() {
        rolledBack(() -> {
            UUID authUserId = UUID.randomUUID();
            UUID profileId = upsertProfile(authUserId, "admin");
            String discordUserId = uniqueDiscordUserId();
            discordAccounts.link(profileId, discordUserId, "Čuki");
            RESEND.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));
            DISCORD.respond(NotificationDeliveryIntegrationTest::workingDiscord);

            mockMvc.perform(post("/api/admin/notifications/test").header("Authorization", bearer(authUserId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.channels.length()").value(3))
                    .andExpect(jsonPath("$.data.channels[0]").value("in_app"))
                    .andExpect(jsonPath("$.data.channels[1]").value("email"))
                    .andExpect(jsonPath("$.data.channels[2]").value("discord"));
            process(profileId);

            assertThat(rows(profileId)).extracting(Row::channel, Row::status)
                    .containsExactlyInAnyOrder(
                            tuple("in_app", "delivered"),
                            tuple("email", "delivered"),
                            tuple("discord", "delivered"));
            List<Request> emails = emailsFor(row(profileId, "email").id());
            assertThat(emails).hasSize(1);
            JsonNode email = objectMapper.readTree(emails.get(0).body());
            assertThat(email.path("to").get(0).asText()).isEqualTo(authUserId + "@integration.test");
            assertThat(email.path("subject").asText()).isEqualTo("DotaOps: Test notification");
            assertThat(email.path("text").asText()).contains("This is a test notification from DotaOps.");
            List<JsonNode> messages = messagesFor(row(profileId, "discord").id());
            assertThat(messages).hasSize(1);
            assertThat(messages.get(0).path("embeds").get(0).path("title").asText()).isEqualTo("Test notification");

            // Asking again is a new event, not a duplicate of the first.
            mockMvc.perform(post("/api/admin/notifications/test").header("Authorization", bearer(authUserId)))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.channels.length()").value(3));
            assertThat(rows(profileId)).hasSize(6);
        });
    }

    /** The test notification is an admin tool: a player's request queues nothing. */
    @Test
    void aPlayerCannotQueueATestNotification() {
        rolledBack(() -> {
            UUID authUserId = UUID.randomUUID();
            UUID profileId = upsertProfile(authUserId, "player");

            mockMvc.perform(post("/api/admin/notifications/test").header("Authorization", bearer(authUserId)))
                    .andExpect(status().isForbidden());

            assertThat(rows(profileId)).isEmpty();
        });
    }

    /** The same event reported twice (a retried request) writes no second row on any channel. */
    @Test
    void theSameEventIsQueuedOncePerChannel() {
        rolledBack(() -> {
            Recipient captain = captainWithEmailAndDiscord();
            TournamentRegistration registration = registration(captain.profileId());

            notifications.createTeamApplicationApprovedNotification(registration);
            notifications.createTeamApplicationApprovedNotification(registration);

            assertThat(rows(captain.profileId())).extracting(Row::channel)
                    .containsExactlyInAnyOrder("in_app", "email", "discord");
        });
    }

    /**
     * A profile that signs in only with Steam has no email, and one that linked no Discord account cannot be reached
     * there: it gets the in-app notification and nothing waits in the queue to fail.
     */
    @Test
    void aRecipientWithoutAnAddressOrALinkedAccountGetsOnlyTheInAppRow() {
        rolledBack(() -> {
            UUID steamOnlyProfileId = jdbcTemplate.queryForObject(
                    "insert into public.profiles (nickname) values (?) returning id", UUID.class,
                    "it_" + uniqueSuffix());

            notifications.createTeamApplicationApprovedNotification(registration(steamOnlyProfileId));
            process(steamOnlyProfileId);

            assertThat(rows(steamOnlyProfileId)).extracting(Row::channel, Row::status)
                    .containsExactly(tuple("in_app", "delivered"));
        });
    }

    /**
     * Acceptance: a transient error is retried, and the retry makes no second delivery. Resend limits the first
     * request; the row goes back to the queue, not before the wait Resend named, and the second request carries the
     * same Idempotency-Key.
     */
    @Test
    void aRateLimitedEmailIsRetriedWithTheSameKeyAndDeliveredOnce() {
        rolledBack(() -> {
            Recipient captain = captainWithEmailAndDiscord();
            DISCORD.respond(NotificationDeliveryIntegrationTest::workingDiscord);
            RESEND.respond(request -> FakeHttpApi.json(429,
                    "{\"statusCode\":429,\"name\":\"rate_limit_exceeded\",\"message\":\"Too many requests\"}",
                    Map.of("Retry-After", "600")));

            notifications.createTeamApplicationApprovedNotification(registration(captain.profileId()));
            process(captain.profileId());

            Row limited = row(captain.profileId(), "email");
            assertThat(limited.status()).isEqualTo("queued");
            assertThat(limited.attemptCount()).isEqualTo(1);
            assertThat(limited.lastError()).isEqualTo("The email provider is limiting requests (rate_limit_exceeded).");
            // Ten minutes, as Resend asked, not the one-minute backoff of a first failure.
            assertThat(limited.nextAttemptAt()).isAfter(OffsetDateTime.now(ZoneOffset.UTC).plusMinutes(9));
            assertThat(row(captain.profileId(), "in_app").status()).isEqualTo("delivered");
            assertThat(row(captain.profileId(), "discord").status()).isEqualTo("delivered");

            // Not due yet: another run leaves it alone.
            processor.processQueued();
            assertThat(emailsFor(limited.id())).hasSize(1);

            RESEND.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));
            process(captain.profileId());

            Row delivered = row(captain.profileId(), "email");
            assertThat(delivered.status()).isEqualTo("delivered");
            assertThat(delivered.lastError()).isNull();
            List<Request> requests = emailsFor(limited.id());
            assertThat(requests).hasSize(2);
            assertThat(requests.get(0).body()).isEqualTo(requests.get(1).body());
            assertThat(messagesFor(row(captain.profileId(), "discord").id())).hasSize(1);
        });
    }

    /**
     * Acceptance: a permanent error ends the row, and nothing sensitive is kept. Resend refuses the recipient and
     * quotes the address; the row fails at once, and neither its error nor its payload holds an address.
     */
    @Test
    void anAddressTheProviderRefusesEndsTheRowWithoutTheAddressInIt() {
        rolledBack(() -> {
            Recipient captain = captainWithEmailAndDiscord();
            DISCORD.respond(NotificationDeliveryIntegrationTest::workingDiscord);
            RESEND.respond(request -> FakeHttpApi.json(403,
                    "{\"statusCode\":403,\"name\":\"validation_error\",\"message\":\"You can only send testing emails "
                            + "to your own email address, not " + captain.email() + ".\"}"));

            notifications.createTeamApplicationApprovedNotification(registration(captain.profileId()));
            process(captain.profileId());

            Row refused = row(captain.profileId(), "email");
            assertThat(refused.status()).isEqualTo("failed");
            assertThat(refused.attemptCount()).isEqualTo(1);
            assertThat(refused.lastError())
                    .isEqualTo("The email provider rejected the message (HTTP 403, validation_error).");

            // A failed row is not retried.
            process(captain.profileId());
            assertThat(emailsFor(refused.id())).hasSize(1);

            String stored = jdbcTemplate.queryForObject(
                    """
                    select string_agg(coalesce(title, '') || coalesce(message, '') || payload::text
                             || coalesce(last_error, '') || coalesce(event_key, ''), ' ')
                    from public.notification_outbox
                    where recipient_profile_id = ?
                    """,
                    String.class,
                    captain.profileId());
            assertThat(stored)
                    .doesNotContain(captain.email())
                    .doesNotContain(captain.discordUserId())
                    .doesNotContain(EMAIL_KEY)
                    .doesNotContain(BOT_TOKEN);
            assertThat(row(captain.profileId(), "in_app").status()).isEqualTo("delivered");
            assertThat(row(captain.profileId(), "discord").status()).isEqualTo("delivered");
        });
    }

    /** The user closed direct messages or blocked the bot: Discord's 50007 cannot be retried away. */
    @Test
    void aRecipientWhoTakesNoDirectMessagesEndsTheDiscordRow() {
        rolledBack(() -> {
            Recipient captain = captainWithEmailAndDiscord();
            RESEND.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));
            DISCORD.respond(request -> request.path().endsWith("/messages")
                    ? FakeHttpApi.json(403, "{\"message\":\"Cannot send messages to this user\",\"code\":50007}")
                    : workingDiscord(request));

            notifications.createTeamApplicationApprovedNotification(registration(captain.profileId()));
            process(captain.profileId());

            Row closed = row(captain.profileId(), "discord");
            assertThat(closed.status()).isEqualTo("failed");
            assertThat(closed.lastError()).isEqualTo("The recipient does not accept direct messages from the bot.");
            assertThat(row(captain.profileId(), "email").status()).isEqualTo("delivered");
            assertThat(row(captain.profileId(), "in_app").status()).isEqualTo("delivered");
        });
    }

    /**
     * Acceptance: a provider that is down never marks a row delivered. Discord answers 503 until the attempts run
     * out; the row is retried with the same nonce every time and ends as failed.
     */
    @Test
    void aProviderThatStaysDownEndsTheRowAsFailedAfterTheLastAttempt() {
        rolledBack(() -> {
            Recipient captain = captainWithEmailAndDiscord();
            RESEND.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));
            DISCORD.respond(request -> request.path().endsWith("/messages")
                    ? FakeHttpApi.json(503, "upstream connect error")
                    : workingDiscord(request));

            notifications.createTeamApplicationApprovedNotification(registration(captain.profileId()));
            process(captain.profileId());

            Row first = row(captain.profileId(), "discord");
            assertThat(first.status()).isEqualTo("queued");
            assertThat(first.attemptCount()).isEqualTo(1);
            assertThat(first.lastError()).isEqualTo("Discord failed (HTTP 503).");

            for (int attempt = 2; attempt <= 5; attempt++) {
                process(captain.profileId());
            }

            Row last = row(captain.profileId(), "discord");
            assertThat(last.status()).isEqualTo("failed");
            assertThat(last.attemptCount()).isEqualTo(5);
            List<JsonNode> attempts = messagesFor(first.id());
            assertThat(attempts).hasSize(5);
            assertThat(attempts).extracting(message -> message.path("nonce").asText()).containsOnly(
                    attempts.get(0).path("nonce").asText());

            process(captain.profileId());
            assertThat(messagesFor(first.id())).hasSize(5);
        });
    }

    /**
     * The Discord account is read when the row is sent, not when it is queued: after the user unlinks, a row already
     * in the queue is not sent to the old account, and a new event queues no Discord row.
     */
    @Test
    void unlinkingStopsMessagesAlreadyInTheQueue() {
        rolledBack(() -> {
            Recipient captain = captainWithEmailAndDiscord();
            RESEND.respond(request -> FakeHttpApi.json(200, "{\"id\":\"4ef2f6a1-0000-4000-8000-000000000000\"}"));
            DISCORD.respond(NotificationDeliveryIntegrationTest::workingDiscord);

            notifications.createTeamApplicationApprovedNotification(registration(captain.profileId()));
            discordAccounts.unlink(captain.profileId());
            process(captain.profileId());

            Row unsent = row(captain.profileId(), "discord");
            assertThat(unsent.status()).isEqualTo("failed");
            assertThat(unsent.lastError()).isEqualTo("The recipient has no linked Discord account.");
            assertThat(DISCORD.requests()).noneMatch(request -> request.body().contains(captain.discordUserId()));

            notifications.createTeamApplicationRejectedNotification(registration(captain.profileId()));
            assertThat(rows(captain.profileId())).extracting(Row::channel)
                    .containsExactlyInAnyOrder("in_app", "email", "discord", "in_app", "email");
        });
    }

    private Recipient captainWithEmailAndDiscord() {
        UUID authUserId = UUID.randomUUID();
        UUID profileId = upsertProfile(authUserId, "player");
        String discordUserId = uniqueDiscordUserId();
        discordAccounts.link(profileId, discordUserId, "Čuki");
        return new Recipient(profileId, authUserId + "@integration.test", discordUserId);
    }

    /** Makes this recipient's queued rows due and runs the worker until it has nothing left to do. */
    private void process(UUID profileId) {
        jdbcTemplate.update(
                """
                update public.notification_outbox
                set next_attempt_at = now() - interval '1 second',
                    available_at = now() - interval '1 second'
                where recipient_profile_id = ?
                  and status = 'queued'
                """,
                profileId);
        for (int run = 0; run < 200; run++) {
            // A row that fails goes back with its next attempt ahead, so each due row is tried once and the queue
            // empties, whatever other tests left in it.
            if (processor.processQueued().processedCount() == 0) {
                return;
            }
        }
        throw new AssertionError("The notification queue did not drain.");
    }

    private List<Row> rows(UUID profileId) {
        return jdbcTemplate.query(
                """
                select id, channel::text as channel, status::text as status, attempt_count, last_error,
                       next_attempt_at
                from public.notification_outbox
                where recipient_profile_id = ?
                order by created_at, id
                """,
                (resultSet, rowNumber) -> new Row(
                        resultSet.getObject("id", UUID.class),
                        resultSet.getString("channel"),
                        resultSet.getString("status"),
                        resultSet.getInt("attempt_count"),
                        resultSet.getString("last_error"),
                        resultSet.getObject("next_attempt_at", OffsetDateTime.class)),
                profileId);
    }

    private Row row(UUID profileId, String channel) {
        return rows(profileId).stream()
                .filter(row -> row.channel().equals(channel))
                .findFirst()
                .orElseThrow(() -> new AssertionError("No " + channel + " row for " + profileId));
    }

    /** The requests the fake Resend got for one outbox row, found by the row's Idempotency-Key. */
    private static List<Request> emailsFor(UUID notificationId) {
        return RESEND.requests().stream()
                .filter(request -> notificationId.toString().equals(request.header("Idempotency-Key")))
                .toList();
    }

    /** The messages the fake Discord got for one outbox row, found by the row's nonce. */
    private List<JsonNode> messagesFor(UUID notificationId) {
        String nonce = nonce(notificationId);
        return DISCORD.requests().stream()
                .filter(request -> request.path().endsWith("/messages"))
                .map(this::json)
                .filter(message -> nonce.equals(message.path("nonce").asText()))
                .toList();
    }

    private JsonNode json(Request request) {
        try {
            return objectMapper.readTree(request.body());
        } catch (Exception exception) {
            throw new IllegalStateException(exception);
        }
    }

    /** As the provider builds it: the id's sixteen bytes in URL-safe Base64, 22 characters. */
    private static String nonce(UUID notificationId) {
        ByteBuffer bytes = ByteBuffer.allocate(16)
                .putLong(notificationId.getMostSignificantBits())
                .putLong(notificationId.getLeastSignificantBits());
        return Base64.getUrlEncoder().withoutPadding().encodeToString(bytes.array());
    }

    private static Reply workingDiscord(Request request) {
        if ("/users/@me/channels".equals(request.path())) {
            return FakeHttpApi.json(200, "{\"id\":\"" + DM_CHANNEL_ID + "\",\"type\":1}");
        }
        if (request.path().equals("/channels/" + DM_CHANNEL_ID + "/messages")) {
            return FakeHttpApi.json(200, "{\"id\":\"998877665544332211\",\"channel_id\":\"" + DM_CHANNEL_ID + "\"}");
        }
        return FakeHttpApi.json(404, "{\"message\":\"404: Not Found\",\"code\":0}");
    }

    private static TournamentRegistration registration(UUID captainProfileId) {
        OffsetDateTime now = OffsetDateTime.now(ZoneOffset.UTC);
        return new TournamentRegistration(
                UUID.randomUUID(),
                1,
                UUID.randomUUID(),
                "zabji-pokal",
                "Žabji pokal",
                UUID.randomUUID(),
                "Čuki Šiške",
                "CS",
                "cuki-siske",
                captainProfileId,
                "Captain",
                TournamentRegistrationStatus.APPROVED,
                null,
                null,
                null,
                now,
                null,
                null,
                null,
                now.minusHours(2),
                now);
    }

    private record Recipient(UUID profileId, String email, String discordUserId) {
    }

    private record Row(UUID id, String channel, String status, int attemptCount, String lastError,
            OffsetDateTime nextAttemptAt) {
    }
}

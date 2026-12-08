package si.um.feri.dotaops.backend.integration;

import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.notification.service.NotificationOutboxWriter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.not;
import static org.hamcrest.Matchers.hasItem;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The notification inbox (36. Implementiraj Notification Inbox in admin diagnostiko) on a real database. Each test
 * seeds, in a rolled-back transaction that the requests join: 25 in-app notifications for the player, one minute
 * apart, the fourth newest already read; one email row for the player, which the inbox never shows; and two unread
 * in-app notifications for another user.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
class NotificationInboxIntegrationTest extends PostgresIntegrationTestSupport {

    private static final int MINE = 25;

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private NotificationOutboxWriter writer;

    /** {@code mine}: the player's in-app notifications, newest first. */
    private record Fixture(UUID authUserId, UUID otherAuthUserId, List<UUID> mine, UUID email, List<UUID> others) {
    }

    @Test
    void theInboxPagesTheUsersOwnNotificationsNewestFirstWithTheUnreadCount() {
        rolledBack(fixture -> {
            mockMvc.perform(get("/api/me/notifications/inbox").param("size", "10")
                            .header("Authorization", bearer(fixture.authUserId())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items.length()").value(10))
                    .andExpect(jsonPath("$.data.items[0].id").value(fixture.mine().get(0).toString()))
                    .andExpect(jsonPath("$.data.items[3].readAt").exists())
                    .andExpect(jsonPath("$.data.items[0].readAt").doesNotExist())
                    .andExpect(jsonPath("$.data.items[0].title").value("Inbox test mine-0"))
                    .andExpect(jsonPath("$.data.items[0].payload").doesNotExist())
                    .andExpect(jsonPath("$.data.page.totalElements").value(MINE))
                    .andExpect(jsonPath("$.data.page.totalPages").value(3))
                    .andExpect(jsonPath("$.data.page.hasNext").value(true))
                    .andExpect(jsonPath("$.data.page.hasPrevious").value(false))
                    .andExpect(jsonPath("$.data.unreadCount").value(MINE - 1));

            mockMvc.perform(get("/api/me/notifications/inbox").param("page", "2").param("size", "10")
                            .header("Authorization", bearer(fixture.authUserId())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items.length()").value(5))
                    .andExpect(jsonPath("$.data.items[4].id").value(fixture.mine().get(MINE - 1).toString()))
                    .andExpect(jsonPath("$.data.page.hasNext").value(false))
                    .andExpect(jsonPath("$.data.page.hasPrevious").value(true));

            mockMvc.perform(get("/api/me/notifications/inbox").param("page", "9")
                            .header("Authorization", bearer(fixture.authUserId())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.items").isEmpty())
                    .andExpect(jsonPath("$.data.unreadCount").value(MINE - 1));

            mockMvc.perform(get("/api/me/notifications/unread-count").header("Authorization", bearer(fixture.authUserId())))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.unreadCount").value(MINE - 1));
        });
    }

    @Test
    void readAndReadAllStayReadOnTheNextRequestAndTouchOnlyTheUsersRows() {
        rolledBack(fixture -> {
            String me = bearer(fixture.authUserId());
            UUID newest = fixture.mine().get(0);

            mockMvc.perform(post("/api/me/notifications/{id}/read", newest).header("Authorization", me))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.readAt").exists());
            Object firstRead = readAt(newest);
            mockMvc.perform(post("/api/me/notifications/{id}/read", newest).header("Authorization", me))
                    .andExpect(status().isOk());
            assertThat(readAt(newest)).as("reading again keeps the first time").isEqualTo(firstRead);

            mockMvc.perform(get("/api/me/notifications/unread-count").header("Authorization", me))
                    .andExpect(jsonPath("$.data.unreadCount").value(MINE - 2));

            mockMvc.perform(post("/api/me/notifications/read-all").header("Authorization", me))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.data.updatedCount").value(MINE - 2));
            mockMvc.perform(get("/api/me/notifications/inbox").header("Authorization", me))
                    .andExpect(jsonPath("$.data.unreadCount").value(0))
                    .andExpect(jsonPath("$.data.items[0].readAt").exists());

            assertThat(readAt(fixture.email())).as("read-all leaves other channels alone").isNull();
            for (UUID other : fixture.others()) {
                assertThat(readAt(other)).as("another user's notification stays unread").isNull();
            }
            mockMvc.perform(get("/api/me/notifications/unread-count").header("Authorization", bearer(fixture.otherAuthUserId())))
                    .andExpect(jsonPath("$.data.unreadCount").value(2));
        });
    }

    @Test
    void anotherUsersNotificationIsNeitherListedNorReadable() {
        rolledBack(fixture -> {
            String me = bearer(fixture.authUserId());
            UUID foreign = fixture.others().get(0);

            mockMvc.perform(post("/api/me/notifications/{id}/read", foreign).header("Authorization", me))
                    .andExpect(status().isNotFound());
            assertThat(readAt(foreign)).isNull();
            mockMvc.perform(post("/api/me/notifications/{id}/read", fixture.email()).header("Authorization", me))
                    .andExpect(status().isNotFound());

            mockMvc.perform(get("/api/me/notifications/inbox").param("size", "50").header("Authorization", me))
                    .andExpect(jsonPath("$.data.page.totalElements").value(MINE))
                    .andExpect(jsonPath("$.data.items[*].id", not(hasItem(foreign.toString()))))
                    .andExpect(jsonPath("$.data.items[*].id", not(hasItem(fixture.email().toString()))));

            mockMvc.perform(get("/api/me/notifications/inbox").header("Authorization", bearer(fixture.otherAuthUserId())))
                    .andExpect(jsonPath("$.data.page.totalElements").value(2))
                    .andExpect(jsonPath("$.data.items[*].id", not(hasItem(fixture.mine().get(0).toString()))));
        });
    }

    @Test
    void signedOutVisitorsGetNothing() throws Exception {
        mockMvc.perform(get("/api/me/notifications/inbox")).andExpect(status().isUnauthorized());
        mockMvc.perform(get("/api/me/notifications/unread-count")).andExpect(status().isUnauthorized());
        mockMvc.perform(post("/api/me/notifications/read-all")).andExpect(status().isUnauthorized());
    }

    private Fixture seed() {
        UUID authUserId = UUID.randomUUID();
        UUID otherAuthUserId = UUID.randomUUID();
        UUID profileId = upsertProfile(authUserId, "player");
        UUID otherProfileId = upsertProfile(otherAuthUserId, "player");

        List<UUID> mine = new ArrayList<>();
        for (int index = 0; index < MINE; index++) {
            UUID id = enqueue(profileId, NotificationChannel.IN_APP, "mine-" + index);
            // One minute apart, newest first: index 0 is the newest.
            jdbcTemplate.update(
                    "update public.notification_outbox set created_at = now() - make_interval(mins => ?) where id = ?",
                    index, id);
            mine.add(id);
        }
        jdbcTemplate.update("update public.notification_outbox set read_at = now() where id = ?", mine.get(3));
        UUID email = enqueue(profileId, NotificationChannel.EMAIL, "mine-email");
        List<UUID> others = List.of(
                enqueue(otherProfileId, NotificationChannel.IN_APP, "other-0"),
                enqueue(otherProfileId, NotificationChannel.IN_APP, "other-1"));

        return new Fixture(authUserId, otherAuthUserId, mine, email, others);
    }

    private UUID enqueue(UUID recipientProfileId, NotificationChannel channel, String key) {
        return writer.enqueue(new CreateNotificationCommand(
                        recipientProfileId,
                        NotificationType.SYSTEM,
                        channel,
                        "Inbox test " + key,
                        "Notification inbox integration test.",
                        Map.of("key", key),
                        null,
                        "inbox-test:" + recipientProfileId + ":" + key))
                .orElseThrow()
                .id();
    }

    private Object readAt(UUID id) {
        return jdbcTemplate.queryForObject("select read_at from public.notification_outbox where id = ?", Object.class, id);
    }

    private static String bearer(UUID authUserId) throws Exception {
        return "Bearer " + SupabaseJwtTestSupport.token(authUserId, Instant.now());
    }

    private void rolledBack(ThrowingBody body) {
        inRolledBackTransaction(() -> {
            try {
                body.run(seed());
            } catch (RuntimeException exception) {
                throw exception;
            } catch (Exception exception) {
                throw new IllegalStateException(exception);
            }
            return null;
        });
    }

    @FunctionalInterface
    private interface ThrowingBody {
        void run(Fixture fixture) throws Exception;
    }
}

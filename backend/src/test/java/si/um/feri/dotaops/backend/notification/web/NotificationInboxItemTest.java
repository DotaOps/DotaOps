package si.um.feri.dotaops.backend.notification.web;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationStatus;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationInboxItemTest {

    private static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 8, 12, 0, 0, 0, ZoneOffset.UTC);
    private static final UUID TOURNAMENT_ID = UUID.fromString("11111111-0000-4000-8000-000000000001");
    private static final UUID MATCH_ID = UUID.fromString("22222222-0000-4000-8000-000000000002");

    @Test
    void theTargetIsReadFromThePayloadAndNothingElseOfItIsKept() {
        NotificationInboxItem item = NotificationInboxItem.from(notification(Map.of(
                "tournamentId", TOURNAMENT_ID.toString(),
                "tournamentSlug", "winter-cup-2026",
                "matchId", MATCH_ID.toString(),
                "teamName", "Radiant",
                "registrationId", UUID.randomUUID().toString())));

        assertThat(item.target()).isEqualTo(new NotificationInboxItem.Target(TOURNAMENT_ID, "winter-cup-2026", MATCH_ID));
        assertThat(item.title()).isEqualTo("Tekma je načrtovana");
        assertThat(item.readAt()).isNull();
        assertThat(item.createdAt()).isEqualTo(NOW);
    }

    @Test
    void invalidOrMissingTargetValuesAreNull() {
        NotificationInboxItem item = NotificationInboxItem.from(notification(Map.of(
                "tournamentId", "not-a-uuid",
                "tournamentSlug", "../admin?x=1",
                "matchId", 42)));

        assertThat(item.target()).isEqualTo(new NotificationInboxItem.Target(null, null, null));
        assertThat(NotificationInboxItem.from(notification(Map.of())).target())
                .isEqualTo(new NotificationInboxItem.Target(null, null, null));
    }

    private static NotificationOutbox notification(Map<String, Object> payload) {
        return new NotificationOutbox(
                UUID.randomUUID(),
                UUID.randomUUID(),
                NotificationType.MATCH_SCHEDULED,
                NotificationChannel.IN_APP,
                "Tekma je načrtovana",
                "Tvoja ekipa ima novo tekmo.",
                payload,
                NotificationStatus.DELIVERED,
                0,
                null,
                null,
                NOW,
                null,
                NOW,
                NOW);
    }
}

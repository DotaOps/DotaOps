package si.um.feri.dotaops.backend.notification.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository.NotificationContact;
import si.um.feri.dotaops.backend.tournament.domain.MatchTeamCaptain;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentMatch;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistration;

@Service
public class NotificationOutboxService {

    private final NotificationOutboxWriter notificationOutboxWriter;
    private final NotificationChannelProperties channels;
    private final NotificationRecipientRepository recipients;

    @Autowired
    public NotificationOutboxService(
            NotificationOutboxWriter notificationOutboxWriter,
            NotificationChannelProperties channels,
            NotificationRecipientRepository recipients
    ) {
        this.notificationOutboxWriter = notificationOutboxWriter;
        this.channels = channels;
        this.recipients = recipients;
    }

    /** In-app notifications only: the email and Discord channels are off. */
    NotificationOutboxService(NotificationOutboxWriter notificationOutboxWriter) {
        this(notificationOutboxWriter, NotificationChannelProperties.defaults(), null);
    }

    public void createTeamApplicationSubmittedNotification(
            Tournament tournament,
            TournamentRegistration registration
    ) {
        if (tournament.organizerProfileId() == null) {
            return;
        }

        enqueue(new CreateNotificationCommand(
                tournament.organizerProfileId(),
                NotificationType.TEAM_APPLICATION_SUBMITTED,
                NotificationChannel.IN_APP,
                "New team application",
                "Team %s applied to the tournament %s.".formatted(
                        registration.teamName(),
                        registration.tournamentTitle()),
                payload(
                        "tournamentId", registration.tournamentId().toString(),
                        "tournamentSlug", registration.tournamentSlug(),
                        "tournamentName", registration.tournamentTitle(),
                        "teamId", registration.teamId().toString(),
                        "teamSlug", registration.teamSlug(),
                        "teamName", registration.teamName(),
                        "registrationId", registration.id().toString()),
                now(),
                submissionKey(registration)));
    }

    public void resolveTeamApplication(Tournament tournament, TournamentRegistration registration) {
        if (tournament.organizerProfileId() != null) {
            notificationOutboxWriter.markApplicationRead(tournament.organizerProfileId(), submissionKey(registration));
        }
    }

    private static String submissionKey(TournamentRegistration registration) {
        String key = "team_application_submitted:registration:" + registration.id();
        return registration.attempt() == 1 ? key : key + ":attempt:" + registration.attempt();
    }

    public void createTeamApplicationApprovedNotification(TournamentRegistration registration) {
        enqueueTeamApplicationReviewNotification(
                NotificationType.TEAM_APPLICATION_APPROVED,
                "Team approved",
                "Your team %s was approved for the tournament %s.".formatted(
                        registration.teamName(),
                        registration.tournamentTitle()),
                registration);
    }

    public void createTeamApplicationRejectedNotification(TournamentRegistration registration) {
        enqueueTeamApplicationReviewNotification(
                NotificationType.TEAM_APPLICATION_REJECTED,
                "Team rejected",
                "Your team %s was rejected for the tournament %s.".formatted(
                        registration.teamName(),
                        registration.tournamentTitle()),
                registration);
    }

    public void createMatchScheduledNotification(
            TournamentMatch match,
            String tournamentTitle,
            MatchTeamCaptain recipient
    ) {
        if (recipient.captainProfileId() == null) {
            return;
        }

        enqueue(new CreateNotificationCommand(
                recipient.captainProfileId(),
                NotificationType.MATCH_SCHEDULED,
                NotificationChannel.IN_APP,
                "Match scheduled",
                "Your team %s has a match scheduled in the tournament %s.".formatted(
                        recipient.teamName(),
                        tournamentTitle),
                payload(
                        "tournamentId", match.tournamentId().toString(),
                        "tournamentName", tournamentTitle,
                        "matchId", match.id().toString(),
                        "teamId", recipient.teamId().toString(),
                        "teamName", recipient.teamName(),
                        "scheduledAt", match.scheduledAt() == null ? null : match.scheduledAt().toString(),
                        "stageName", match.stageName(),
                        "roundName", match.roundName()),
                now(),
                "match_scheduled:match:%s:team:%s:at:%s".formatted(
                        match.id(), recipient.teamId(), match.scheduledAt())));
    }

    /**
     * A test notification for one profile on every channel that reaches it (#176): the way to check a channel's
     * settings from the queue to the provider. Each call is a new event. Returns the channels a row was queued for.
     */
    @Transactional
    public List<NotificationChannel> createTestNotification(UUID recipientProfileId) {
        return enqueue(new CreateNotificationCommand(
                recipientProfileId,
                NotificationType.SYSTEM,
                NotificationChannel.IN_APP,
                "Test notification",
                "This is a test notification from DotaOps. If you can see it, this channel works.",
                Map.of(),
                now(),
                "test_notification:" + UUID.randomUUID()));
    }

    /**
     * The bot's first direct message to a user who has just linked a Discord account: it shows at once that the bot
     * can reach them. Discord only, since it is about Discord; the inbox and email get nothing. Written in the link's
     * transaction, so a link that rolls back sends nothing. Each completed link is its own event, so linking again
     * sends another message. The event key carries no Discord id: the recipient and the audit log can read it.
     *
     * @return whether a row was queued; none when the Discord channel cannot send
     */
    public boolean createDiscordLinkedNotification(UUID recipientProfileId, Instant linkedAt) {
        if (!channels.discord().deliveryReady()) {
            return false;
        }

        return notificationOutboxWriter.enqueue(new CreateNotificationCommand(
                recipientProfileId,
                NotificationType.SYSTEM,
                NotificationChannel.DISCORD,
                "Discord connected",
                "Your Discord account is now connected to DotaOps. Notifications about your teams and tournaments "
                        + "will arrive here.",
                Map.of(),
                now(),
                "discord_linked:at:" + linkedAt)).isPresent();
    }

    private void enqueueTeamApplicationReviewNotification(
            NotificationType type,
            String title,
            String message,
            TournamentRegistration registration
    ) {
        if (registration.captainProfileId() == null) {
            return;
        }

        enqueue(new CreateNotificationCommand(
                registration.captainProfileId(),
                type,
                NotificationChannel.IN_APP,
                title,
                message,
                payload(
                        "tournamentId", registration.tournamentId().toString(),
                        "tournamentSlug", registration.tournamentSlug(),
                        "tournamentName", registration.tournamentTitle(),
                        "teamId", registration.teamId().toString(),
                        "teamSlug", registration.teamSlug(),
                        "teamName", registration.teamName(),
                        "registrationId", registration.id().toString()),
                now(),
                // One notification per review: the same review retried writes nothing new, a later review does.
                "%s:registration:%s:reviewed:%s".formatted(
                        type.databaseValue(), registration.id(), registration.reviewedAt())));
    }

    /**
     * Writes the row in the caller's transaction (#156). A failure is not swallowed: the change it reports rolls back
     * with it, so no change commits without its notification.
     *
     * <p>The same event also goes out by email and as a Discord direct message (#176), each as its own row, when the
     * channel is working and the recipient can be reached there: an auth user with an email, a linked Discord
     * account. A channel that is off gets no row, so nothing waits in the queue to fail.
     */
    private List<NotificationChannel> enqueue(CreateNotificationCommand command) {
        List<NotificationChannel> queued = new ArrayList<>();
        enqueue(command, queued);

        boolean email = channels.email().ready();
        boolean discord = channels.discord().deliveryReady();
        if (!email && !discord) {
            return queued;
        }
        NotificationContact contact = recipients.findContact(command.recipientProfileId());
        if (email && contact.email() != null) {
            enqueue(command.withChannel(NotificationChannel.EMAIL), queued);
        }
        if (discord && contact.discordUserId() != null) {
            enqueue(command.withChannel(NotificationChannel.DISCORD), queued);
        }
        return queued;
    }

    /** {@code queued} gets the channel only when a row was written: the same event again writes none. */
    private void enqueue(CreateNotificationCommand command, List<NotificationChannel> queued) {
        if (notificationOutboxWriter.enqueue(command).isPresent()) {
            queued.add(command.channel());
        }
    }

    private Map<String, Object> payload(Object... keyValues) {
        Map<String, Object> payload = new LinkedHashMap<>();
        for (int index = 0; index < keyValues.length; index += 2) {
            Object value = keyValues[index + 1];
            if (value != null) {
                payload.put((String) keyValues[index], value);
            }
        }
        return payload;
    }

    private OffsetDateTime now() {
        return OffsetDateTime.now(ZoneOffset.UTC);
    }
}

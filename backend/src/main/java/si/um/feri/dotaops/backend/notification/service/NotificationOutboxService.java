package si.um.feri.dotaops.backend.notification.service;

import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;

import org.springframework.stereotype.Service;

import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.tournament.domain.MatchTeamCaptain;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.TournamentMatch;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistration;

@Service
public class NotificationOutboxService {

    private final NotificationOutboxWriter notificationOutboxWriter;

    public NotificationOutboxService(NotificationOutboxWriter notificationOutboxWriter) {
        this.notificationOutboxWriter = notificationOutboxWriter;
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
                "Nova prijava ekipe",
                "Ekipa %s se je prijavila na turnir %s.".formatted(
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
                "team_application_submitted:registration:" + registration.id()));
    }

    public void createTeamApplicationApprovedNotification(TournamentRegistration registration) {
        enqueueTeamApplicationReviewNotification(
                NotificationType.TEAM_APPLICATION_APPROVED,
                "Ekipa odobrena",
                "Tvoja ekipa %s je bila odobrena za turnir %s.".formatted(
                        registration.teamName(),
                        registration.tournamentTitle()),
                registration);
    }

    public void createTeamApplicationRejectedNotification(TournamentRegistration registration) {
        enqueueTeamApplicationReviewNotification(
                NotificationType.TEAM_APPLICATION_REJECTED,
                "Ekipa zavrnjena",
                "Tvoja ekipa %s je bila zavrnjena za turnir %s.".formatted(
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
                "Tekma razporejena",
                "Tvoja ekipa %s ima razporejeno tekmo v turnirju %s.".formatted(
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
     */
    private void enqueue(CreateNotificationCommand command) {
        notificationOutboxWriter.enqueue(command);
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

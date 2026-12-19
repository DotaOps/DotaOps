package si.um.feri.dotaops.backend.notification.service;

import java.time.Instant;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.notification.domain.NotificationChannel;
import si.um.feri.dotaops.backend.notification.domain.NotificationOutbox;
import si.um.feri.dotaops.backend.notification.domain.NotificationType;
import si.um.feri.dotaops.backend.notification.repository.CreateNotificationCommand;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository;
import si.um.feri.dotaops.backend.notification.repository.NotificationRecipientRepository.NotificationContact;
import si.um.feri.dotaops.backend.tournament.domain.TournamentFormat;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistration;
import si.um.feri.dotaops.backend.tournament.domain.TournamentRegistrationStatus;
import si.um.feri.dotaops.backend.tournament.domain.TournamentSettings;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class NotificationOutboxServiceTest {

    private static final UUID AUTH_USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ORGANIZER_PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID CAPTAIN_PROFILE_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID TOURNAMENT_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID TEAM_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final UUID REGISTRATION_ID = UUID.fromString("66666666-6666-4666-8666-666666666666");
    private static final OffsetDateTime NOW = OffsetDateTime.parse("2026-05-29T12:00:00Z");

    private final NotificationOutboxWriter notificationOutboxWriter = mock(NotificationOutboxWriter.class);
    private final NotificationOutboxService service = new NotificationOutboxService(notificationOutboxWriter);

    @Test
    void teamApplicationSubmittedNotificationTargetsOrganizer() {
        service.createTeamApplicationSubmittedNotification(tournament(), registration());

        ArgumentCaptor<CreateNotificationCommand> captor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationOutboxWriter).enqueue(captor.capture());
        assertThat(captor.getValue().recipientProfileId()).isEqualTo(ORGANIZER_PROFILE_ID);
        assertThat(captor.getValue().type()).isEqualTo(NotificationType.TEAM_APPLICATION_SUBMITTED);
        assertThat(captor.getValue().channel()).isEqualTo(NotificationChannel.IN_APP);
        assertThat(captor.getValue().title()).isEqualTo("New team application");
        assertThat(captor.getValue().message()).isEqualTo("Team Radiant Five applied to the tournament Mid Wars Open.");
        assertThat(captor.getValue().payload()).containsEntry("registrationId", REGISTRATION_ID.toString());
    }

    @Test
    void submittedNotificationCarriesAnEventKeyPerRegistration() {
        service.createTeamApplicationSubmittedNotification(tournament(), registration());

        ArgumentCaptor<CreateNotificationCommand> captor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationOutboxWriter).enqueue(captor.capture());
        assertThat(captor.getValue().eventKey())
                .isEqualTo("team_application_submitted:registration:" + REGISTRATION_ID);
    }

    /** #156: a failed write is not swallowed, so the change it reports rolls back with it. */
    @Test
    void enqueueFailurePropagates() {
        doThrow(new IllegalStateException("database unavailable"))
                .when(notificationOutboxWriter)
                .enqueue(any(CreateNotificationCommand.class));

        assertThatThrownBy(() -> service.createTeamApplicationApprovedNotification(registration()))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("database unavailable");
    }

    /** #176: one event, one row per channel that works and reaches the recipient. */
    @Test
    void anEventAlsoGoesOutByEmailAndDiscordWhenBothReachTheRecipient() {
        NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
        when(recipients.findContact(CAPTAIN_PROFILE_ID))
                .thenReturn(new NotificationContact("captain@example.test", "123456789012345678"));

        new NotificationOutboxService(notificationOutboxWriter, channels(true, true), recipients)
                .createTeamApplicationApprovedNotification(registration());

        ArgumentCaptor<CreateNotificationCommand> captor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationOutboxWriter, times(3)).enqueue(captor.capture());
        assertThat(captor.getAllValues()).extracting(CreateNotificationCommand::channel)
                .containsExactly(NotificationChannel.IN_APP, NotificationChannel.EMAIL, NotificationChannel.DISCORD);
        // The same event on every channel: the key is unique per recipient and channel, so a retry writes none twice.
        assertThat(captor.getAllValues()).extracting(CreateNotificationCommand::eventKey).doesNotContainNull()
                .containsOnly(captor.getAllValues().get(0).eventKey());
        assertThat(captor.getAllValues()).extracting(CreateNotificationCommand::title)
                .containsOnly("Team approved");
        assertThat(captor.getAllValues()).extracting(CreateNotificationCommand::message)
                .containsOnly("Your team Radiant Five was approved for the tournament Mid Wars Open.");
        // The address and the Discord id are looked up when the row is sent, never copied into its payload.
        assertThat(captor.getAllValues()).allSatisfy(command ->
                assertThat(command.payload().toString())
                        .doesNotContain("captain@example.test")
                        .doesNotContain("123456789012345678"));
    }

    @Test
    void aRecipientWithoutAnAddressOrALinkedAccountGetsOnlyTheInAppRow() {
        NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
        when(recipients.findContact(CAPTAIN_PROFILE_ID)).thenReturn(NotificationContact.NONE);

        new NotificationOutboxService(notificationOutboxWriter, channels(true, true), recipients)
                .createTeamApplicationApprovedNotification(registration());

        ArgumentCaptor<CreateNotificationCommand> captor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationOutboxWriter).enqueue(captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo(NotificationChannel.IN_APP);
    }

    @Test
    void aChannelThatIsOffGetsNoRowEvenWhenTheRecipientCouldBeReached() {
        NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
        when(recipients.findContact(CAPTAIN_PROFILE_ID))
                .thenReturn(new NotificationContact("captain@example.test", "123456789012345678"));

        new NotificationOutboxService(notificationOutboxWriter, channels(false, true), recipients)
                .createTeamApplicationApprovedNotification(registration());

        ArgumentCaptor<CreateNotificationCommand> captor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationOutboxWriter, times(2)).enqueue(captor.capture());
        assertThat(captor.getAllValues()).extracting(CreateNotificationCommand::channel)
                .containsExactly(NotificationChannel.IN_APP, NotificationChannel.DISCORD);
    }

    @Test
    void channelsThatAreOffDoNotLookTheRecipientUp() {
        NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);

        new NotificationOutboxService(notificationOutboxWriter, channels(false, false), recipients)
                .createTeamApplicationApprovedNotification(registration());

        verify(recipients, never()).findContact(any());
        verify(notificationOutboxWriter).enqueue(any(CreateNotificationCommand.class));
    }

    /** A channel that is switched on but has no key is not working, so it gets no row either. */
    @Test
    void aChannelSwitchedOnWithoutItsSecretGetsNoRow() {
        NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
        NotificationChannelProperties incomplete = new NotificationChannelProperties(
                null,
                new NotificationChannelProperties.Email(true, " ", "DotaOps <onboarding@resend.dev>", null, null, null),
                new NotificationChannelProperties.Discord(true, null, null, null, null, null, null, null, null, null,
                        null));

        new NotificationOutboxService(notificationOutboxWriter, incomplete, recipients)
                .createTeamApplicationApprovedNotification(registration());

        verify(recipients, never()).findContact(any());
        verify(notificationOutboxWriter).enqueue(any(CreateNotificationCommand.class));
    }

    /** #176: the test notification goes through the same fan-out and says which channels got a row. */
    @Test
    void aTestNotificationIsQueuedOnEveryChannelThatReachesTheRecipient() {
        NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
        when(recipients.findContact(CAPTAIN_PROFILE_ID))
                .thenReturn(new NotificationContact(null, "123456789012345678"));
        when(notificationOutboxWriter.enqueue(any(CreateNotificationCommand.class)))
                .thenAnswer(invocation -> Optional.of(mock(NotificationOutbox.class)));
        NotificationOutboxService withChannels =
                new NotificationOutboxService(notificationOutboxWriter, channels(true, true), recipients);

        List<NotificationChannel> first = withChannels.createTestNotification(CAPTAIN_PROFILE_ID);
        withChannels.createTestNotification(CAPTAIN_PROFILE_ID);

        // No email row: this recipient has no address.
        assertThat(first).containsExactly(NotificationChannel.IN_APP, NotificationChannel.DISCORD);
        ArgumentCaptor<CreateNotificationCommand> captor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationOutboxWriter, times(4)).enqueue(captor.capture());
        assertThat(captor.getAllValues()).allSatisfy(command -> {
            assertThat(command.recipientProfileId()).isEqualTo(CAPTAIN_PROFILE_ID);
            assertThat(command.type()).isEqualTo(NotificationType.SYSTEM);
            assertThat(command.title()).isEqualTo("Test notification");
        });
        // Each call is its own event, so a second test is not swallowed as a duplicate of the first.
        assertThat(captor.getAllValues().get(0).eventKey()).isEqualTo(captor.getAllValues().get(1).eventKey());
        assertThat(captor.getAllValues().get(2).eventKey()).isNotEqualTo(captor.getAllValues().get(0).eventKey());
    }

    /**
     * Linking Discord sends one direct message: on Discord only, with no Discord id in the row, and its own event per
     * link, so linking again greets the user again.
     */
    @Test
    void aLinkedDiscordAccountGetsOneWelcomeMessageOnDiscordOnly() {
        NotificationRecipientRepository recipients = mock(NotificationRecipientRepository.class);
        when(notificationOutboxWriter.enqueue(any(CreateNotificationCommand.class)))
                .thenAnswer(invocation -> Optional.of(mock(NotificationOutbox.class)));
        NotificationOutboxService withChannels =
                new NotificationOutboxService(notificationOutboxWriter, channels(true, true), recipients);
        Instant linkedAt = NOW.toInstant();

        assertThat(withChannels.createDiscordLinkedNotification(CAPTAIN_PROFILE_ID, linkedAt)).isTrue();
        withChannels.createDiscordLinkedNotification(CAPTAIN_PROFILE_ID, linkedAt.plusSeconds(30));

        ArgumentCaptor<CreateNotificationCommand> captor = ArgumentCaptor.forClass(CreateNotificationCommand.class);
        verify(notificationOutboxWriter, times(2)).enqueue(captor.capture());
        CreateNotificationCommand welcome = captor.getAllValues().get(0);
        assertThat(welcome.recipientProfileId()).isEqualTo(CAPTAIN_PROFILE_ID);
        assertThat(welcome.channel()).isEqualTo(NotificationChannel.DISCORD);
        assertThat(welcome.type()).isEqualTo(NotificationType.SYSTEM);
        assertThat(welcome.title()).isEqualTo("Discord connected");
        assertThat(welcome.message()).isEqualTo("Your Discord account is now connected to DotaOps. Notifications "
                + "about your teams and tournaments will arrive here.");
        assertThat(welcome.payload()).isEmpty();
        assertThat(welcome.eventKey()).isEqualTo("discord_linked:at:2026-05-29T12:00:00Z");
        assertThat(captor.getAllValues().get(1).eventKey()).isNotEqualTo(welcome.eventKey());
        // The address book is not read: the user has just linked, and the provider reads the id when it sends.
        verify(recipients, never()).findContact(any());
    }

    @Test
    void noWelcomeMessageIsQueuedWhileTheBotCannotSend() {
        assertThat(new NotificationOutboxService(
                notificationOutboxWriter, channels(true, false), mock(NotificationRecipientRepository.class))
                .createDiscordLinkedNotification(CAPTAIN_PROFILE_ID, NOW.toInstant())).isFalse();

        verify(notificationOutboxWriter, never()).enqueue(any(CreateNotificationCommand.class));
    }

    /** A row the database already has for this event (a retried request) is not reported as queued again. */
    @Test
    void aChannelWhoseRowAlreadyExistsIsNotReportedAsQueued() {
        when(notificationOutboxWriter.enqueue(any(CreateNotificationCommand.class))).thenReturn(Optional.empty());

        assertThat(service.createTestNotification(CAPTAIN_PROFILE_ID)).isEmpty();
    }

    private static NotificationChannelProperties channels(boolean email, boolean discord) {
        return new NotificationChannelProperties(
                null,
                new NotificationChannelProperties.Email(
                        email, "test-email-key", "DotaOps <onboarding@resend.dev>", null, null, null),
                new NotificationChannelProperties.Discord(
                        discord, "test-bot-token", null, null, null, null, null, null, null, null, null));
    }

    private static Tournament tournament() {
        TournamentSettings settings = TournamentSettings.defaults(TournamentFormat.SINGLE_ELIMINATION, 8);
        return new Tournament(
                TOURNAMENT_ID,
                "mid-wars-open",
                "Mid Wars Open",
                TournamentStatus.PUBLISHED,
                TournamentFormat.SINGLE_ELIMINATION,
                ORGANIZER_PROFILE_ID,
                "Organizer",
                "Qualifier",
                "Rules",
                "TBD",
                8,
                NOW.plusDays(2),
                NOW.plusDays(3),
                NOW.minusDays(2),
                NOW.plusDays(1),
                true,
                AUTH_USER_ID,
                "UTC",
                null,
                null,
                NOW.minusDays(5),
                settings,
                0,
                NOW.minusDays(10),
                NOW.minusDays(1),
                null);
    }

    private static TournamentRegistration registration() {
        return new TournamentRegistration(
                REGISTRATION_ID,
                1,
                TOURNAMENT_ID,
                "mid-wars-open",
                "Mid Wars Open",
                TEAM_ID,
                "Radiant Five",
                "R5",
                "radiant-five",
                CAPTAIN_PROFILE_ID,
                "Captain",
                TournamentRegistrationStatus.PENDING,
                "Ready",
                null,
                null,
                null,
                null,
                null,
                "captain@example.test",
                NOW.minusHours(2),
                NOW.minusHours(1));
    }
}

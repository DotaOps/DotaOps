package si.um.feri.dotaops.backend.tournament.service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.mock.web.MockMultipartFile;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedActor;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.common.security.DatabaseActorContext;
import si.um.feri.dotaops.backend.storage.service.StoredImage;
import si.um.feri.dotaops.backend.storage.service.SupabaseImageStorageService;
import si.um.feri.dotaops.backend.tournament.domain.Tournament;
import si.um.feri.dotaops.backend.tournament.domain.MatchStatus;
import si.um.feri.dotaops.backend.tournament.domain.TournamentMatch;
import si.um.feri.dotaops.backend.tournament.domain.TournamentFormat;
import si.um.feri.dotaops.backend.tournament.domain.TournamentSettings;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStaffRole;
import si.um.feri.dotaops.backend.tournament.domain.TournamentStatus;
import si.um.feri.dotaops.backend.tournament.dto.CreateTournamentRequest;
import si.um.feri.dotaops.backend.tournament.dto.TournamentSettingsDto;
import si.um.feri.dotaops.backend.tournament.dto.UpdateTournamentRequest;
import si.um.feri.dotaops.backend.tournament.mapper.TournamentSettingsMapper;
import si.um.feri.dotaops.backend.tournament.repository.CreateTournamentCommand;
import si.um.feri.dotaops.backend.tournament.repository.MatchRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRegistrationRepository;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRegistrationRepository.ApprovedTeamCounts;
import si.um.feri.dotaops.backend.tournament.repository.TournamentRepository;
import si.um.feri.dotaops.backend.tournament.repository.UpdateTournamentCommand;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class TournamentServiceTest {

    private static final UUID AUTH_USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID ORGANIZER_PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID OTHER_PROFILE_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID TOURNAMENT_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final OffsetDateTime STARTS_AT = OffsetDateTime.parse("2026-06-01T18:00:00Z");

    private final TournamentRepository tournamentRepository = mock(TournamentRepository.class);
    private final TournamentRegistrationRepository registrationRepository = mock(TournamentRegistrationRepository.class);
    private final MatchRepository matchRepository = mock(MatchRepository.class);
    private final CurrentUserProvider currentUserProvider = mock(CurrentUserProvider.class);
    private final DatabaseActorContext databaseActorContext = mock(DatabaseActorContext.class);
    private final TournamentSettingsMapper settingsMapper = new TournamentSettingsMapper();
    private final SupabaseImageStorageService imageStorageService = mock(SupabaseImageStorageService.class);
    private final TournamentService tournamentService = new TournamentService(
            tournamentRepository,
            registrationRepository,
            matchRepository,
            currentUserProvider,
            databaseActorContext,
            settingsMapper,
            imageStorageService);

    @Test
    void organizerCanCreateDraftTournamentWithDefaults() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.create(any())).thenReturn(tournament(TournamentStatus.DRAFT, settings(), STARTS_AT));

        tournamentService.createTournament(new CreateTournamentRequest(
                "  Mid Wars Open  ",
                null,
                null,
                "  Public qualifier  ",
                null,
                "TBD",
                null,
                STARTS_AT,
                null,
                STARTS_AT.minusDays(7),
                STARTS_AT.minusDays(1),
                null,
                null,
                null,
                null));

        ArgumentCaptor<CreateTournamentCommand> captor = ArgumentCaptor.forClass(CreateTournamentCommand.class);
        verify(databaseActorContext).apply(actor);
        verify(tournamentRepository).create(captor.capture());

        assertThat(captor.getValue().title()).isEqualTo("Mid Wars Open");
        assertThat(captor.getValue().slug()).isEqualTo("mid-wars-open");
        assertThat(captor.getValue().format()).isEqualTo(TournamentFormat.SINGLE_ELIMINATION);
        assertThat(captor.getValue().organizerProfileId()).isEqualTo(ORGANIZER_PROFILE_ID);
        assertThat(captor.getValue().createdBy()).isEqualTo(AUTH_USER_ID);
        assertThat(captor.getValue().maxTeams()).isEqualTo(TournamentSettings.DEFAULT_MAX_TEAMS);
        assertThat(captor.getValue().settingsJson()).contains("\"teamSize\":5");
    }

    @Test
    void nonOrganizerCannotCreateTournament() {
        when(currentUserProvider.requireActor()).thenReturn(actor(OTHER_PROFILE_ID, ProfileRole.PLAYER));

        assertThatThrownBy(() -> tournamentService.createTournament(new CreateTournamentRequest(
                "Mid Wars Open",
                null,
                null,
                null,
                null,
                null,
                null,
                STARTS_AT,
                null,
                null,
                null,
                null,
                null,
                null,
                null)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Only organizers or admins can create tournaments.");
    }

    @Test
    void playerCannotListOrganizerTournaments() {
        when(currentUserProvider.requireActor()).thenReturn(actor(OTHER_PROFILE_ID, ProfileRole.PLAYER));

        assertThatThrownBy(() -> tournamentService.listOrganizerTournaments(null, 0, 20))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Only organizers or admins can access organizer tournaments.");

        verify(tournamentRepository, never()).findAccessible(any(), anyBoolean(), any(), anyInt(), anyLong());
    }

    @Test
    void assignedRefereeCanOpenTournamentButCannotPublishOrStartIt() {
        when(currentUserProvider.requireActor()).thenReturn(actor(OTHER_PROFILE_ID, ProfileRole.ORGANIZER));
        Tournament assigned = tournament(TournamentStatus.PUBLISHED, settings(), STARTS_AT);
        when(tournamentRepository.findAccessible(OTHER_PROFILE_ID, false, null, 20, 0))
                .thenReturn(List.of(assigned));
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(assigned));
        when(tournamentRepository.findStaffRoles(OTHER_PROFILE_ID, List.of(TOURNAMENT_ID)))
                .thenReturn(Map.of(TOURNAMENT_ID, TournamentStaffRole.REFEREE));

        assertThat(tournamentService.listOrganizerTournaments(null, 0, 20).items())
                .extracting(response -> response.viewerRole()).containsExactly(TournamentStaffRole.REFEREE);
        assertThat(tournamentService.getOrganizerTournament(TOURNAMENT_ID).viewerRole()).isEqualTo(TournamentStaffRole.REFEREE);
        assertThatThrownBy(() -> tournamentService.publishTournament(TOURNAMENT_ID)).isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tournamentService.startTournament(TOURNAMENT_ID)).isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void cannotReduceCapacityBelowApprovedTeams() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER));
        when(tournamentRepository.canManage(TOURNAMENT_ID, ORGANIZER_PROFILE_ID, false)).thenReturn(true);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.PUBLISHED, settings(), STARTS_AT, null, null, null, null, 5)));
        UpdateTournamentRequest update = new UpdateTournamentRequest();
        update.setMaxTeams(4);

        assertThatThrownBy(() -> tournamentService.updateTournament(TOURNAMENT_ID, update))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("approved teams (5)");
        verify(tournamentRepository, never()).update(any(), any());
    }

    @Test
    void ownerCanUpdateTournament() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, ORGANIZER_PROFILE_ID, false)).thenReturn(true);
        when(tournamentRepository.update(eq(TOURNAMENT_ID), any())).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));

        tournamentService.updateTournament(TOURNAMENT_ID, new UpdateTournamentRequest(
                "Mid Wars Invitational",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null));

        ArgumentCaptor<UpdateTournamentCommand> captor = ArgumentCaptor.forClass(UpdateTournamentCommand.class);
        verify(databaseActorContext).apply(actor);
        verify(tournamentRepository).update(eq(TOURNAMENT_ID), captor.capture());
        assertThat(captor.getValue().titlePresent()).isTrue();
        assertThat(captor.getValue().title()).isEqualTo("Mid Wars Invitational");
    }

    @Test
    void tournamentManagerUploadsAndRemovesTheTournamentImage() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        String url = "http://127.0.0.1:54321/storage/v1/object/public/dotaops-images/tournaments/x/image/a.png";
        MockMultipartFile image = new MockMultipartFile("image", "photo.png", "image/png", new byte[] {1, 2, 3});
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, ORGANIZER_PROFILE_ID, false)).thenReturn(true);
        when(imageStorageService.storeTournamentImage(TOURNAMENT_ID, image))
                .thenReturn(new StoredImage("tournaments/x/image/a.png", url, "image/png"));
        when(tournamentRepository.updateImageUrl(eq(TOURNAMENT_ID), any())).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));

        tournamentService.uploadTournamentImage(TOURNAMENT_ID, image);
        tournamentService.deleteTournamentImage(TOURNAMENT_ID);

        verify(tournamentRepository).updateImageUrl(TOURNAMENT_ID, url);
        verify(tournamentRepository).updateImageUrl(TOURNAMENT_ID, null);
    }

    @Test
    void nonManagerCannotChangeTheTournamentImage() {
        AuthenticatedActor actor = actor(OTHER_PROFILE_ID, ProfileRole.ORGANIZER);
        MockMultipartFile image = new MockMultipartFile("image", "photo.png", "image/png", new byte[] {1, 2, 3});
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, OTHER_PROFILE_ID, false)).thenReturn(false);

        assertThatThrownBy(() -> tournamentService.uploadTournamentImage(TOURNAMENT_ID, image))
                .isInstanceOf(AccessDeniedException.class);
        assertThatThrownBy(() -> tournamentService.deleteTournamentImage(TOURNAMENT_ID))
                .isInstanceOf(AccessDeniedException.class);
        verify(imageStorageService, never()).storeTournamentImage(any(), any());
        verify(tournamentRepository, never()).updateImageUrl(any(), any());
    }

    @Test
    void nonOwnerCannotUpdateTournament() {
        AuthenticatedActor actor = actor(OTHER_PROFILE_ID, ProfileRole.ORGANIZER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, OTHER_PROFILE_ID, false)).thenReturn(false);

        assertThatThrownBy(() -> tournamentService.updateTournament(TOURNAMENT_ID, new UpdateTournamentRequest(
                "Mid Wars Invitational",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Only the tournament owner, tournament organizers, or admins can manage this tournament.");
    }

    @Test
    void playerWithTournamentCapabilityCannotUpdateTournament() {
        AuthenticatedActor actor = actor(OTHER_PROFILE_ID, ProfileRole.PLAYER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, OTHER_PROFILE_ID, false)).thenReturn(true);

        assertThatThrownBy(() -> tournamentService.updateTournament(TOURNAMENT_ID, new UpdateTournamentRequest(
                "Mid Wars Invitational",
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Only the tournament owner, tournament organizers, or admins can manage this tournament.");

        verify(tournamentRepository, never()).update(eq(TOURNAMENT_ID), any());
    }

    @Test
    void adminCanUpdateTournament() {
        AuthenticatedActor actor = actor(OTHER_PROFILE_ID, ProfileRole.ADMIN);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, OTHER_PROFILE_ID, true)).thenReturn(true);
        when(tournamentRepository.update(eq(TOURNAMENT_ID), any())).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));

        tournamentService.updateTournament(TOURNAMENT_ID, new UpdateTournamentRequest(
                null,
                null,
                TournamentFormat.GROUPS_PLAYOFF,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null,
                null));

        verify(tournamentRepository).update(eq(TOURNAMENT_ID), any());
    }

    @Test
    void ownerCanPublishTournament() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        Tournament tournament = tournament(TournamentStatus.DRAFT, settings(), STARTS_AT);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament));
        when(tournamentRepository.canManage(TOURNAMENT_ID, ORGANIZER_PROFILE_ID, false)).thenReturn(true);
        when(tournamentRepository.publish(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.PUBLISHED,
                settings(),
                STARTS_AT)));

        var response = tournamentService.publishTournament(TOURNAMENT_ID);

        assertThat(response.status()).isEqualTo("published");
        verify(databaseActorContext).apply(actor);
    }

    @Test
    void nonOwnerCannotPublishTournament() {
        AuthenticatedActor actor = actor(OTHER_PROFILE_ID, ProfileRole.ORGANIZER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, OTHER_PROFILE_ID, false)).thenReturn(false);

        assertThatThrownBy(() -> tournamentService.publishTournament(TOURNAMENT_ID))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void ownerCanArchiveTournament() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.PUBLISHED,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, ORGANIZER_PROFILE_ID, false)).thenReturn(true);
        when(tournamentRepository.archive(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.ARCHIVED,
                settings(),
                STARTS_AT)));

        var response = tournamentService.archiveTournament(TOURNAMENT_ID);

        assertThat(response.status()).isEqualTo("archived");
        verify(databaseActorContext).apply(actor);
    }

    @Test
    void ownerStartsPublishedTournamentWithEnoughCheckedInTeams() {
        OffsetDateTime scheduledStart = OffsetDateTime.now().minusMinutes(1);
        TournamentSettings checkInSettings = new TournamentSettings(
                8, 3, 5, 1, TournamentFormat.SINGLE_ELIMINATION, true, true);
        mockStartActor(ORGANIZER_PROFILE_ID, TournamentStatus.PUBLISHED, checkInSettings, scheduledStart, true);
        when(registrationRepository.countActiveApprovedTeams(TOURNAMENT_ID)).thenReturn(new ApprovedTeamCounts(3, 3));
        when(tournamentRepository.start(TOURNAMENT_ID))
                .thenReturn(Optional.of(tournament(TournamentStatus.LIVE, checkInSettings, scheduledStart)));

        assertThat(tournamentService.startTournament(TOURNAMENT_ID).status()).isEqualTo("live");
        verify(tournamentRepository).lockForUpdate(TOURNAMENT_ID);
        verify(databaseActorContext).apply(actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER));
    }

    @Test
    void startRequiresScheduledTimeAndConfiguredMinimum() {
        mockStartActor(ORGANIZER_PROFILE_ID, TournamentStatus.PUBLISHED, settings(), OffsetDateTime.now().plusHours(1), true);

        assertThatThrownBy(() -> tournamentService.startTournament(TOURNAMENT_ID))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("scheduled start time");

        mockStartActor(ORGANIZER_PROFILE_ID, TournamentStatus.PUBLISHED, settings(), OffsetDateTime.now().minusMinutes(1), true);
        when(registrationRepository.countActiveApprovedTeams(TOURNAMENT_ID)).thenReturn(new ApprovedTeamCounts(1, 0));

        assertThatThrownBy(() -> tournamentService.startTournament(TOURNAMENT_ID))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("2 active approved teams");
        verify(tournamentRepository, never()).start(TOURNAMENT_ID);
    }

    @Test
    void startRejectsMissingCheckInAndUnmanagedOrganizer() {
        OffsetDateTime scheduledStart = OffsetDateTime.now().minusMinutes(1);
        TournamentSettings checkInSettings = new TournamentSettings(
                8, 2, 5, 1, TournamentFormat.SINGLE_ELIMINATION, true, true);
        mockStartActor(OTHER_PROFILE_ID, TournamentStatus.PUBLISHED, checkInSettings, scheduledStart, false);

        assertThatThrownBy(() -> tournamentService.startTournament(TOURNAMENT_ID))
                .isInstanceOf(AccessDeniedException.class);

        mockStartActor(ORGANIZER_PROFILE_ID, TournamentStatus.PUBLISHED, checkInSettings, scheduledStart, true);
        when(registrationRepository.countActiveApprovedTeams(TOURNAMENT_ID)).thenReturn(new ApprovedTeamCounts(2, 1));

        assertThatThrownBy(() -> tournamentService.startTournament(TOURNAMENT_ID))
                .isInstanceOf(ConflictException.class)
                .hasMessageContaining("Confirm attendance for all approved teams");
        verify(tournamentRepository, never()).start(TOURNAMENT_ID);
    }

    private void mockStartActor(UUID profileId, TournamentStatus status, TournamentSettings settings,
                                OffsetDateTime scheduledStart, boolean canManage) {
        when(currentUserProvider.requireActor()).thenReturn(actor(profileId, ProfileRole.ORGANIZER));
        when(tournamentRepository.findById(TOURNAMENT_ID))
                .thenReturn(Optional.of(tournament(status, settings, scheduledStart)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, profileId, false)).thenReturn(canManage);
    }

    @Test
    void resetRefusesEveryStatusOutsideLiveAndLeavesFixturesIntact() {
        for (TournamentStatus status : TournamentStatus.values()) {
            if (status == TournamentStatus.LIVE) continue;
            mockStartActor(ORGANIZER_PROFILE_ID, status, settings(), STARTS_AT, true);
            assertThatThrownBy(() -> tournamentService.resetTournament(TOURNAMENT_ID, STARTS_AT))
                    .isInstanceOf(ConflictException.class).hasMessage("Only a live tournament can be reset.");
        }
        verify(tournamentRepository, never()).resetCompetition(TOURNAMENT_ID);
    }

    @Test
    void organizerCanFinishOnlyAfterTheKnockoutFinalIsDecided() {
        mockStartActor(ORGANIZER_PROFILE_ID, TournamentStatus.LIVE, settings(), STARTS_AT, true);
        TournamentMatch finalMatch = mock(TournamentMatch.class);
        when(finalMatch.stageName()).thenReturn("Playoffs");
        when(finalMatch.roundNumber()).thenReturn(2);
        when(finalMatch.status()).thenReturn(MatchStatus.READY);
        when(matchRepository.findOrganizerByTournamentId(TOURNAMENT_ID)).thenReturn(List.of(finalMatch));

        assertThatThrownBy(() -> tournamentService.finishTournament(TOURNAMENT_ID))
                .isInstanceOf(ConflictException.class).hasMessage("Finish the remaining matches before closing the tournament.");

        when(finalMatch.status()).thenReturn(MatchStatus.FINISHED);
        UUID winningTeam = UUID.randomUUID();
        when(finalMatch.teamAId()).thenReturn(winningTeam);
        when(finalMatch.teamBId()).thenReturn(UUID.randomUUID());
        when(finalMatch.winnerTeamId()).thenReturn(winningTeam);
        when(tournamentRepository.finish(eq(TOURNAMENT_ID), any(OffsetDateTime.class)))
                .thenReturn(Optional.of(tournament(TournamentStatus.FINISHED, settings(), STARTS_AT)));

        assertThat(tournamentService.finishTournament(TOURNAMENT_ID).status()).isEqualTo("finished");
        verify(tournamentRepository).finish(eq(TOURNAMENT_ID), any(OffsetDateTime.class));
    }

    @Test
    void publishRejectsImpossibleDateSequence() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        Tournament tournament = tournament(
                TournamentStatus.DRAFT,
                settings(),
                STARTS_AT,
                STARTS_AT.minusDays(4),
                STARTS_AT.plusHours(1),
                null,
                null);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament));
        when(tournamentRepository.canManage(TOURNAMENT_ID, ORGANIZER_PROFILE_ID, false)).thenReturn(true);

        assertThatThrownBy(() -> tournamentService.publishTournament(TOURNAMENT_ID))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Registration close time must be before or equal to tournament start time.");
    }

    @Test
    void createRejectsInvalidSettings() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER));

        assertThatThrownBy(() -> tournamentService.createTournament(new CreateTournamentRequest(
                "Mid Wars Open",
                null,
                TournamentFormat.SINGLE_ELIMINATION,
                null,
                null,
                null,
                null,
                STARTS_AT,
                null,
                null,
                null,
                null,
                null,
                null,
                new TournamentSettingsDto(8, 2, 4, 1, TournamentFormat.SINGLE_ELIMINATION, false, true))))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Tournament settings teamSize must be 1, 3, or 5.");
    }

    @Test
    void createAllowsSupportedCasualTeamSizes() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.create(any())).thenReturn(tournament(
                TournamentStatus.DRAFT,
                new TournamentSettings(8, 2, 3, 1, TournamentFormat.SINGLE_ELIMINATION, false, true),
                STARTS_AT));

        tournamentService.createTournament(new CreateTournamentRequest(
                "Tri Lane Cup",
                null,
                TournamentFormat.SINGLE_ELIMINATION,
                null,
                null,
                null,
                null,
                STARTS_AT,
                null,
                null,
                null,
                null,
                null,
                null,
                new TournamentSettingsDto(8, 2, 3, 1, TournamentFormat.SINGLE_ELIMINATION, false, true)));

        ArgumentCaptor<CreateTournamentCommand> captor = ArgumentCaptor.forClass(CreateTournamentCommand.class);
        verify(tournamentRepository).create(captor.capture());
        assertThat(captor.getValue().settingsJson()).contains("\"teamSize\":3");
    }

    @Test
    void publishRejectsInvalidStatusTransition() {
        AuthenticatedActor actor = actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER);
        when(currentUserProvider.requireActor()).thenReturn(actor);
        when(tournamentRepository.findById(TOURNAMENT_ID)).thenReturn(Optional.of(tournament(
                TournamentStatus.LIVE,
                settings(),
                STARTS_AT)));
        when(tournamentRepository.canManage(TOURNAMENT_ID, ORGANIZER_PROFILE_ID, false)).thenReturn(true);

        assertThatThrownBy(() -> tournamentService.publishTournament(TOURNAMENT_ID))
                .isInstanceOf(ConflictException.class)
                .hasMessage("Tournament cannot be published from status 'live'.");
    }

    @Test
    void duplicateSlugMapsToBadRequest() {
        when(currentUserProvider.requireActor()).thenReturn(actor(ORGANIZER_PROFILE_ID, ProfileRole.ORGANIZER));
        when(tournamentRepository.create(any())).thenThrow(new DataIntegrityViolationException(
                "duplicate",
                new RuntimeException("duplicate key value violates unique constraint \"tournaments_slug_key\"")));

        assertThatThrownBy(() -> tournamentService.createTournament(new CreateTournamentRequest(
                "Mid Wars Open",
                "mid-wars-open",
                null,
                null,
                null,
                null,
                null,
                STARTS_AT,
                null,
                null,
                null,
                null,
                null,
                null,
                null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Tournament slug is already in use.");
    }

    private static AuthenticatedActor actor(UUID profileId, ProfileRole role) {
        return new AuthenticatedActor(
                AUTH_USER_ID,
                profileId,
                "organizer@example.test",
                null,
                role);
    }

    private static TournamentSettings settings() {
        return new TournamentSettings(
                8,
                2,
                5,
                1,
                TournamentFormat.SINGLE_ELIMINATION,
                false,
                true);
    }

    private static Tournament tournament(
            TournamentStatus status,
            TournamentSettings settings,
            OffsetDateTime startsAt
    ) {
        return tournament(
                status,
                settings,
                startsAt,
                startsAt.minusDays(7),
                startsAt.minusDays(1),
                null,
                null);
    }

    private static Tournament tournament(
            TournamentStatus status,
            TournamentSettings settings,
            OffsetDateTime startsAt,
            OffsetDateTime registrationOpensAt,
            OffsetDateTime registrationClosesAt,
            OffsetDateTime checkInOpensAt,
            OffsetDateTime checkInClosesAt
    ) {
        return tournament(status, settings, startsAt, registrationOpensAt, registrationClosesAt,
                checkInOpensAt, checkInClosesAt, 0);
    }

    private static Tournament tournament(
            TournamentStatus status,
            TournamentSettings settings,
            OffsetDateTime startsAt,
            OffsetDateTime registrationOpensAt,
            OffsetDateTime registrationClosesAt,
            OffsetDateTime checkInOpensAt,
            OffsetDateTime checkInClosesAt,
            long approvedCount
    ) {
        return new Tournament(
                TOURNAMENT_ID,
                "mid-wars-open",
                "Mid Wars Open",
                status,
                settings.format(),
                ORGANIZER_PROFILE_ID,
                "Organizer",
                "Qualifier",
                "Rules",
                "TBD",
                settings.maxTeams(),
                startsAt,
                startsAt.plusDays(1),
                registrationOpensAt,
                registrationClosesAt,
                status.isPublicVisible(),
                AUTH_USER_ID,
                "UTC",
                checkInOpensAt,
                checkInClosesAt,
                status == TournamentStatus.PUBLISHED ? OffsetDateTime.parse("2026-05-12T00:00:00Z") : null,
                settings,
                approvedCount,
                OffsetDateTime.parse("2026-05-01T00:00:00Z"),
                OffsetDateTime.parse("2026-05-01T00:00:00Z"),
                null);
    }
}

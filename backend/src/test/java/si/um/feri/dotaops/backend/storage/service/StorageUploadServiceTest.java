package si.um.feri.dotaops.backend.storage.service;

import java.time.Clock;
import java.time.Instant;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.access.AccessDeniedException;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedProfile;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.config.properties.SupabaseStorageProperties;
import si.um.feri.dotaops.backend.profile.domain.Profile;
import si.um.feri.dotaops.backend.profile.repository.ProfileRepository;
import si.um.feri.dotaops.backend.storage.web.ConfirmStorageUploadRequest;
import si.um.feri.dotaops.backend.storage.web.CreateStorageUploadUrlRequest;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamMemberRepository;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class StorageUploadServiceTest {

    private static final UUID AUTH_USER_ID = UUID.fromString("11111111-1111-4111-8111-111111111111");
    private static final UUID PROFILE_ID = UUID.fromString("22222222-2222-4222-8222-222222222222");
    private static final UUID OTHER_PROFILE_ID = UUID.fromString("33333333-3333-4333-8333-333333333333");
    private static final UUID TEAM_ID = UUID.fromString("44444444-4444-4444-8444-444444444444");
    private static final UUID OTHER_TEAM_ID = UUID.fromString("55555555-5555-4555-8555-555555555555");
    private static final Instant NOW = Instant.parse("2026-12-08T12:00:00Z");
    private static final String PUBLIC = "https://project.supabase.co/storage/v1/object/public/";
    private static final byte[] PNG = {(byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n', 0, 0, 0, 13};
    private static final byte[] JPEG = {(byte) 0xFF, (byte) 0xD8, (byte) 0xFF, (byte) 0xE0, 0, 16, 'J', 'F', 'I', 'F',
            0, 1};
    private static final byte[] WEBP = {'R', 'I', 'F', 'F', 1, 2, 3, 4, 'W', 'E', 'B', 'P'};

    private final CurrentUserProvider currentUserProvider = mock(CurrentUserProvider.class);
    private final ProfileRepository profileRepository = mock(ProfileRepository.class);
    private final TeamRepository teamRepository = mock(TeamRepository.class);
    private final TeamMemberRepository teamMemberRepository = mock(TeamMemberRepository.class);
    private final SupabaseImageStorageService imageStorageService = mock(SupabaseImageStorageService.class);
    private final StorageUploadService storageUploadService = new StorageUploadService(
            currentUserProvider,
            profileRepository,
            teamRepository,
            teamMemberRepository,
            imageStorageService,
            new SupabaseStorageProperties(
                    "https://project.supabase.co",
                    "service-role-key",
                    "dotaops-images",
                    "avatars",
                    "team-assets"),
            Clock.fixed(NOW, ZoneOffset.UTC));

    @BeforeEach
    void setUp() {
        when(teamMemberRepository.existsActive(TEAM_ID, PROFILE_ID)).thenReturn(true);
        when(imageStorageService.publicUrl(anyString(), anyString()))
                .thenAnswer(invocation -> PUBLIC + invocation.getArgument(0) + "/" + invocation.getArgument(1));
        when(imageStorageService.createSignedUploadUrl(anyString(), anyString()))
                .thenAnswer(invocation -> signedUpload(invocation.getArgument(0), invocation.getArgument(1)));
    }

    // Upload URLs

    @Test
    void everyAvatarUploadGetsItsOwnPathInTheProfilesFolder() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);

        var first = storageUploadService.createCurrentAvatarUploadUrl(request("me.png", "image/png", 1024L));
        var second = storageUploadService.createCurrentAvatarUploadUrl(request("me.png", "image/png", 1024L));

        assertThat(first.bucket()).isEqualTo("avatars");
        assertThat(first.path()).matches("profiles/" + PROFILE_ID + "/avatar-[0-9a-f-]{36}\\.png");
        assertThat(second.path()).isNotEqualTo(first.path());
        assertThat(first.uploadUrl()).contains("/storage/v1/object/upload/sign/avatars/").doesNotContain("service-role");
        assertThat(first.uploadMethod()).isEqualTo("PUT");
        assertThat(first.upsert()).isFalse();
        assertThat(first.requiredHeaders()).doesNotContainKey("x-upsert").containsEntry("content-type", "image/png");
        assertThat(first.maxFileSizeBytes()).isEqualTo(2L * 1024L * 1024L);
    }

    @Test
    void logoAndBannerUploadsUseTheirOwnNamesAndLimits() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team(PROFILE_ID, null, null)));

        var logo = storageUploadService.createTeamLogoUploadUrl(TEAM_ID, request("logo.jpeg", "image/jpeg", 1024L));
        var banner = storageUploadService.createTeamBannerUploadUrl(
                TEAM_ID, request("banner.webp", "image/webp", 4L * 1024L * 1024L));

        assertThat(logo.bucket()).isEqualTo("team-assets");
        assertThat(logo.path()).matches("teams/" + TEAM_ID + "/logo-[0-9a-f-]{36}\\.jpg");
        assertThat(logo.maxFileSizeBytes()).isEqualTo(2L * 1024L * 1024L);
        assertThat(banner.path()).matches("teams/" + TEAM_ID + "/banner-[0-9a-f-]{36}\\.webp");
        assertThat(banner.maxFileSizeBytes()).isEqualTo(5L * 1024L * 1024L);
    }

    @Test
    void uploadUrlRejectsSvgWrongExtensionAndOversizedFiles() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team(PROFILE_ID, null, null)));

        assertThatThrownBy(() -> storageUploadService.createCurrentAvatarUploadUrl(
                request("avatar.svg", "image/svg+xml", 1024L)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Avatar must be a png, jpeg or webp image.");
        assertThatThrownBy(() -> storageUploadService.createCurrentAvatarUploadUrl(
                request("avatar.png", "image/jpeg", 1024L)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Avatar file extension must match the content type.");
        assertThatThrownBy(() -> storageUploadService.createTeamLogoUploadUrl(
                TEAM_ID, request("logo.png", "image/png", 3L * 1024L * 1024L)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Team logo image must be 2MB or smaller.");
        verify(imageStorageService, never()).createSignedUploadUrl(any(), any());
    }

    @Test
    void onlyTheActiveCaptainOrAnAdminManagesTeamImages() {
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team(PROFILE_ID, null, null)));

        signedIn(OTHER_PROFILE_ID, ProfileRole.ORGANIZER);
        assertThatThrownBy(() -> storageUploadService.createTeamLogoUploadUrl(
                TEAM_ID, request("logo.png", "image/png", 1024L)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Only the team captain or an admin can manage team images.");

        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(teamMemberRepository.existsActive(TEAM_ID, PROFILE_ID)).thenReturn(false);
        assertThatThrownBy(() -> storageUploadService.createTeamBannerUploadUrl(
                TEAM_ID, request("banner.png", "image/png", 1024L)))
                .isInstanceOf(AccessDeniedException.class);
        verify(imageStorageService, never()).createSignedUploadUrl(any(), any());

        signedIn(OTHER_PROFILE_ID, ProfileRole.ADMIN);
        assertThat(storageUploadService.createTeamBannerUploadUrl(
                TEAM_ID, request("banner.png", "image/png", 1024L)).path())
                .startsWith("teams/" + TEAM_ID + "/banner-");
    }

    // Confirm: the same checks for every kind

    @Test
    void confirmedAvatarIsStoredWithTheServersUrlAndPath() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(profile(null)));
        String path = avatarPath("png");
        stored("avatars", path, 1024, "image/png", PNG);
        when(profileRepository.updateAvatarStorage(PROFILE_ID, PUBLIC + "avatars/" + path, path))
                .thenReturn(Optional.of(profile(path)));

        var response = storageUploadService.confirmCurrentAvatar(
                new ConfirmStorageUploadRequest("avatars", path, PUBLIC + "avatars/" + path));

        assertThat(response.avatarUrl()).isEqualTo(PUBLIC + "avatars/" + path);
        assertThat(response.persisted()).isTrue();
        verify(imageStorageService, never()).deleteObjects(any(), any());
    }

    @Test
    void confirmedLogoAndBannerAreStoredAfterTheSameChecks() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team(PROFILE_ID, null, null)));
        String logo = "teams/" + TEAM_ID + "/logo-" + UUID.randomUUID() + ".jpg";
        String banner = "teams/" + TEAM_ID + "/banner-" + UUID.randomUUID() + ".webp";
        stored("team-assets", logo, 2048, "image/jpeg", JPEG);
        stored("team-assets", banner, 4L * 1024L * 1024L, "image/webp", WEBP);
        when(teamRepository.updateLogoStorage(TEAM_ID, PUBLIC + "team-assets/" + logo, logo))
                .thenReturn(Optional.of(team(PROFILE_ID, logo, null)));
        when(teamRepository.updateBannerStorage(TEAM_ID, PUBLIC + "team-assets/" + banner, banner))
                .thenReturn(Optional.of(team(PROFILE_ID, logo, banner)));

        storageUploadService.confirmTeamLogo(TEAM_ID, new ConfirmStorageUploadRequest("team-assets", logo, null));
        storageUploadService.confirmTeamBanner(TEAM_ID, new ConfirmStorageUploadRequest("team-assets", banner, null));

        verify(teamRepository).updateLogoStorage(TEAM_ID, PUBLIC + "team-assets/" + logo, logo);
        verify(teamRepository).updateBannerStorage(TEAM_ID, PUBLIC + "team-assets/" + banner, banner);
    }

    @Test
    void confirmRejectsAMissingObject() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(profile(null)));
        String path = avatarPath("png");
        when(imageStorageService.objectInfo("avatars", path)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> storageUploadService.confirmCurrentAvatar(
                new ConfirmStorageUploadRequest("avatars", path, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Avatar upload was not found. Upload the file before confirming it.");
        verify(profileRepository, never()).updateAvatarStorage(any(), any(), any());
    }

    @Test
    void confirmRejectsAnotherOwnersObjectWithoutReadingIt() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(profile(null)));
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team(PROFILE_ID, null, null)));

        for (String foreign : List.of(
                "profiles/" + OTHER_PROFILE_ID + "/avatar-" + UUID.randomUUID() + ".png",
                "teams/" + TEAM_ID + "/logo-" + UUID.randomUUID() + ".png",
                "profiles/" + PROFILE_ID + "/logo-" + UUID.randomUUID() + ".png")) {
            assertThatThrownBy(() -> storageUploadService.confirmCurrentAvatar(
                    new ConfirmStorageUploadRequest("avatars", foreign, null)))
                    .as(foreign)
                    .isInstanceOf(AccessDeniedException.class)
                    .hasMessage("Avatar upload path does not belong to this profile.");
        }
        assertThatThrownBy(() -> storageUploadService.confirmTeamLogo(TEAM_ID, new ConfirmStorageUploadRequest(
                "team-assets", "teams/" + OTHER_TEAM_ID + "/logo-" + UUID.randomUUID() + ".png", null)))
                .isInstanceOf(AccessDeniedException.class)
                .hasMessage("Team logo upload path does not belong to this team.");
        assertThatThrownBy(() -> storageUploadService.confirmTeamBanner(TEAM_ID, new ConfirmStorageUploadRequest(
                "team-assets", "teams/" + TEAM_ID + "/logo-" + UUID.randomUUID() + ".png", null)))
                .as("a logo path is not a banner")
                .isInstanceOf(AccessDeniedException.class);
        verify(imageStorageService, never()).objectInfo(any(), any());
        verify(imageStorageService, never()).deleteObjects(any(), any());
    }

    @Test
    void confirmRejectsAndDeletesATooLargeObject() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team(PROFILE_ID, null, null)));
        String path = "teams/" + TEAM_ID + "/logo-" + UUID.randomUUID() + ".png";
        stored("team-assets", path, 2L * 1024L * 1024L + 1, "image/png", PNG);

        assertThatThrownBy(() -> storageUploadService.confirmTeamLogo(
                TEAM_ID, new ConfirmStorageUploadRequest("team-assets", path, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Team logo image must be 2MB or smaller.");
        verify(imageStorageService).deleteObjects("team-assets", List.of(path));
        verify(teamRepository, never()).updateLogoStorage(any(), any(), any());
    }

    @Test
    void confirmRejectsAndDeletesAnEmptyObject() {
        rejectsAvatar(0, "image/png", PNG, "Avatar file is empty.");
    }

    @Test
    void confirmRejectsAndDeletesAWrongStoredContentType() {
        rejectsAvatar(1024, "image/svg+xml", PNG, "Avatar content type does not match the file extension.");
        rejectsAvatar(1024, "image/jpeg", PNG, "Avatar content type does not match the file extension.");
        rejectsAvatar(1024, null, PNG, "Avatar content type does not match the file extension.");
    }

    @Test
    void confirmRejectsAndDeletesSpoofedBytes() {
        byte[] html = "<svg onload=alert(1)>".getBytes();
        rejectsAvatar(1024, "image/png", html, "Avatar file is not a valid png image.");
        rejectsAvatar(1024, "image/png", JPEG, "Avatar file is not a valid png image.");
        rejectsAvatar(1024, "image/png", new byte[] {(byte) 0x89, 'P'}, "Avatar file is not a valid png image.");
    }

    @Test
    void confirmRejectsAnUploadOlderThanTheConfirmWindow() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(profile(null)));
        String path = avatarPath("png");
        when(imageStorageService.objectInfo("avatars", path)).thenReturn(Optional.of(new StoredObjectInfo(
                1024, "image/png", OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC).minusHours(7))));

        assertThatThrownBy(() -> storageUploadService.confirmCurrentAvatar(
                new ConfirmStorageUploadRequest("avatars", path, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Avatar upload has expired. Upload the file again.");
        verify(imageStorageService).deleteObjects("avatars", List.of(path));
    }

    @Test
    void aFailedDeleteStillRejectsTheUpload() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(profile(null)));
        String path = avatarPath("png");
        stored("avatars", path, 1024, "image/png", JPEG);
        doThrow(new ConflictException("down")).when(imageStorageService).deleteObjects(any(), any());

        assertThatThrownBy(() -> storageUploadService.confirmCurrentAvatar(
                new ConfirmStorageUploadRequest("avatars", path, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Avatar file is not a valid png image.");
    }

    @Test
    void confirmingTheCurrentPathAgainChangesNothingInStorage() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        String path = "profiles/" + PROFILE_ID + "/avatar.png";
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(profile(path)));
        when(profileRepository.updateAvatarStorage(PROFILE_ID, PUBLIC + "avatars/" + path, path))
                .thenReturn(Optional.of(profile(path)));

        storageUploadService.confirmCurrentAvatar(new ConfirmStorageUploadRequest("avatars", path, null));

        verify(imageStorageService, never()).objectInfo(any(), any());
        verify(imageStorageService, never()).deleteObjects(any(), any());
    }

    @Test
    void confirmRejectsAWrongBucketOrPublicUrl() {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(teamRepository.findById(TEAM_ID)).thenReturn(Optional.of(team(PROFILE_ID, null, null)));
        String path = "teams/" + TEAM_ID + "/logo-" + UUID.randomUUID() + ".png";

        assertThatThrownBy(() -> storageUploadService.confirmTeamLogo(
                TEAM_ID, new ConfirmStorageUploadRequest("avatars", path, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Storage bucket is invalid.");
        assertThatThrownBy(() -> storageUploadService.confirmTeamLogo(TEAM_ID, new ConfirmStorageUploadRequest(
                "team-assets", path, "https://attacker.example.test/logo.png")))
                .isInstanceOf(BadRequestException.class)
                .hasMessage("Storage public URL does not match the bucket and path.");
        verify(teamRepository, never()).updateLogoStorage(eq(TEAM_ID), any(), any());
    }

    private void rejectsAvatar(long size, String contentType, byte[] head, String message) {
        signedIn(PROFILE_ID, ProfileRole.PLAYER);
        when(profileRepository.findById(PROFILE_ID)).thenReturn(Optional.of(profile(null)));
        String path = avatarPath("png");
        stored("avatars", path, size, contentType, head);

        assertThatThrownBy(() -> storageUploadService.confirmCurrentAvatar(
                new ConfirmStorageUploadRequest("avatars", path, null)))
                .isInstanceOf(BadRequestException.class)
                .hasMessage(message);
        verify(imageStorageService).deleteObjects("avatars", List.of(path));
        verify(profileRepository, never()).updateAvatarStorage(any(), any(), eq(path));
    }

    private void stored(String bucket, String path, long size, String contentType, byte[] head) {
        when(imageStorageService.objectInfo(bucket, path)).thenReturn(Optional.of(new StoredObjectInfo(
                size, contentType, OffsetDateTime.ofInstant(NOW, ZoneOffset.UTC).minusMinutes(5))));
        when(imageStorageService.readHead(eq(bucket), eq(path), anyInt())).thenReturn(head);
    }

    private void signedIn(UUID profileId, ProfileRole role) {
        when(currentUserProvider.requireProfile())
                .thenReturn(new AuthenticatedProfile(profileId, AUTH_USER_ID, "MidPulse", role));
    }

    private static String avatarPath(String extension) {
        return "profiles/" + PROFILE_ID + "/avatar-" + UUID.randomUUID() + "." + extension;
    }

    private static CreateStorageUploadUrlRequest request(String fileName, String contentType, long size) {
        return new CreateStorageUploadUrlRequest(fileName, contentType, size);
    }

    private static SignedStorageUpload signedUpload(String bucket, String path) {
        return new SignedStorageUpload(
                bucket,
                path,
                "https://project.supabase.co/storage/v1/object/upload/sign/" + bucket + "/" + path + "?token=t",
                "t",
                PUBLIC + bucket + "/" + path,
                7200);
    }

    private static Team team(UUID captainProfileId, String logoPath, String bannerPath) {
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T00:00:00Z");
        return new Team(TEAM_ID, "Ancient Stack", "AS", "ancient-stack", captainProfileId, "MidPulse", "EU",
                null, logoPath, null, bannerPath, "Tier two squad", AUTH_USER_ID, now, now);
    }

    private static Profile profile(String avatarPath) {
        OffsetDateTime now = OffsetDateTime.parse("2026-05-12T00:00:00Z");
        return new Profile(PROFILE_ID, AUTH_USER_ID, "MidPulse", "Mid Pulse", null, null, ProfileRole.PLAYER,
                null, avatarPath, null, null, now, now, now, now);
    }
}

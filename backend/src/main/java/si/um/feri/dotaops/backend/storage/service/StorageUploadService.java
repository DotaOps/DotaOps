package si.um.feri.dotaops.backend.storage.service;

import java.time.Clock;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.util.StringUtils;

import si.um.feri.dotaops.backend.auth.domain.AuthenticatedProfile;
import si.um.feri.dotaops.backend.auth.domain.ProfileRole;
import si.um.feri.dotaops.backend.auth.service.CurrentUserProvider;
import si.um.feri.dotaops.backend.common.error.BadRequestException;
import si.um.feri.dotaops.backend.common.error.ResourceNotFoundException;
import si.um.feri.dotaops.backend.config.properties.SupabaseStorageProperties;
import si.um.feri.dotaops.backend.profile.repository.ProfileRepository;
import si.um.feri.dotaops.backend.profile.web.AvatarUploadResponse;
import si.um.feri.dotaops.backend.storage.web.ConfirmStorageUploadRequest;
import si.um.feri.dotaops.backend.storage.web.CreateStorageUploadUrlRequest;
import si.um.feri.dotaops.backend.storage.web.StorageUploadUrlResponse;
import si.um.feri.dotaops.backend.team.domain.Team;
import si.um.feri.dotaops.backend.team.repository.TeamMemberRepository;
import si.um.feri.dotaops.backend.team.repository.TeamRepository;
import si.um.feri.dotaops.backend.team.web.TeamResponse;

/**
 * The one upload pipeline for avatars, team logos and team banners (41, #180): a signed upload URL for a new unique
 * path, the browser's upload, then a confirm that checks the object on the server before the database references it.
 * See {@code docs/reference/backend-storage-upload-api.md}.
 */
@Service
public class StorageUploadService {

    private static final Logger LOGGER = LoggerFactory.getLogger(StorageUploadService.class);
    /**
     * How long after the upload it may still be confirmed; the signed URL lives two hours. {@link StorageCleanupJob}
     * deletes only unreferenced objects older than its grace period, which must stay longer than this window.
     */
    static final Duration CONFIRM_WINDOW = Duration.ofHours(6);
    private static final Pattern SAFE_PATH_PATTERN = Pattern.compile("^[A-Za-z0-9._/-]+$");

    private final CurrentUserProvider currentUserProvider;
    private final ProfileRepository profileRepository;
    private final TeamRepository teamRepository;
    private final TeamMemberRepository teamMemberRepository;
    private final SupabaseImageStorageService imageStorageService;
    private final SupabaseStorageProperties storageProperties;
    private final Clock clock;

    @Autowired
    public StorageUploadService(
            CurrentUserProvider currentUserProvider,
            ProfileRepository profileRepository,
            TeamRepository teamRepository,
            TeamMemberRepository teamMemberRepository,
            SupabaseImageStorageService imageStorageService,
            SupabaseStorageProperties storageProperties
    ) {
        this(currentUserProvider, profileRepository, teamRepository, teamMemberRepository, imageStorageService,
                storageProperties, Clock.systemUTC());
    }

    StorageUploadService(
            CurrentUserProvider currentUserProvider,
            ProfileRepository profileRepository,
            TeamRepository teamRepository,
            TeamMemberRepository teamMemberRepository,
            SupabaseImageStorageService imageStorageService,
            SupabaseStorageProperties storageProperties,
            Clock clock
    ) {
        this.currentUserProvider = currentUserProvider;
        this.profileRepository = profileRepository;
        this.teamRepository = teamRepository;
        this.teamMemberRepository = teamMemberRepository;
        this.imageStorageService = imageStorageService;
        this.storageProperties = storageProperties;
        this.clock = clock;
    }

    public StorageUploadUrlResponse createCurrentAvatarUploadUrl(CreateStorageUploadUrlRequest request) {
        AuthenticatedProfile profile = currentUserProvider.requireProfile();
        return createUploadUrl(ImageKind.AVATAR, profile.profileId(), request);
    }

    @Transactional
    public AvatarUploadResponse confirmCurrentAvatar(ConfirmStorageUploadRequest request) {
        AuthenticatedProfile profile = currentUserProvider.requireProfile();
        String currentPath = profileRepository.findById(profile.profileId())
                .orElseThrow(() -> new ResourceNotFoundException("Profile", "id", profile.profileId()))
                .avatarPath();
        VerifiedUpload upload = verifyUpload(ImageKind.AVATAR, profile.profileId(), currentPath, request);

        profileRepository.updateAvatarStorage(profile.profileId(), upload.publicUrl(), upload.path())
                .orElseThrow(() -> new ResourceNotFoundException("Profile", "id", profile.profileId()));

        return new AvatarUploadResponse(upload.publicUrl(), "Avatar upload confirmed.", true);
    }

    public StorageUploadUrlResponse createTeamLogoUploadUrl(UUID teamId, CreateStorageUploadUrlRequest request) {
        Team team = requireManagedTeam(teamId);
        return createUploadUrl(ImageKind.TEAM_LOGO, team.id(), request);
    }

    @Transactional
    public TeamResponse confirmTeamLogo(UUID teamId, ConfirmStorageUploadRequest request) {
        Team team = requireManagedTeam(teamId);
        VerifiedUpload upload = verifyUpload(ImageKind.TEAM_LOGO, team.id(), team.logoPath(), request);

        return teamRepository.updateLogoStorage(team.id(), upload.publicUrl(), upload.path())
                .map(TeamResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", team.id()));
    }

    public StorageUploadUrlResponse createTeamBannerUploadUrl(UUID teamId, CreateStorageUploadUrlRequest request) {
        Team team = requireManagedTeam(teamId);
        return createUploadUrl(ImageKind.TEAM_BANNER, team.id(), request);
    }

    @Transactional
    public TeamResponse confirmTeamBanner(UUID teamId, ConfirmStorageUploadRequest request) {
        Team team = requireManagedTeam(teamId);
        VerifiedUpload upload = verifyUpload(ImageKind.TEAM_BANNER, team.id(), team.bannerPath(), request);

        return teamRepository.updateBannerStorage(team.id(), upload.publicUrl(), upload.path())
                .map(TeamResponse::from)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", team.id()));
    }

    private StorageUploadUrlResponse createUploadUrl(
            ImageKind kind,
            UUID ownerId,
            CreateStorageUploadUrlRequest request
    ) {
        ImageFormat format = validateImage(kind, request);
        String path = kind.newPath(ownerId, format);
        SignedStorageUpload upload = imageStorageService.createSignedUploadUrl(kind.bucket(storageProperties), path);

        return StorageUploadUrlResponse.from(upload, kind.maxBytes(), format.contentType());
    }

    /**
     * Checks an uploaded object before anything references it: the path is the owner's, the object exists, was
     * uploaded recently, is not empty or too large, and its stored type, extension and first bytes are the same image
     * format. An object that fails is deleted. Confirming the path that is already current changes nothing.
     */
    private VerifiedUpload verifyUpload(
            ImageKind kind,
            UUID ownerId,
            String currentPath,
            ConfirmStorageUploadRequest request
    ) {
        String bucket = kind.bucket(storageProperties);
        String path = normalizePath(request.path());
        requireBucket(bucket, request.bucket());
        if (!kind.ownsPath(ownerId, path)) {
            throw new AccessDeniedException(kind.label() + " upload path does not belong to this "
                    + (kind == ImageKind.AVATAR ? "profile." : "team."));
        }
        String publicUrl = publicUrl(bucket, path, request.publicUrl());
        if (path.equals(currentPath)) {
            return new VerifiedUpload(path, publicUrl);
        }

        StoredObjectInfo info = imageStorageService.objectInfo(bucket, path)
                .orElseThrow(() -> new BadRequestException(
                        kind.label() + " upload was not found. Upload the file before confirming it."));
        try {
            verifyObject(kind, bucket, path, info);
        } catch (BadRequestException exception) {
            discard(bucket, path);
            throw exception;
        }

        return new VerifiedUpload(path, publicUrl);
    }

    private void verifyObject(ImageKind kind, String bucket, String path, StoredObjectInfo info) {
        ImageFormat format = ImageKind.formatOfPath(path)
                .orElseThrow(() -> new BadRequestException(kind.label() + " file extension is not supported."));
        if (info.createdAt() != null && info.createdAt().isBefore(OffsetDateTime.now(clock).minus(CONFIRM_WINDOW))) {
            throw new BadRequestException(kind.label() + " upload has expired. Upload the file again.");
        }
        if (info.sizeBytes() <= 0) {
            throw new BadRequestException(kind.label() + " file is empty.");
        }
        if (info.sizeBytes() > kind.maxBytes()) {
            throw new BadRequestException(kind.label() + " image must be " + megabytes(kind) + "MB or smaller.");
        }
        if (ImageFormat.fromContentType(info.contentType()).filter(format::equals).isEmpty()) {
            throw new BadRequestException(kind.label() + " content type does not match the file extension.");
        }
        byte[] head = imageStorageService.readHead(bucket, path, ImageFormat.SIGNATURE_BYTES);
        if (!format.matchesSignature(head)) {
            throw new BadRequestException(kind.label() + " file is not a valid " + format.extension() + " image.");
        }
    }

    private void discard(String bucket, String path) {
        try {
            imageStorageService.deleteObjects(bucket, List.of(path));
        } catch (RuntimeException exception) {
            // Nothing references the object, so the cleanup job removes it later.
            LOGGER.warn("Rejected upload {} in bucket {} could not be deleted now.", path, bucket, exception);
        }
    }

    private Team requireManagedTeam(UUID teamId) {
        AuthenticatedProfile profile = currentUserProvider.requireProfile();
        Team team = teamRepository.findById(teamId)
                .orElseThrow(() -> new ResourceNotFoundException("Team", "id", teamId));
        requireTeamCaptain(profile, team);
        return team;
    }

    /** The same rule as the team's other edits in {@code TeamService}: the active captain, or an admin. */
    private void requireTeamCaptain(AuthenticatedProfile profile, Team team) {
        if (profile.role() == ProfileRole.ADMIN) {
            return;
        }
        if (profile.role() != ProfileRole.PLAYER
                || !profile.profileId().equals(team.captainProfileId())
                || !teamMemberRepository.existsActive(team.id(), profile.profileId())) {
            throw new AccessDeniedException("Only the team captain or an admin can manage team images.");
        }
    }

    private ImageFormat validateImage(ImageKind kind, CreateStorageUploadUrlRequest request) {
        String label = kind.label();
        if (request == null) {
            throw new BadRequestException(label + " upload metadata is required.");
        }
        if (request.fileSizeBytes() == null || request.fileSizeBytes() <= 0) {
            throw new BadRequestException(label + " file size is required.");
        }
        if (request.fileSizeBytes() > kind.maxBytes()) {
            throw new BadRequestException(label + " image must be " + megabytes(kind) + "MB or smaller.");
        }
        if (!StringUtils.hasText(request.contentType())) {
            throw new BadRequestException(label + " content type is required.");
        }
        ImageFormat format = ImageFormat.fromContentType(request.contentType())
                .orElseThrow(() -> new BadRequestException(label + " must be a png, jpeg or webp image."));

        String requestedExtension = extensionFromFileName(label, request.fileName());
        if (ImageFormat.fromExtension(requestedExtension).filter(format::equals).isEmpty()) {
            throw new BadRequestException(label + " file extension must match the content type.");
        }

        return format;
    }

    private String extensionFromFileName(String label, String fileName) {
        if (!StringUtils.hasText(fileName)) {
            throw new BadRequestException(label + " file name is required.");
        }

        String normalized = fileName.trim().toLowerCase(Locale.ROOT);
        int dot = normalized.lastIndexOf('.');
        if (dot < 0 || dot == normalized.length() - 1) {
            throw new BadRequestException(label + " file extension is required.");
        }

        return normalized.substring(dot + 1);
    }

    private static long megabytes(ImageKind kind) {
        return kind.maxBytes() / 1024 / 1024;
    }

    private void requireBucket(String expectedBucket, String actualBucket) {
        if (!expectedBucket.equals(actualBucket)) {
            throw new BadRequestException("Storage bucket is invalid.");
        }
    }

    private String normalizePath(String path) {
        if (!StringUtils.hasText(path)) {
            throw new BadRequestException("Storage path is required.");
        }

        String normalized = path.trim().replace('\\', '/');
        while (normalized.startsWith("/")) {
            normalized = normalized.substring(1);
        }
        if (!SAFE_PATH_PATTERN.matcher(normalized).matches()
                || normalized.contains("//")
                || normalized.contains("/../")
                || normalized.startsWith("../")
                || normalized.endsWith("/..")
                || normalized.contains("/./")
                || normalized.startsWith("./")
                || normalized.endsWith("/.")) {
            throw new BadRequestException("Storage path is invalid.");
        }

        return normalized;
    }

    private String publicUrl(String bucket, String path, String requestedPublicUrl) {
        String publicUrl = imageStorageService.publicUrl(bucket, path);
        if (StringUtils.hasText(requestedPublicUrl) && !publicUrl.equals(requestedPublicUrl.trim())) {
            throw new BadRequestException("Storage public URL does not match the bucket and path.");
        }

        return publicUrl;
    }

    private record VerifiedUpload(
            String path,
            String publicUrl
    ) {
    }
}

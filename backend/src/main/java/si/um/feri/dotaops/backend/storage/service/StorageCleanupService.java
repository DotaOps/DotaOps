package si.um.feri.dotaops.backend.storage.service;

import java.time.Duration;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.dao.DataAccessException;
import org.springframework.stereotype.Service;

import si.um.feri.dotaops.backend.common.error.ConflictException;
import si.um.feri.dotaops.backend.config.properties.SupabaseStorageProperties;
import si.um.feri.dotaops.backend.storage.repository.StorageObjectRepository;

/**
 * Deletes uploads that nothing references (41, #180): rejected or abandoned uploads and images that a newer one
 * replaced. An object is deleted only when it is older than the grace period and no profile or team names it by
 * path or by URL. Running it again deletes nothing more, and deleting a path that is already gone is no error.
 */
@Service
public class StorageCleanupService {

    private static final Logger LOGGER = LoggerFactory.getLogger(StorageCleanupService.class);

    private final StorageObjectRepository storageObjectRepository;
    private final SupabaseImageStorageService imageStorageService;
    private final SupabaseStorageProperties storageProperties;
    private final Duration grace;
    private final int batchSize;

    public StorageCleanupService(
            StorageObjectRepository storageObjectRepository,
            SupabaseImageStorageService imageStorageService,
            SupabaseStorageProperties storageProperties,
            @Value("${dotaops.storage.cleanup.grace:24h}") Duration grace,
            @Value("${dotaops.storage.cleanup.batch-size:200}") int batchSize
    ) {
        if (grace.compareTo(StorageUploadService.CONFIRM_WINDOW) <= 0) {
            throw new IllegalStateException("dotaops.storage.cleanup.grace must be longer than the confirm window ("
                    + StorageUploadService.CONFIRM_WINDOW + ").");
        }
        if (batchSize < 1) {
            throw new IllegalStateException("dotaops.storage.cleanup.batch-size must be positive.");
        }
        this.storageObjectRepository = storageObjectRepository;
        this.imageStorageService = imageStorageService;
        this.storageProperties = storageProperties;
        this.grace = grace;
        this.batchSize = batchSize;
    }

    /** One pass over both buckets; returns how many objects were deleted. */
    public int cleanUp() {
        if (!imageStorageService.isConfigured()) {
            LOGGER.debug("Storage cleanup skipped: Supabase Storage is not configured.");
            return 0;
        }
        try {
            if (!storageObjectRepository.storageSchemaPresent()) {
                LOGGER.debug("Storage cleanup skipped: the database has no storage schema.");
                return 0;
            }
            String avatars = ImageKind.AVATAR.bucket(storageProperties);
            String teamAssets = ImageKind.TEAM_LOGO.bucket(storageProperties);
            return delete(avatars, storageObjectRepository.findUnreferencedAvatars(
                    avatars, publicUrlPrefix(avatars), grace, batchSize))
                    + delete(teamAssets, storageObjectRepository.findUnreferencedTeamAssets(
                    teamAssets, publicUrlPrefix(teamAssets), grace, batchSize));
        } catch (DataAccessException exception) {
            LOGGER.warn("Storage cleanup could not read storage.objects.", exception);
            return 0;
        }
    }

    private int delete(String bucket, List<String> paths) {
        if (paths.isEmpty()) {
            return 0;
        }
        try {
            imageStorageService.deleteObjects(bucket, paths);
        } catch (ConflictException exception) {
            LOGGER.warn("Storage cleanup could not delete {} objects in bucket {}; the next run retries.",
                    paths.size(), bucket);
            return 0;
        }
        LOGGER.info("Storage cleanup deleted {} unreferenced objects in bucket {}.", paths.size(), bucket);
        return paths.size();
    }

    /** Object names use only URL-safe characters, so the public URL is this prefix plus the name. */
    private String publicUrlPrefix(String bucket) {
        return storageProperties.url().replaceAll("/+$", "") + "/storage/v1/object/public/" + bucket + "/";
    }
}

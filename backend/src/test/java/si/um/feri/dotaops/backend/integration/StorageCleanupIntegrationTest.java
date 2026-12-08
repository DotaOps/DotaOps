package si.um.feri.dotaops.backend.integration;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import si.um.feri.dotaops.backend.config.properties.SupabaseStorageProperties;
import si.um.feri.dotaops.backend.storage.repository.StorageObjectRepository;
import si.um.feri.dotaops.backend.storage.service.StorageCleanupService;
import si.um.feri.dotaops.backend.storage.service.SupabaseImageStorageService;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.Mockito.when;

/**
 * The cleanup of unreferenced uploads (41, #180) against Postgres. CI has no Supabase Storage, so each test creates a
 * minimal {@code storage.objects} in its own rolled-back transaction; the Storage API is a mock that records deletes.
 */
@SpringBootTest
@ActiveProfiles("integration")
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
class StorageCleanupIntegrationTest extends PostgresIntegrationTestSupport {

    private static final String STORAGE_URL = "https://project.supabase.co";
    private static final String PUBLIC_PREFIX = STORAGE_URL + "/storage/v1/object/public/";

    @Autowired
    private StorageObjectRepository storageObjectRepository;

    @MockitoBean
    private SupabaseImageStorageService imageStorageService;

    @Test
    void deletesOnlyOldObjectsThatNoProfileOrTeamReferences() {
        List<String> deleted = inRolledBackTransaction(() -> {
            ensureStorageObjects();
            UUID profileId = upsertProfile(UUID.randomUUID(), "player");
            UUID urlProfileId = upsertProfile(UUID.randomUUID(), "player");
            UUID teamId = insertTeam(profileId);
            String current = "profiles/" + profileId + "/avatar-" + UUID.randomUUID() + ".png";
            String replaced = "profiles/" + profileId + "/avatar-" + UUID.randomUUID() + ".png";
            String fresh = "profiles/" + profileId + "/avatar-" + UUID.randomUUID() + ".png";
            String byUrl = "profiles/" + urlProfileId + "/avatar.png";
            String logo = "teams/" + teamId + "/logo-" + UUID.randomUUID() + ".webp";
            String banner = "teams/" + teamId + "/banner.jpg";
            String oldBanner = "teams/" + teamId + "/banner-" + UUID.randomUUID() + ".jpg";
            String foreign = "other/" + UUID.randomUUID() + ".png";
            jdbcTemplate.update("update public.profiles set avatar_path = ? where id = ?", current, profileId);
            jdbcTemplate.update("update public.profiles set avatar_url = ?, avatar_path = null where id = ?",
                    PUBLIC_PREFIX + "avatars/" + byUrl, urlProfileId);
            jdbcTemplate.update("update public.teams set logo_path = ?, banner_url = ? where id = ?",
                    logo, PUBLIC_PREFIX + "team-assets/" + banner, teamId);
            insertObject("avatars", current, "2 days");
            insertObject("avatars", replaced, "2 days");
            insertObject("avatars", fresh, "1 hour");
            insertObject("avatars", byUrl, "30 days");
            insertObject("avatars", foreign, "30 days");
            insertObject("team-assets", logo, "2 days");
            insertObject("team-assets", banner, "2 days");
            insertObject("team-assets", oldBanner, "2 days");

            List<String> recorded = recordDeletes();
            int count = service().cleanUp();

            assertThat(count).isEqualTo(2);
            assertThat(recorded).containsExactlyInAnyOrder("avatars:" + replaced, "team-assets:" + oldBanner);
            return recorded;
        });

        assertThat(deleted).hasSize(2);
    }

    @Test
    void aSecondRunFindsNothingOnceTheObjectsAreGone() {
        inRolledBackTransaction(() -> {
            ensureStorageObjects();
            UUID profileId = upsertProfile(UUID.randomUUID(), "player");
            String orphan = "profiles/" + profileId + "/avatar-" + UUID.randomUUID() + ".png";
            insertObject("avatars", orphan, "2 days");
            List<String> recorded = recordDeletes(true);
            StorageCleanupService service = service();

            assertThat(service.cleanUp()).isOne();
            assertThat(service.cleanUp()).as("idempotent").isZero();
            assertThat(recorded).containsExactly("avatars:" + orphan);
            return null;
        });
    }

    @Test
    void doesNothingWithoutStorageConfiguration() {
        when(imageStorageService.isConfigured()).thenReturn(false);

        assertThat(service().cleanUp()).isZero();
    }

    private StorageCleanupService service() {
        when(imageStorageService.isConfigured()).thenReturn(true);
        return new StorageCleanupService(
                storageObjectRepository,
                imageStorageService,
                new SupabaseStorageProperties(STORAGE_URL, "service-role-key", "dotaops-images", "avatars",
                        "team-assets"),
                Duration.ofHours(24),
                200);
    }

    private List<String> recordDeletes() {
        return recordDeletes(false);
    }

    /** Records deleted paths; with {@code removeRows}, also removes them from storage.objects as the API would. */
    private List<String> recordDeletes(boolean removeRows) {
        List<String> recorded = new ArrayList<>();
        doAnswer(invocation -> {
            String bucket = invocation.getArgument(0);
            List<String> paths = invocation.getArgument(1);
            paths.forEach(path -> recorded.add(bucket + ":" + path));
            if (removeRows) {
                paths.forEach(path -> jdbcTemplate.update(
                        "delete from storage.objects where bucket_id = ? and name = ?", bucket, path));
            }
            return null;
        }).when(imageStorageService).deleteObjects(eq("avatars"), anyList());
        doAnswer(invocation -> {
            String bucket = invocation.getArgument(0);
            List<String> paths = invocation.getArgument(1);
            paths.forEach(path -> recorded.add(bucket + ":" + path));
            return null;
        }).when(imageStorageService).deleteObjects(eq("team-assets"), anyList());
        return recorded;
    }

    private void ensureStorageObjects() {
        if (!storageObjectRepository.storageSchemaPresent()) {
            jdbcTemplate.execute("create schema if not exists storage");
            jdbcTemplate.execute(
                    """
                    create table storage.objects (
                      id uuid primary key default gen_random_uuid(),
                      bucket_id text not null,
                      name text not null,
                      created_at timestamptz not null default now()
                    )
                    """);
        }
    }

    private void insertObject(String bucket, String name, String age) {
        jdbcTemplate.update(
                "insert into storage.objects (bucket_id, name, created_at) values (?, ?, now() - ?::interval)",
                bucket, name, age);
    }

    private UUID insertTeam(UUID captainProfileId) {
        String suffix = uniqueSuffix();
        return jdbcTemplate.queryForObject(
                "insert into public.teams (name, slug, captain_profile_id) values (?, ?, ?) returning id",
                UUID.class,
                "Storage Cleanup Team " + suffix,
                "storage-cleanup-team-" + suffix,
                captainProfileId);
    }
}

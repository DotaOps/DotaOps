package si.um.feri.dotaops.backend.config.properties;

import java.nio.file.Path;
import java.util.List;
import java.util.UUID;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Settings of the season replay command (plan section 4, "Replay command"), active with the {@code replay} profile.
 *
 * @param manifest           season manifest written by {@code tools/replay/manifest.py}; bound as text, because
 *                           Spring resolves a relative {@code Path} against the servlet context in a web app
 * @param leagues            OpenDota league ids to load; empty loads every event of the manifest
 * @param organizerProfileId optional profile added as {@code organizer} staff to every replayed tournament, so the
 *                           demo organizer account sees them in organizer analytics
 * @param maxImportPasses    upper bound on worker passes while the replay drains its import queue
 * @param reimport           queue every game of the loaded events again, also those already imported (after a
 *                           normalizer change, or once the hero catalog is complete)
 * @param allowRemoteDatabase the replay refuses any database that is not on this machine unless this is true, so a
 *                           {@code .env} pointing at the hosted project is never written to by accident
 */
@ConfigurationProperties(prefix = "dotaops.replay")
public record ReplayProperties(
        String manifest,
        List<Long> leagues,
        UUID organizerProfileId,
        Integer maxImportPasses,
        boolean reimport,
        boolean allowRemoteDatabase
) {

    public ReplayProperties {
        manifest = manifest == null || manifest.isBlank() ? "../tools/replay/manifests/2026.json" : manifest.trim();
        leagues = leagues == null ? List.of() : List.copyOf(leagues);
        maxImportPasses = maxImportPasses == null || maxImportPasses < 1 ? 1000 : maxImportPasses;
    }

    public Path manifestPath() {
        return Path.of(manifest);
    }
}

package si.um.feri.dotaops.backend.storage.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.common.audit.AuditContext;

/** Runs {@link StorageCleanupService} on a schedule (41, #180). Safe in several instances: deleting is idempotent. */
@Component
@ConditionalOnProperty(prefix = "dotaops.storage.cleanup", name = "enabled", havingValue = "true",
        matchIfMissing = true)
public class StorageCleanupJob {

    private final StorageCleanupService cleanupService;

    public StorageCleanupJob(StorageCleanupService cleanupService) {
        this.cleanupService = cleanupService;
    }

    @Scheduled(
            fixedDelayString = "${dotaops.storage.cleanup.interval:1h}",
            initialDelayString = "${dotaops.storage.cleanup.initial-delay:10m}")
    public void run() {
        AuditContext.runAsSystemTask("storage-cleanup", cleanupService::cleanUp);
    }
}

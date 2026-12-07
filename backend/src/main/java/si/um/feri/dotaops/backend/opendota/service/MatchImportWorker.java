package si.um.feri.dotaops.backend.opendota.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.common.audit.AuditContext;
import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;

/**
 * Background poller for queued imports (#159). Safe to run in several backend instances at once: claims use
 * {@code FOR UPDATE SKIP LOCKED} and expire, see {@link si.um.feri.dotaops.backend.opendota.repository.MatchImportRepository#claimNext}.
 */
@Component
@ConditionalOnProperty(prefix = "dotaops.imports.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
public class MatchImportWorker {

    private final MatchImportProcessor processor;
    private final MatchImportWorkerProperties properties;

    public MatchImportWorker(MatchImportProcessor processor, MatchImportWorkerProperties properties) {
        this.processor = processor;
        this.properties = properties;
    }

    @Scheduled(
            fixedDelayString = "${dotaops.imports.worker.poll-interval:5s}",
            initialDelayString = "${dotaops.imports.worker.poll-interval:5s}")
    public void poll() {
        AuditContext.runAsSystem("match-import-worker", () -> processor.processDueImports(properties.batchSize()));
    }
}

package si.um.feri.dotaops.backend.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import si.um.feri.dotaops.backend.config.properties.MatchImportWorkerProperties;
import si.um.feri.dotaops.backend.config.properties.MatchParseProperties;
import si.um.feri.dotaops.backend.config.properties.MatchPayloadProperties;
import si.um.feri.dotaops.backend.config.properties.OpenDotaProperties;
import si.um.feri.dotaops.backend.config.properties.ReplayProperties;

@Configuration
@EnableConfigurationProperties({
        OpenDotaProperties.class,
        MatchImportWorkerProperties.class,
        MatchPayloadProperties.class,
        MatchParseProperties.class,
        ReplayProperties.class
})
public class OpenDotaConfig {

    /**
     * Scheduling is only switched on for the import worker, so tests and the replay command
     * ({@code dotaops.imports.worker.enabled=false}) run without a background poller.
     */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(prefix = "dotaops.imports.worker", name = "enabled", havingValue = "true", matchIfMissing = true)
    static class MatchImportWorkerScheduling {
    }
}

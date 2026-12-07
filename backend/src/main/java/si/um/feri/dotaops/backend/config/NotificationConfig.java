package si.um.feri.dotaops.backend.config;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import si.um.feri.dotaops.backend.config.properties.NotificationWorkerProperties;

@Configuration
@EnableConfigurationProperties(NotificationWorkerProperties.class)
public class NotificationConfig {

    /** Scheduling for the outbox worker; off when {@code dotaops.notifications.worker.enabled=false}. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(prefix = "dotaops.notifications.worker", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    static class NotificationWorkerScheduling {
    }
}

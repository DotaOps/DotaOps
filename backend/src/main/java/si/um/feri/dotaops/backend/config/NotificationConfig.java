package si.um.feri.dotaops.backend.config;

import java.net.http.HttpClient;
import java.time.Duration;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.client.JdkClientHttpRequestFactory;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.properties.NotificationChannelProperties;
import si.um.feri.dotaops.backend.config.properties.NotificationWorkerProperties;

@Configuration
@EnableConfigurationProperties({NotificationWorkerProperties.class, NotificationChannelProperties.class})
public class NotificationConfig {

    @Bean
    @Qualifier("emailRestClientBuilder")
    RestClient.Builder emailRestClientBuilder(
            NotificationChannelProperties properties,
            ObjectProvider<ObservationRegistry> observationRegistry
    ) {
        // Timed as http.client.requests (#184).
        return restClientBuilder(properties.email().connectTimeout(), properties.email().readTimeout())
                .observationRegistry(observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP));
    }

    @Bean
    @Qualifier("discordRestClientBuilder")
    RestClient.Builder discordRestClientBuilder(
            NotificationChannelProperties properties,
            ObjectProvider<ObservationRegistry> observationRegistry
    ) {
        return restClientBuilder(properties.discord().connectTimeout(), properties.discord().readTimeout())
                .observationRegistry(observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP));
    }

    /**
     * The JDK client, not {@code HttpURLConnection}: the latter turns a 401 answer to a request with a body into an
     * I/O error, and a rejected key must stay readable as a 401.
     */
    public static RestClient.Builder restClientBuilder(Duration connectTimeout, Duration readTimeout) {
        JdkClientHttpRequestFactory requestFactory = new JdkClientHttpRequestFactory(HttpClient.newBuilder()
                .version(HttpClient.Version.HTTP_1_1)
                .connectTimeout(connectTimeout)
                .build());
        requestFactory.setReadTimeout(readTimeout);
        return RestClient.builder().requestFactory(requestFactory);
    }

    /** Scheduling for the outbox worker; off when {@code dotaops.notifications.worker.enabled=false}. */
    @Configuration
    @EnableScheduling
    @ConditionalOnProperty(prefix = "dotaops.notifications.worker", name = "enabled", havingValue = "true",
            matchIfMissing = true)
    static class NotificationWorkerScheduling {
    }
}

package si.um.feri.dotaops.backend.config;

import io.micrometer.observation.ObservationRegistry;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Primary;
import org.springframework.http.client.SimpleClientHttpRequestFactory;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.properties.IntegrationHttpProperties;

@Configuration
@EnableConfigurationProperties(IntegrationHttpProperties.class)
public class SteamHttpClientConfig {

    @Bean
    @Primary
    RestClient.Builder restClientBuilder() {
        return RestClient.builder();
    }

    @Bean
    @Qualifier("steamRestClientBuilder")
    RestClient.Builder steamRestClientBuilder(
            IntegrationHttpProperties properties,
            ObjectProvider<ObservationRegistry> observationRegistry
    ) {
        return RestClient.builder()
                .requestFactory(requestFactory(properties.steam()))
                .observationRegistry(observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP));
    }

    @Bean
    @Qualifier("openDotaRestClientBuilder")
    RestClient.Builder openDotaRestClientBuilder(
            IntegrationHttpProperties properties,
            ObjectProvider<ObservationRegistry> observationRegistry
    ) {
        // Every OpenDota call is timed as http.client.requests{client_name="api.opendota.com"} (#184).
        return RestClient.builder()
                .requestFactory(requestFactory(properties.opendota()))
                .observationRegistry(observationRegistry.getIfAvailable(() -> ObservationRegistry.NOOP));
    }

    static SimpleClientHttpRequestFactory requestFactory(IntegrationHttpProperties.Client properties) {
        SimpleClientHttpRequestFactory requestFactory = new SimpleClientHttpRequestFactory();
        requestFactory.setConnectTimeout(properties.connectTimeout());
        requestFactory.setReadTimeout(properties.readTimeout());
        return requestFactory;
    }
}

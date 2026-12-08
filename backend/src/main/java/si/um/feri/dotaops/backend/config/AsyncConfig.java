package si.um.feri.dotaops.backend.config;

import java.util.concurrent.Executor;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import si.um.feri.dotaops.backend.common.observability.LogContextTaskDecorator;

@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "profileBootstrapTaskExecutor")
    Executor profileBootstrapTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("profile-bootstrap-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(4);
        executor.setQueueCapacity(100);
        executor.setTaskDecorator(new LogContextTaskDecorator());
        executor.initialize();
        return executor;
    }

    @Bean(name = "analyticsRefreshTaskExecutor")
    Executor analyticsRefreshTaskExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setThreadNamePrefix("analytics-refresh-");
        executor.setCorePoolSize(1);
        executor.setMaxPoolSize(2);
        executor.setQueueCapacity(20);
        executor.setTaskDecorator(new LogContextTaskDecorator());
        executor.initialize();
        return executor;
    }
}

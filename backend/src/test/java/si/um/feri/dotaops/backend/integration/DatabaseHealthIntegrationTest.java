package si.um.feri.dotaops.backend.integration;

import java.sql.Connection;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariDataSource;
import io.micrometer.core.instrument.MeterRegistry;
import org.junit.jupiter.api.MethodOrderer;
import org.junit.jupiter.api.Order;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestMethodOrder;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.ContextConfiguration;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import si.um.feri.dotaops.backend.BackendApplication;
import si.um.feri.dotaops.backend.auth.service.SupabaseJwtTestSupport;
import si.um.feri.dotaops.backend.config.MainObservabilitySettings;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.fail;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * The database side of 46. Uvedi observability, health, metrics in SLO (#184): a saturated connection pool shows in
 * the metric the saturation alert reads, and a database the backend cannot reach takes readiness down while liveness
 * stays up, so the platform stops routing traffic instead of restarting a healthy process. The last test closes the
 * pool, so the class has a context of its own that is thrown away afterwards.
 */
@SpringBootTest(classes = BackendApplication.class)
@AutoConfigureMockMvc
@ActiveProfiles("integration")
@ContextConfiguration(initializers = MainObservabilitySettings.class)
@EnabledIfEnvironmentVariable(named = "SUPABASE_DB_URL", matches = ".+")
@TestPropertySource(properties = {
        "dotaops.observability.metrics-scrape-token=database-health-scrape-token-0123",
        "dotaops.supabase.auth.jwt-secret=" + SupabaseJwtTestSupport.SECRET,
        "dotaops.supabase.auth.issuer=" + SupabaseJwtTestSupport.ISSUER,
        "dotaops.supabase.auth.audience=" + SupabaseJwtTestSupport.AUDIENCE
})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestMethodOrder(MethodOrderer.OrderAnnotation.class)
class DatabaseHealthIntegrationTest {

    private static final Duration WAIT = Duration.ofSeconds(10);

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private DataSource dataSource;

    @Autowired
    private MeterRegistry meterRegistry;

    @Test
    @Order(1)
    void aSaturatedPoolShowsWaitingRequestsInThePendingMetric() throws Exception {
        HikariDataSource pool = dataSource.unwrap(HikariDataSource.class);
        int size = pool.getMaximumPoolSize();
        List<Connection> held = new ArrayList<>();
        ExecutorService waiter = Executors.newSingleThreadExecutor();
        try {
            for (int i = 0; i < size; i++) {
                held.add(pool.getConnection());
            }
            Future<Boolean> waiting = waiter.submit(() -> {
                try (Connection connection = pool.getConnection()) {
                    return connection.isValid(5);
                }
            });
            awaitThreadsWaitingForAConnection(pool, 1);

            // Hikari refreshes the statistics behind its gauges at most once a second.
            awaitGauge("hikaricp.connections.pending", 1.0);
            awaitGauge("hikaricp.connections.active", size);
            assertThat(meterRegistry.get("hikaricp.connections.max").gauge().value()).isEqualTo(size);

            closeAll(held);
            assertThat(waiting.get(WAIT.toSeconds(), TimeUnit.SECONDS)).isTrue();
            awaitGauge("hikaricp.connections.pending", 0.0);
        } finally {
            closeAll(held);
            waiter.shutdownNow();
        }
    }

    @Test
    @Order(2)
    void anUnreachableDatabaseTakesReadinessDownButNotLiveness() throws Exception {
        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));

        dataSource.unwrap(HikariDataSource.class).close();

        mockMvc.perform(get("/actuator/health/readiness"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("DOWN"));
        mockMvc.perform(get("/api/health"))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.status").value("unavailable"));
        mockMvc.perform(get("/actuator/health/liveness"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("UP"));
    }

    private static void awaitThreadsWaitingForAConnection(HikariDataSource pool, int expected) {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (pool.getHikariPoolMXBean().getThreadsAwaitingConnection() < expected) {
            if (System.nanoTime() > deadline) {
                fail("No request started waiting for a connection within " + WAIT + ".");
            }
            Thread.onSpinWait();
        }
    }

    private void awaitGauge(String name, double expected) {
        long deadline = System.nanoTime() + WAIT.toNanos();
        while (meterRegistry.get(name).gauge().value() != expected) {
            if (System.nanoTime() > deadline) {
                fail(name + " did not reach " + expected + " within " + WAIT + "; it is "
                        + meterRegistry.get(name).gauge().value() + ".");
            }
            Thread.onSpinWait();
        }
    }

    private static void closeAll(List<Connection> connections) throws SQLException {
        for (Connection connection : connections) {
            connection.close();
        }
        connections.clear();
    }
}

package si.um.feri.dotaops.backend.common.observability;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;

import si.um.feri.dotaops.backend.common.audit.AuditContext;

import static org.assertj.core.api.Assertions.assertThat;

class LogContextTaskDecoratorTest {

    private final LogContextTaskDecorator decorator = new LogContextTaskDecorator();

    @AfterEach
    void clearMdc() {
        MDC.clear();
    }

    @Test
    void theTaskSeesTheContextOfTheThreadThatHandedItOff() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> MDC.put("leftover", "from-an-earlier-task")).get(5, TimeUnit.SECONDS);

            MDC.put(AuditContext.CORRELATION_ID, "request-1234");
            AtomicReference<String> seenId = new AtomicReference<>();
            AtomicReference<String> seenLeftover = new AtomicReference<>();
            Runnable task = decorator.decorate(() -> {
                seenId.set(MDC.get(AuditContext.CORRELATION_ID));
                seenLeftover.set(MDC.get("leftover"));
            });
            MDC.remove(AuditContext.CORRELATION_ID);
            executor.submit(task).get(5, TimeUnit.SECONDS);

            assertThat(seenId.get()).isEqualTo("request-1234");
            assertThat(seenLeftover.get()).isNull();
            assertThat(executor.submit(() -> MDC.get("leftover")).get(5, TimeUnit.SECONDS))
                    .as("the worker thread gets its own context back")
                    .isEqualTo("from-an-earlier-task");
            assertThat(executor.submit(() -> MDC.get(AuditContext.CORRELATION_ID)).get(5, TimeUnit.SECONDS))
                    .isNull();
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void aTaskHandedOffWithoutContextRunsWithout() throws Exception {
        ExecutorService executor = Executors.newSingleThreadExecutor();
        try {
            executor.submit(() -> MDC.put(AuditContext.CORRELATION_ID, "stale-request-id")).get(5, TimeUnit.SECONDS);
            AtomicReference<String> seen = new AtomicReference<>("unset");
            executor.submit(decorator.decorate(() -> seen.set(MDC.get(AuditContext.CORRELATION_ID))))
                    .get(5, TimeUnit.SECONDS);

            assertThat(seen.get()).isNull();
        } finally {
            executor.shutdownNow();
        }
    }
}

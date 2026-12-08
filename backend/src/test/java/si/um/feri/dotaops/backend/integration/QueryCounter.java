package si.um.feri.dotaops.backend.integration;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;
import java.util.function.Supplier;

import javax.sql.DataSource;

import net.ttddyy.dsproxy.ExecutionInfo;
import net.ttddyy.dsproxy.QueryInfo;
import net.ttddyy.dsproxy.listener.QueryExecutionListener;
import net.ttddyy.dsproxy.proxy.ParameterSetOperation;
import net.ttddyy.dsproxy.support.ProxyDataSourceBuilder;

import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;

/**
 * Counts the SQL statements the current thread runs (#168), with datasource-proxy around the application's
 * DataSource. MockMvc runs a request on the test's thread, so {@link #measure} counts exactly the statements of that
 * request. A batch counts as one statement per query in it. Import {@link Config} into a test to switch it on; nothing
 * outside tests is wrapped.
 */
final class QueryCounter implements QueryExecutionListener {

    private static final ThreadLocal<Recording> CURRENT = new ThreadLocal<>();

    /** One statement as the driver ran it, with the parameters of its first execution (positional, from 1). */
    record Executed(String sql, List<Object> parameters) {
    }

    /** What one measured call ran: the statements in order and the time spent in the database. */
    record Recording(List<Executed> executed, long[] databaseNanos) {

        Recording() {
            this(new ArrayList<>(), new long[1]);
        }

        List<String> statements() {
            return executed.stream().map(Executed::sql).toList();
        }

        long databaseMillis() {
            return databaseNanos[0] / 1_000_000L;
        }
    }

    record Measured<T>(T result, Recording recording, long elapsedMillis) {
    }

    /** Runs the call and returns what it ran. Calls do not nest: an inner measurement would hide the outer one. */
    static <T> Measured<T> measure(Supplier<T> call) {
        if (CURRENT.get() != null) {
            throw new IllegalStateException("A query measurement is already running on this thread.");
        }
        Recording recording = new Recording();
        CURRENT.set(recording);
        long started = System.nanoTime();
        try {
            T result = call.get();
            return new Measured<>(result, recording, (System.nanoTime() - started) / 1_000_000L);
        } finally {
            CURRENT.remove();
        }
    }

    @Override
    public void beforeQuery(ExecutionInfo execution, List<QueryInfo> queries) {
    }

    @Override
    public void afterQuery(ExecutionInfo execution, List<QueryInfo> queries) {
        Recording recording = CURRENT.get();
        if (recording == null) {
            return;
        }
        for (QueryInfo query : queries) {
            recording.executed().add(new Executed(query.getQuery(), parameters(query)));
        }
        recording.databaseNanos()[0] += execution.getElapsedTime() * 1_000_000L;
    }

    private static List<Object> parameters(QueryInfo query) {
        if (query.getParametersList().isEmpty()) {
            return List.of();
        }
        Map<Integer, Object> byIndex = new TreeMap<>();
        for (ParameterSetOperation operation : query.getParametersList().get(0)) {
            Object[] args = operation.getArgs();
            if (args.length > 0 && args[0] instanceof Integer index) {
                byIndex.put(index, ParameterSetOperation.isSetNullParameterOperation(operation) || args.length < 2
                        ? null
                        : args[1]);
            }
        }
        return new ArrayList<>(byIndex.values());
    }

    @TestConfiguration(proxyBeanMethods = false)
    static class Config {

        @Bean
        static BeanPostProcessor queryCountingDataSource() {
            QueryCounter listener = new QueryCounter();
            return new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    if (bean instanceof DataSource dataSource && !(bean instanceof net.ttddyy.dsproxy.support.ProxyDataSource)) {
                        return ProxyDataSourceBuilder.create(dataSource)
                                .name("query-budget")
                                .listener(listener)
                                .build();
                    }
                    return bean;
                }
            };
        }
    }
}

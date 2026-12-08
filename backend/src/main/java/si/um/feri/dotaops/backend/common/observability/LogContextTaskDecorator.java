package si.um.feri.dotaops.backend.common.observability;

import java.util.Map;

import org.slf4j.MDC;
import org.springframework.core.task.TaskDecorator;

/**
 * Copies the log context of the thread that hands off {@code @Async} work, so the task logs under the request id that
 * started it (#184). The worker thread gets its previous context back afterwards.
 */
public class LogContextTaskDecorator implements TaskDecorator {

    @Override
    public Runnable decorate(Runnable task) {
        Map<String, String> handedOff = MDC.getCopyOfContextMap();
        return () -> {
            Map<String, String> previous = MDC.getCopyOfContextMap();
            replaceWith(handedOff);
            try {
                task.run();
            } finally {
                replaceWith(previous);
            }
        };
    }

    private static void replaceWith(Map<String, String> context) {
        if (context == null) {
            MDC.clear();
        } else {
            MDC.setContextMap(context);
        }
    }
}

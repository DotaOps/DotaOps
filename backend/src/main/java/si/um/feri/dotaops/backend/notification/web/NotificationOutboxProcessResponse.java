package si.um.feri.dotaops.backend.notification.web;

/**
 * @param processedCount rows the run claimed
 * @param deliveredCount rows delivered
 * @param failedCount    rows whose delivery failed (queued again for a retry, or ended in 'failed')
 * @param deferredCount  rows put back in the queue untouched, because the run's claim was about to expire
 */
public record NotificationOutboxProcessResponse(
        int processedCount,
        int deliveredCount,
        int failedCount,
        int deferredCount
) {

    public NotificationOutboxProcessResponse(int processedCount, int deliveredCount, int failedCount) {
        this(processedCount, deliveredCount, failedCount, 0);
    }
}

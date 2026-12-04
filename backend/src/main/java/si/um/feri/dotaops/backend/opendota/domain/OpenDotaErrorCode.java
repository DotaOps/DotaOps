package si.um.feri.dotaops.backend.opendota.domain;

public enum OpenDotaErrorCode {
    MATCH_NOT_FOUND,
    RATE_LIMITED,
    PROVIDER_UNAVAILABLE,
    PROVIDER_TIMEOUT,
    INVALID_PROVIDER_RESPONSE,
    /** Neither OpenDota team ids nor registration rosters decide the sides of a linked game. */
    SIDE_RESOLUTION_FAILED,
    /** The payload's teams contradict the linked match or the organizer's explicit side pick. */
    SIDE_CONFLICT,
    /** Claims kept expiring (for example a crashing worker) until the attempt cap was reached. */
    PROCESSING_ABANDONED;

    /** Provider failures that may succeed on a later attempt, so the worker retries them with backoff. */
    public boolean retryable() {
        return this == RATE_LIMITED || this == PROVIDER_UNAVAILABLE || this == PROVIDER_TIMEOUT;
    }
}

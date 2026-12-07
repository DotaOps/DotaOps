package si.um.feri.dotaops.backend.opendota.service;

import java.time.Duration;

import si.um.feri.dotaops.backend.opendota.domain.OpenDotaErrorCode;

public class OpenDotaClientException extends RuntimeException {

    private final OpenDotaErrorCode errorCode;
    private final Duration retryAfter;

    public OpenDotaClientException(OpenDotaErrorCode errorCode, String message) {
        this(errorCode, message, null);
    }

    public OpenDotaClientException(OpenDotaErrorCode errorCode, String message, Throwable cause) {
        this(errorCode, message, cause, Duration.ZERO);
    }

    public OpenDotaClientException(OpenDotaErrorCode errorCode, String message, Throwable cause, Duration retryAfter) {
        super(message, cause);
        this.errorCode = errorCode;
        this.retryAfter = retryAfter;
    }

    public OpenDotaErrorCode errorCode() {
        return errorCode;
    }

    public Duration retryAfter() {
        return retryAfter;
    }
}

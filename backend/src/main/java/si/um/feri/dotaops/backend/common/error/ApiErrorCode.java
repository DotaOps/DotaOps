package si.um.feri.dotaops.backend.common.error;

public enum ApiErrorCode {
    BAD_REQUEST,
    VALIDATION_FAILED,
    UNAUTHORIZED,
    FORBIDDEN,
    RATE_LIMITED,
    CONFLICT,
    ACTIVE_TEAM_CONFLICT,
    STALE_STATE,
    RESOURCE_NOT_FOUND,
    PROVIDER_UNAVAILABLE,
    INTERNAL_ERROR
}

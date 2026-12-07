package si.um.feri.dotaops.backend.common.error;

import org.springframework.http.HttpStatus;

/**
 * The request was made from a state that has since changed, for example a registration another organizer reviewed
 * first (#150). It answers 409 with {@link ApiErrorCode#STALE_STATE} and changes nothing; the client reloads and
 * decides again.
 */
public class StaleStateException extends ApiException {

    public StaleStateException(String message) {
        super(HttpStatus.CONFLICT, ApiErrorCode.STALE_STATE, message);
    }
}

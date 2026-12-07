package si.um.feri.dotaops.backend.common.error;

import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.http.HttpStatus;

/**
 * A profile can be an active member of only one team (#153). Every path that would add a second active membership
 * answers 409 with {@link ApiErrorCode#ACTIVE_TEAM_CONFLICT}, whether a service check or the database index caught it.
 */
public class ActiveTeamConflictException extends ApiException {

    public static final String INDEX_NAME = "team_members_one_active_team_per_profile_idx";

    public ActiveTeamConflictException() {
        super(HttpStatus.CONFLICT, ApiErrorCode.ACTIVE_TEAM_CONFLICT, "Profile already belongs to another active team.");
    }

    public static boolean isCausedBy(DataIntegrityViolationException exception) {
        String message = exception.getMostSpecificCause().getMessage();
        return message != null && message.contains(INDEX_NAME);
    }
}

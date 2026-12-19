package si.um.feri.dotaops.backend.tournament.domain;

import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.Set;

/**
 * The organizer's match actions and the statuses each is allowed from (#151). This table is the one place that
 * decides; {@code docs/reference/match-lifecycle.md} shows the same table.
 *
 * <pre>
 *                scheduled  ready  live  finished  cancelled
 * schedule           x        x
 * change format      x        x     x  (before a score or import)
 * start              x        x
 * cancel             x        x     x
 * restore                                            x
 * finish             x        x     x
 * submit result      x        x     x       x  (a correction)
 * </pre>
 *
 * Start also needs both teams and a scheduled time that has passed, and finish a valid stored result; those checks
 * stay in {@code MatchManagementService}. No action is allowed once the tournament is finished or archived.
 */
public enum MatchAction {
    SCHEDULE,
    CHANGE_FORMAT,
    START,
    CANCEL,
    RESTORE,
    FINISH,
    SUBMIT_RESULT;

    private static final Map<MatchStatus, Set<MatchAction>> ALLOWED = new EnumMap<>(MatchStatus.class);

    static {
        ALLOWED.put(MatchStatus.SCHEDULED, EnumSet.complementOf(EnumSet.of(RESTORE)));
        ALLOWED.put(MatchStatus.READY, EnumSet.complementOf(EnumSet.of(RESTORE)));
        ALLOWED.put(MatchStatus.LIVE, EnumSet.of(CHANGE_FORMAT, CANCEL, FINISH, SUBMIT_RESULT));
        ALLOWED.put(MatchStatus.FINISHED, EnumSet.of(SUBMIT_RESULT));
        ALLOWED.put(MatchStatus.CANCELLED, EnumSet.of(RESTORE));
    }

    public boolean isAllowedFrom(MatchStatus status) {
        return ALLOWED.getOrDefault(status, Set.of()).contains(this);
    }

    /** Why this action is refused from the given status; only meaningful when {@link #isAllowedFrom} is false. */
    public String refusalFrom(MatchStatus status) {
        return switch (this) {
            case RESTORE -> "Only cancelled matches can be restored.";
            case CHANGE_FORMAT -> "Finished or cancelled matches cannot change format.";
            case SCHEDULE -> switch (status) {
                case FINISHED -> "Finished matches cannot be rescheduled.";
                case CANCELLED -> "Cancelled matches cannot be rescheduled.";
                default -> "Live matches cannot be rescheduled.";
            };
            case START -> switch (status) {
                case FINISHED -> "Finished matches cannot be started.";
                case CANCELLED -> "Cancelled matches cannot be started.";
                default -> "Match is already live.";
            };
            case CANCEL -> status == MatchStatus.CANCELLED
                    ? "Match is already cancelled."
                    : "Finished matches cannot be cancelled.";
            case FINISH -> status == MatchStatus.CANCELLED
                    ? "Cancelled matches cannot be finished."
                    : "Match is already finished.";
            case SUBMIT_RESULT -> "Cancelled matches cannot receive results.";
        };
    }
}

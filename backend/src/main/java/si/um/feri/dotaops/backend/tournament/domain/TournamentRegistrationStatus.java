package si.um.feri.dotaops.backend.tournament.domain;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonCreator;
import com.fasterxml.jackson.annotation.JsonValue;

public enum TournamentRegistrationStatus {
    PENDING("pending"),
    APPROVED("approved"),
    REJECTED("rejected"),
    WAITLISTED("waitlisted");

    private final String databaseValue;

    TournamentRegistrationStatus(String databaseValue) {
        this.databaseValue = databaseValue;
    }

    /**
     * The moves an organizer's review may make (#150). A review decides a registration: it can approve, reject or
     * waitlist it from any status, and change an earlier decision, but nothing goes back to pending. Staying in the
     * same status is not a move; the service answers it unchanged. Reviews are further limited to tournaments whose
     * status accepts registration changes ({@code TournamentStatus.acceptsRegistrationChanges}) and to
     * registrations that have not checked in.
     */
    public boolean canBeReviewedTo(TournamentRegistrationStatus target) {
        return target != PENDING && target != this;
    }

    @JsonValue
    public String databaseValue() {
        return databaseValue;
    }

    @JsonCreator
    public static TournamentRegistrationStatus fromDatabaseValue(String value) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException("Tournament registration status is required.");
        }

        String normalized = value.trim().toLowerCase(Locale.ROOT);
        for (TournamentRegistrationStatus status : values()) {
            if (status.databaseValue.equals(normalized)) {
                return status;
            }
        }

        throw new IllegalArgumentException("Unknown tournament registration status: " + value);
    }
}

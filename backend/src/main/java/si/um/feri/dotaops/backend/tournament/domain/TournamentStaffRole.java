package si.um.feri.dotaops.backend.tournament.domain;

import java.util.Locale;

import com.fasterxml.jackson.annotation.JsonValue;
import com.fasterxml.jackson.annotation.JsonCreator;

public enum TournamentStaffRole {
    OWNER,
    ORGANIZER,
    REFEREE,
    ANALYST;

    @JsonValue
    public String databaseValue() {
        return name().toLowerCase(Locale.ROOT);
    }

    @JsonCreator
    public static TournamentStaffRole fromDatabaseValue(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}

package si.um.feri.dotaops.backend.opendota.domain;

import java.util.Objects;
import java.util.UUID;

/** The local teams that played Radiant and Dire in a linked game, and how that was decided. */
public record ResolvedSides(
        UUID radiantTeamId,
        UUID direTeamId,
        SideSource source
) {

    public ResolvedSides {
        Objects.requireNonNull(radiantTeamId, "radiantTeamId");
        Objects.requireNonNull(direTeamId, "direTeamId");
        Objects.requireNonNull(source, "source");
        if (radiantTeamId.equals(direTeamId)) {
            throw new IllegalArgumentException("Radiant and Dire must be different teams.");
        }
    }

    public enum SideSource {
        OPENDOTA_TEAM("opendota_team"),
        ROSTER("roster"),
        ORGANIZER("organizer");

        private final String databaseValue;

        SideSource(String databaseValue) {
            this.databaseValue = databaseValue;
        }

        public String databaseValue() {
            return databaseValue;
        }

        public static SideSource fromDatabaseValue(String value) {
            for (SideSource source : values()) {
                if (source.databaseValue.equals(value)) {
                    return source;
                }
            }

            throw new IllegalArgumentException("Unknown side source: " + value);
        }
    }
}

package si.um.feri.dotaops.backend.tournament.domain;

import java.util.List;
import java.util.UUID;

/**
 * A tournament group.
 *
 * @param stageName the stage the group belongs to, from {@code settings.stage}; null for a group without one
 * @param format    how the group is played, from {@code settings.format}: {@code round_robin}, {@code gsl} or
 *                  {@code swiss} or {@code knockout}. Unspecified groups default to round robin.
 */
public record PublicTournamentGroup(
        UUID id,
        UUID tournamentId,
        String name,
        int sortOrder,
        String stageName,
        String format,
        List<PublicTournamentTeam> teams
) {

    /** The formats a group can name; any other value is ignored. */
    public static final List<String> FORMATS = List.of("round_robin", "gsl", "swiss", "knockout");

    /** The format when it is one of {@link #FORMATS}, otherwise null (a group's settings are free-form JSON). */
    public static String knownFormat(String format) {
        return format != null && FORMATS.contains(format) ? format : null;
    }
}

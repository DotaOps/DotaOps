package si.um.feri.dotaops.backend.tournament.domain;

import java.util.regex.Pattern;

/**
 * How a team appears publicly (38. Javne strani): a disbanded team ({@code teams.disbanded_at} set) keeps its name in
 * the results it took part in, but it has no public page, so every public query reads its slug through
 * {@link #slug(String)} and a page lookup requires {@link #activeCondition(String)}.
 */
public final class PublicTeamVisibility {

    private static final Pattern SQL_ALIAS = Pattern.compile("[a-z_][a-z0-9_]*");

    private PublicTeamVisibility() {
    }

    /** The team's slug, or null for a disbanded team; {@code alias} is the joined {@code public.teams} row. */
    public static String slug(String alias) {
        checked(alias);
        return "(case when " + alias + ".disbanded_at is null then " + alias + ".slug end)";
    }

    /** A parenthesized condition that the team joined under {@code alias} is not disbanded. */
    public static String activeCondition(String alias) {
        checked(alias);
        return "(" + alias + ".disbanded_at is null)";
    }

    private static void checked(String alias) {
        if (alias == null || !SQL_ALIAS.matcher(alias).matches()) {
            throw new IllegalArgumentException("Not a SQL table alias: " + alias);
        }
    }
}

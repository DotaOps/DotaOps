package si.um.feri.dotaops.backend.tournament.domain;

import java.util.Arrays;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * When a tournament, and everything under it, may be shown publicly (security model section 12, rules 3-6; analytics
 * contract section 16.3): the tournament is flagged public and its status is one that
 * {@link TournamentStatus#isPublicVisible()} allows (registration, published, live or finished). A match, game, player
 * row or analytics value is never more public than its tournament, so public analytics queries join the tournament and
 * apply {@link #sqlCondition(String)}.
 */
public final class PublicTournamentVisibility {

    private static final Pattern SQL_ALIAS = Pattern.compile("[a-z_][a-z0-9_]*");

    private static final String PUBLIC_STATUSES = Arrays.stream(TournamentStatus.values())
            .filter(TournamentStatus::isPublicVisible)
            .map(status -> "'" + status.databaseValue() + "'")
            .collect(Collectors.joining(", "));

    private PublicTournamentVisibility() {
    }

    /** A parenthesized SQL condition on the {@code public.tournaments} row joined under {@code alias}. */
    public static String sqlCondition(String alias) {
        if (alias == null || !SQL_ALIAS.matcher(alias).matches()) {
            throw new IllegalArgumentException("Not a SQL table alias: " + alias);
        }

        return "(" + alias + ".is_public = true and " + alias + ".status in (" + PUBLIC_STATUSES + "))";
    }
}

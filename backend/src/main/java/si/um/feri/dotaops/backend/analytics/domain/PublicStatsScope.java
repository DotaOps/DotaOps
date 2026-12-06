package si.um.feri.dotaops.backend.analytics.domain;

/**
 * The games a public stats table covers: games in scope after the tournament, time, patch and team filters, and those
 * of them with a recorded draft (the denominator of ban and contest rates).
 */
public record PublicStatsScope(int games, int gamesWithDraft) {
}

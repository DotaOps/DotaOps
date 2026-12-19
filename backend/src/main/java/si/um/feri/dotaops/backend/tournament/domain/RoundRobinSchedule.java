package si.um.feri.dotaops.backend.tournament.domain;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;

/** A completed schedule contains exactly one finished series per unordered pair. */
public final class RoundRobinSchedule {
    private RoundRobinSchedule() {}

    public static boolean complete(List<TournamentMatch> matches, Set<UUID> teams) {
        if (teams.size() < 2 || matches.size() != teams.size() * (teams.size() - 1) / 2) {
            return false;
        }
        Set<Set<UUID>> played = new HashSet<>();
        for (var match : matches) {
            UUID a = match.teamAId();
            UUID b = match.teamBId();
            if (match.status() != MatchStatus.FINISHED || a == null || b == null || a.equals(b)
                    || !teams.contains(a) || !teams.contains(b) || !played.add(Set.of(a, b))) {
                return false;
            }
        }
        return true;
    }
}

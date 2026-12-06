package si.um.feri.dotaops.backend.opendota.domain;

import java.util.List;

public record NormalizedMatchImport(
        MatchGameImport matchGame,
        List<MatchPlayerImport> players,
        AdvancedMatchData advanced
) {

    public NormalizedMatchImport {
        players = players == null ? List.of() : List.copyOf(players);
        advanced = advanced == null ? AdvancedMatchData.none() : advanced;
    }

    public NormalizedMatchImport(MatchGameImport matchGame, List<MatchPlayerImport> players) {
        this(matchGame, players, AdvancedMatchData.none());
    }
}

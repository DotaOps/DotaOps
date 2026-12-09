package si.um.feri.dotaops.backend.analytics.domain;

import java.time.OffsetDateTime;
import java.util.List;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PatchRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.SeriesRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TournamentRef;

/** One row of the public games list ({@code docs/reference/public-analytics-api.md} section 11). */
public record PublicGameSummary(
        String dotaMatchId,
        Integer gameNumber,
        OffsetDateTime startedAt,
        Integer durationSeconds,
        PatchRef patch,
        boolean parsed,
        TournamentRef tournament,
        SeriesRef series,
        Side radiant,
        Side dire,
        String winnerSide
) {

    /** A side's team (null when the game has none), its kill score and its player rows by slot. */
    public record Side(TeamRef team, Integer score, List<SidePlayer> players) {
    }

    public record SidePlayer(int slot, HeroRef hero, PlayerRef player) {
    }
}

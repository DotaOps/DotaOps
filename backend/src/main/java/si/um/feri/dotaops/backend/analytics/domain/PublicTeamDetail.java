package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;

/**
 * A public team page ({@code docs/reference/public-analytics-api.md} section 18), counted over the team's complete games: the
 * table row, the players as they played, the hero pool and what opponents picked and banned against the team.
 */
public record PublicTeamDetail(
        TeamRef team,
        PublicStatsScope scope,
        PublicTeamStats row,
        List<Player> players,
        List<Hero> heroes,
        List<Hero> opponentPicks,
        List<Ban> opponentBans,
        List<PublicTournamentEntry> tournaments
) {

    /** A player of the team's rows; {@code inLatestLineup} marks the lineup of the team's latest game in scope. */
    public record Player(
            PlayerRef player,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            Integer mostPlayedPosition,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt,
            boolean inLatestLineup
    ) {
    }

    /** A hero's games; for {@code opponentPicks} the games the other side played it, with the team's results. */
    public record Hero(HeroRef hero, int games, int wins, int losses, BigDecimal winRate) {
    }

    public record Ban(HeroRef hero, int bans) {
    }
}

package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;

/**
 * A public player page ({@code docs/reference/public-analytics-api.md} section 17): the public name, the player's own bio, the
 * table row, the teams as played, the hero pool and the positions. Nothing else of the profile is shown.
 */
public record PublicPlayerDetail(
        PlayerRef player,
        /* The profile's bio, trimmed; null when empty. */
        String bio,
        PublicStatsScope scope,
        PublicPlayerStats row,
        List<Team> teams,
        int noTeamGames,
        List<Hero> heroes,
        List<Position> positions,
        int unassignedGames,
        List<PublicTournamentEntry> tournaments
) {

    /** A team the player has rows for, with the times of the first and the latest of those games. */
    public record Team(
            TeamRef team,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt
    ) {
    }

    public record Hero(
            HeroRef hero,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm
    ) {
    }

    public record Position(int position, int games, int wins, int losses, BigDecimal winRate) {
    }
}

package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;

/**
 * A public hero page ({@code docs/reference/public-analytics-api.md} section 16): the hero, its table row, results by position,
 * the players with most games on it and the teams that picked or banned it most.
 */
public record PublicHeroDetail(
        Hero hero,
        PublicStatsScope scope,
        PublicHeroStats row,
        List<Position> positions,
        int unassignedGames,
        List<Player> players,
        List<Team> teams
) {

    /** {@code HeroRef} with the hero's attribute, attack type and roles. */
    public record Hero(
            UUID id,
            Integer dotaHeroId,
            String name,
            String slug,
            String iconUrl,
            String imageUrl,
            String primaryAttr,
            String attackType,
            List<String> roles
    ) {
    }

    public record Position(
            int position,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm
    ) {
    }

    /** A player's games on the hero; {@code team} is the team of most of them, null when none had a team. */
    public record Player(
            PlayerRef player,
            TeamRef team,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm
    ) {
    }

    /** A team's picks of the hero (with their results) and the bans of the hero made by its side. */
    public record Team(TeamRef team, int picks, int wins, int losses, BigDecimal winRate, int bans) {
    }
}

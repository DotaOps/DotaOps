package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TournamentRef;

/**
 * One public series ({@code matches} row) as a whole, for the series panel ({@code docs/reference/public-analytics-api.md}
 * section 21, 34. Implementiraj Match Analytics V1). Only the series' own games count, never a standalone game. A
 * value without data is null, never zero; advanced values come only from parsed games.
 */
public record PublicSeriesAnalytics(
        Series series,
        TournamentRef tournament,
        Coverage coverage,
        List<Game> games,
        List<Team> teams,
        List<Player> players
) {

    /** A game with player rows that the public stats count. */
    public static final String GAME_IMPORTED = "IMPORTED";
    /** The game's import is queued or running. */
    public static final String GAME_PENDING = "PENDING";
    /** The game's import failed. */
    public static final String GAME_FAILED = "FAILED";
    /** No import, or an import that brought no counted rows. */
    public static final String GAME_NOT_IMPORTED = "NOT_IMPORTED";

    /** The series as the tournament records it: status, best-of, both teams, the series score and the winner. */
    public record Series(
            UUID id,
            String status,
            String stageName,
            String roundName,
            Integer roundNumber,
            Integer seriesNumber,
            int bestOf,
            OffsetDateTime scheduledAt,
            OffsetDateTime startedAt,
            OffsetDateTime finishedAt,
            TeamRef teamA,
            TeamRef teamB,
            int scoreA,
            int scoreB,
            UUID winnerTeamId
    ) {
    }

    /**
     * How much of the series the numbers cover. {@code gamesPlayed} is the larger of the series score's game count and
     * the number of decided or imported games; the other counts split the listed games by {@link Game#state()}.
     */
    public record Coverage(
            int bestOf,
            int gamesPlayed,
            int gamesImported,
            int gamesParsed,
            int gamesPending,
            int gamesFailed,
            int gamesNotImported
    ) {
    }

    /**
     * One game of the series that is not cancelled. {@code dotaMatchId} is set only for an imported game (it has a
     * public page); {@code complete} is true when it has all ten player rows.
     */
    public record Game(
            Integer gameNumber,
            String state,
            String dotaMatchId,
            OffsetDateTime startedAt,
            Integer durationSeconds,
            boolean parsed,
            boolean complete,
            TeamRef radiantTeam,
            TeamRef direTeam,
            Integer radiantScore,
            Integer direScore,
            String winnerSide,
            UUID winnerTeamId,
            List<HeroRef> radiantHeroes,
            List<HeroRef> direHeroes
    ) {
    }

    /** A hero a team or player played in the series' imported games. */
    public record HeroGames(HeroRef hero, int games, int wins) {
    }

    /**
     * One team's totals over the imported games. {@code parsedGames} counts the games the advanced values come from;
     * with none they are null.
     */
    public record Team(
            TeamRef team,
            int games,
            int wins,
            int parsedGames,
            Integer kills,
            Integer deaths,
            Integer assists,
            BigDecimal avgGpm,
            BigDecimal avgXpm,
            Integer lastHits,
            Integer denies,
            Long heroDamage,
            Long towerDamage,
            Long healing,
            Integer observersPlaced,
            Integer sentriesPlaced,
            BigDecimal stunSeconds,
            Integer towerKills,
            Integer roshanKills,
            List<HeroGames> heroes
    ) {
    }

    /**
     * One player's totals and averages over the imported games. {@code player} is null for an unlinked player, whose
     * games are kept together but whose account id is never shown.
     */
    public record Player(
            PlayerRef player,
            UUID teamId,
            int games,
            int wins,
            int parsedGames,
            Integer kills,
            Integer deaths,
            Integer assists,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm,
            BigDecimal avgLastHits,
            BigDecimal avgNetWorth,
            Long heroDamage,
            Long towerDamage,
            Long healing,
            Integer observersPlaced,
            Integer sentriesPlaced,
            BigDecimal stunSeconds,
            BigDecimal avgTeamfightParticipation,
            List<HeroGames> heroes
    ) {
    }
}

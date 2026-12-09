package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;

/**
 * Tournament Analytics V1 ({@code docs/reference/public-analytics-api.md} section 22, 32. Implementiraj Tournament Analytics V1):
 * one public tournament as a whole, counted only over its own series and their games, never a standalone game. Series
 * and game results come from the tournament's records; durations, sides, kills and heroes from the imported games (the
 * sample), with {@link Coverage} saying how much of the tournament that is. A value without data is null, never zero.
 */
public record PublicTournamentAnalytics(
        Tournament tournament,
        Filters filters,
        Options options,
        SeriesCounts series,
        Coverage coverage,
        Overview overview,
        Sides sides,
        List<Team> teams,
        List<Hero> heroes,
        List<Stage> stages
) {

    @Schema(name = "TournamentAnalyticsTournament")
    public record Tournament(UUID id, String slug, String title, String status) {
    }

    /** The filters the numbers were counted with, as given; null when not set. */
    @Schema(name = "TournamentAnalyticsFilters")
    public record Filters(
            String stage,
            UUID groupId,
            UUID teamId,
            UUID heroId,
            OffsetDateTime from,
            OffsetDateTime to
    ) {
    }

    /** What the filters can take: every stage, group, team and picked hero of the tournament, whatever the filters. */
    @Schema(name = "TournamentAnalyticsOptions")
    public record Options(List<String> stages, List<Group> groups, List<TeamRef> teams, List<HeroRef> heroes) {
    }

    @Schema(name = "TournamentAnalyticsGroup")
    public record Group(UUID id, String name, String stage) {
    }

    /** The series in scope by status; {@code scheduled} also counts {@code ready}. */
    @Schema(name = "TournamentAnalyticsSeriesCounts")
    public record SeriesCounts(int total, int finished, int live, int scheduled, int cancelled) {
    }

    /**
     * How much of the played games the sample covers. {@code gamesPlayed} counts the games of the series in scope that
     * are not cancelled and were played (a winner, a Dota match id or counted rows); the rest split them by state, as
     * on the series panel. {@code partial} is true when some played games are not imported.
     */
    @Schema(name = "TournamentAnalyticsCoverage")
    public record Coverage(
            int gamesPlayed,
            int gamesImported,
            int gamesParsed,
            int gamesWithDraft,
            int gamesPending,
            int gamesFailed,
            int gamesNotImported,
            BigDecimal importedPercent,
            boolean partial
    ) {
    }

    /** Over the imported games in scope. */
    @Schema(name = "TournamentAnalyticsOverview")
    public record Overview(
            int games,
            Integer avgDurationSeconds,
            GameRef shortest,
            GameRef longest,
            Integer totalKills,
            BigDecimal avgKillsPerGame
    ) {
    }

    /** An imported game, for the shortest and longest game. */
    @Schema(name = "TournamentAnalyticsGameRef")
    public record GameRef(
            String dotaMatchId,
            UUID matchId,
            int durationSeconds,
            TeamRef radiantTeam,
            TeamRef direTeam,
            String winnerSide
    ) {
    }

    /** Wins by side over the imported games whose winner side is known. */
    @Schema(name = "TournamentAnalyticsSides")
    public record Sides(int games, int radiantWins, int direWins, BigDecimal radiantWinRate) {
    }

    /**
     * A team of the series in scope. Series and games are the tournament's records (finished series with a winner,
     * played games with a winner); {@code importedGames} counts the team's games in the sample.
     */
    @Schema(name = "TournamentAnalyticsTeam")
    public record Team(
            TeamRef team,
            int series,
            int seriesWins,
            int seriesLosses,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            int importedGames,
            Integer avgDurationSeconds
    ) {
    }

    /**
     * A hero picked or banned in the sample. {@code picks} are its player rows ({@code wins} and {@code losses} with
     * them), {@code bans} its ban draft rows; the ban and contest rates count only games with a draft and are null
     * without one.
     */
    @Schema(name = "TournamentAnalyticsHero")
    public record Hero(
            HeroRef hero,
            int picks,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal pickRate,
            int bans,
            BigDecimal banRate,
            BigDecimal contestRate
    ) {
    }

    /** One stage, or one group of a stage, of the series in scope. */
    @Schema(name = "TournamentAnalyticsStage")
    public record Stage(
            String stage,
            UUID groupId,
            String groupName,
            int series,
            int seriesFinished,
            int gamesPlayed,
            int gamesImported,
            int radiantWins,
            int direWins,
            Integer avgDurationSeconds
    ) {
    }
}

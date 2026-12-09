package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** {@code GET /api/teams/{teamId}/analytics} (#169), as docs/reference/team-analytics-api.md describes it. */
public record TeamAnalyticsResponse(
        OffsetDateTime asOf,
        TeamRef team,
        Scope scope,
        PersonalAnalyticsState state,
        int minimumSample,
        Coverage coverage,
        Summary summary,
        Form form,
        List<Series> series,
        List<Hero> heroPool,
        List<Player> players,
        List<TournamentSplit> tournaments
) {

    public record TeamRef(UUID id, String name, String tag, String logoUrl) {
    }

    /** Who is reading ({@code member} or {@code organizer}) and the filters the numbers were computed with. */
    public record Scope(
            String access,
            UUID tournamentId,
            OffsetDateTime from,
            OffsetDateTime to,
            UUID heroId
    ) {
    }

    public record Coverage(
            int games,
            int series,
            int unknownOutcome,
            int missingPlayedAt,
            int unlinkedPlayerRows,
            int incompleteGames
    ) {
    }

    public record Summary(
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            int seriesPlayed,
            int seriesWon,
            int seriesLost,
            BigDecimal seriesWinRate,
            Integer avgDurationSeconds,
            BigDecimal avgTeamKills,
            BigDecimal avgTeamDeaths
    ) {
    }

    /** The newest games with a played-at time, newest first. */
    public record Form(int games, int wins, int losses, BigDecimal winRate, List<String> results) {
    }

    public record Series(
            UUID matchId,
            UUID tournamentId,
            String tournamentName,
            String roundName,
            UUID opponentId,
            String opponentName,
            OffsetDateTime playedAt,
            Integer bestOf,
            int gamesInScope,
            int gamesWon,
            Integer scoreFor,
            Integer scoreAgainst,
            String result
    ) {
    }

    public record Hero(
            UUID heroId,
            Integer dotaHeroId,
            String name,
            String iconUrl,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            int players
    ) {
    }

    public record Player(
            UUID profileId,
            String displayName,
            boolean currentMember,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm,
            int heroes,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt
    ) {
    }

    public record TournamentSplit(
            UUID tournamentId,
            String tournamentName,
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            int seriesPlayed,
            int seriesWon
    ) {
    }
}

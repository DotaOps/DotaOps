package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/** {@code GET /api/me/analytics/snapshot} (#163), as docs/reference/personal-analytics-snapshot-api.md describes it. */
public record PersonalAnalyticsSnapshotResponse(
        OffsetDateTime asOf,
        PersonalAnalyticsFiltersResponse filters,
        PersonalAnalyticsState state,
        int minimumSample,
        Coverage coverage,
        Summary summary,
        List<Hero> heroes,
        TimeContext timeContext,
        List<RecentMatch> recentMatches
) {

    public record Coverage(
            int eligibleGames,
            int applicationLinkedGames,
            int standaloneGames,
            int parsedGames,
            int unparsedGames,
            Excluded excluded,
            Imports imports
    ) {
    }

    public record Excluded(int unknownOutcome, int missingPlayedAt, int missingHero) {
    }

    public record Imports(int pending, int failed) {
    }

    public record Summary(
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal avgKills,
            BigDecimal avgDeaths,
            BigDecimal avgAssists,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm,
            BigDecimal avgHeroDamage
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
            BigDecimal kda
    ) {
    }

    public record TimeContext(OffsetDateTime firstPlayedAt, OffsetDateTime lastPlayedAt) {
    }

    public record RecentMatch(
            UUID matchGameId,
            String dotaMatchId,
            OffsetDateTime playedAt,
            String context,
            String tournamentName,
            String teamName,
            UUID heroId,
            String heroName,
            String heroIconUrl,
            String side,
            boolean won,
            int kills,
            int deaths,
            int assists,
            Integer gpm,
            Integer xpm,
            Integer durationSeconds,
            boolean parsed
    ) {
    }
}

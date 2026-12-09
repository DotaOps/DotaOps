package si.um.feri.dotaops.backend.analytics.web;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import io.swagger.v3.oas.annotations.media.Schema;

/**
 * {@code GET /api/me/analytics/heroes/v2}: Hero Analytics V2 (27. Nadgradi Hero Analytics na različico V2,
 * {@code docs/reference/hero-analytics-v2.md}). One response for the hero table, the selected hero's detail, its recent form,
 * the comparison with the player's own baseline and the mastery verdict. Every metric carries its sample: the games
 * with a value, their share of the sample, their time window and whether they are enough. A value without data is
 * null, never zero.
 */
public record HeroAnalyticsResponse(
        OffsetDateTime asOf,
        Scope scope,
        PersonalAnalyticsState state,
        int minimumSample,
        Window window,
        Coverage coverage,
        Baseline baseline,
        List<HeroRow> heroes,
        List<UnknownHero> unknownHeroes,
        Selected selected
) {

    /** What the response counts: the data filters, and the hero whose detail is open (not a filter). */
    @Schema(name = "HeroAnalyticsScope")
    public record Scope(
            OffsetDateTime from,
            OffsetDateTime to,
            UUID teamId,
            UUID tournamentId,
            UUID heroFilterId,
            UUID selectedHeroId
    ) {
    }

    /** The requested time range and the first and last played-at time of the games counted. */
    @Schema(name = "HeroAnalyticsWindow")
    public record Window(
            OffsetDateTime from,
            OffsetDateTime to,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt
    ) {
    }

    @Schema(name = "HeroAnalyticsCoverage")
    public record Coverage(
            int games,
            int applicationLinkedGames,
            int standaloneGames,
            int parsedGames,
            int unknownHeroGames,
            int unknownOutcomeGames,
            int missingPlayedAtGames,
            int pendingImports,
            int failedImports
    ) {
    }

    /**
     * One number and its sample. {@code games}: the games with a value; {@code coveragePct}: their share of the
     * sample's games; the window: their first and last played-at time; {@code sufficient}: {@code games} reaches the
     * minimum sample.
     */
    @Schema(name = "HeroAnalyticsMetric")
    public record Metric(
            String key,
            BigDecimal value,
            int games,
            BigDecimal coveragePct,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt,
            boolean sufficient
    ) {
    }

    /** The player's games in the scope on every hero, the hero filter left out: what a hero is compared with. */
    @Schema(name = "HeroAnalyticsBaseline")
    public record Baseline(int games, List<Metric> metrics) {
    }

    /** {@code status}: {@code ACTIVE}, {@code INACTIVE} (no longer a current hero) or {@code UNKNOWN} (not in the catalog). */
    @Schema(name = "HeroAnalyticsHero")
    public record Hero(UUID id, Integer dotaHeroId, String name, String slug, String iconUrl, String status) {
    }

    @Schema(name = "HeroAnalyticsHeroRow")
    public record HeroRow(
            Hero hero,
            int games,
            int wins,
            int losses,
            BigDecimal usagePct,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt,
            boolean sufficient,
            List<Metric> metrics
    ) {
    }

    /** Games whose player row has no catalog hero, by the raw Dota hero id (null when the payload had none). */
    @Schema(name = "HeroAnalyticsUnknownHero")
    public record UnknownHero(Integer dotaHeroId, int games) {
    }

    /**
     * The hero whose detail is open. {@code state}: {@code EMPTY} (no games in the scope), {@code INSUFFICIENT_DATA}
     * or {@code OK}. {@code outsideHeroFilter}: a hero filter on another hero leaves this one no games.
     * {@code mastery} is null without games.
     */
    @Schema(name = "HeroAnalyticsSelected")
    public record Selected(
            Hero hero,
            PersonalAnalyticsState state,
            boolean outsideHeroFilter,
            int games,
            int wins,
            int losses,
            BigDecimal usagePct,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt,
            List<Comparison> metrics,
            RecentForm recentForm,
            Mastery mastery
    ) {
    }

    /**
     * The hero's metric against the baseline's. {@code delta} is hero minus baseline, null when either value is.
     * {@code direction} ({@code BETTER}, {@code WORSE}, {@code SIMILAR}) is null unless both samples are sufficient.
     */
    @Schema(name = "HeroAnalyticsComparison")
    public record Comparison(
            String key,
            boolean higherIsBetter,
            Metric hero,
            Metric baseline,
            BigDecimal delta,
            HeroMasteryComparisonDirection direction
    ) {
    }

    /**
     * The newest {@code windowSize} games on the hero against the ones before. {@code comparable}: both windows are
     * full. {@code games}: the newest games, newest first.
     */
    @Schema(name = "HeroAnalyticsRecentForm")
    public record RecentForm(
            int windowSize,
            FormWindow current,
            FormWindow previous,
            boolean comparable,
            List<FormChange> changes,
            List<RecentGame> games
    ) {
    }

    @Schema(name = "HeroAnalyticsFormWindow")
    public record FormWindow(
            int games,
            int wins,
            int losses,
            BigDecimal winRate,
            BigDecimal kda,
            BigDecimal avgGpm,
            BigDecimal avgXpm,
            BigDecimal avgHeroDamage,
            BigDecimal avgDeaths,
            OffsetDateTime firstPlayedAt,
            OffsetDateTime lastPlayedAt,
            List<String> results
    ) {
    }

    /** Current minus previous window; only when the form is comparable. */
    @Schema(name = "HeroAnalyticsFormChange")
    public record FormChange(
            String key,
            BigDecimal current,
            BigDecimal previous,
            BigDecimal delta,
            HeroMasteryComparisonDirection direction
    ) {
    }

    @Schema(name = "HeroAnalyticsRecentGame")
    public record RecentGame(
            UUID matchGameId,
            String dotaMatchId,
            OffsetDateTime playedAt,
            String context,
            String tournamentName,
            boolean won,
            int kills,
            int deaths,
            int assists,
            BigDecimal kda,
            Integer goldPerMinute,
            Integer experiencePerMinute,
            Integer heroDamage,
            Integer durationSeconds,
            boolean parsed
    ) {
    }

    /**
     * {@code verdict}: {@code STRONG}, {@code STABLE}, {@code NEEDS_WORK} or {@code INSUFFICIENT_DATA}; {@code better}
     * and {@code worse} count the compared metrics, {@code basis} names them.
     */
    @Schema(name = "HeroAnalyticsMastery")
    public record Mastery(
            HeroMasteryVerdict verdict,
            int better,
            int worse,
            List<String> basis,
            String reason
    ) {
    }
}

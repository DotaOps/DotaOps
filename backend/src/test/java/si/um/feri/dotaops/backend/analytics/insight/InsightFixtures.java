package si.um.feri.dotaops.backend.analytics.insight;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.ZoneOffset;
import java.util.UUID;
import java.util.regex.Pattern;

import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics;
import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.domain.TeamPlayerFact;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesGameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesPlayerRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.GameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.PlayerRow;

import static org.assertj.core.api.Assertions.assertThat;

/** Builders for the rule inputs, and the check that a feed's text never names a cause. */
public final class InsightFixtures {

    public static final OffsetDateTime NOW = OffsetDateTime.of(2026, 12, 8, 12, 0, 0, 0, ZoneOffset.UTC);

    /** Words that claim a cause or a judgement the data cannot carry. */
    public static final Pattern CAUSAL = Pattern.compile(
            "\\b(because|due to|caus\\w*|leads? to|led to|results? in|resulted in|thanks to|as a result|therefore"
                    + "|so that|makes? you|made you|helps?|helped|hurts?|key to|responsible for|explains?|better"
                    + "|worse|should|must)\\b",
            Pattern.CASE_INSENSITIVE);

    private InsightFixtures() {
    }

    /** Every statement and every note of {@code feed} describes; none claims a cause. */
    public static void assertDescriptive(InsightFeed feed) {
        for (InsightFeed.Insight insight : feed.insights()) {
            assertThat(insight.statement()).isNotBlank().doesNotContainPattern(CAUSAL);
        }
        for (InsightFeed.NotEvaluated entry : feed.notEvaluated()) {
            assertThat(entry.detail()).isNotBlank().doesNotContainPattern(CAUSAL);
        }
    }

    public static InsightFeed feed(java.util.List<InsightEngine.RuleResult> results) {
        return InsightEngine.feed(NOW, null, null, results);
    }

    public static HeroGameFact personalGame(
            int hoursAgo,
            Boolean won,
            int kills,
            int deaths,
            int assists,
            Integer gpm,
            UUID heroId,
            boolean standalone
    ) {
        UUID key = new UUID(0, hoursAgo);
        return new HeroGameFact(
                key,
                standalone ? null : key,
                Long.toString(8_000_000_000L + hoursAgo),
                hoursAgo < 0 ? null : NOW.minusHours(hoursAgo),
                standalone,
                standalone ? null : "Cup",
                heroId,
                heroId == null ? null : 1,
                heroId == null ? null : "Hero " + heroId.toString().substring(32),
                heroId == null ? null : "hero-" + heroId.toString().substring(32),
                null,
                true,
                won,
                kills,
                deaths,
                assists,
                100,
                5,
                gpm,
                gpm == null ? null : gpm + 50,
                null,
                null,
                null,
                null,
                null,
                2400,
                false);
    }

    public static TeamGameFact teamGame(int hoursAgo, Boolean won, Integer durationSeconds, int playerRows) {
        return new TeamGameFact(
                new UUID(1, hoursAgo),
                new UUID(2, hoursAgo),
                new UUID(3, 1),
                "Cup",
                "Final",
                NOW.minusHours(hoursAgo),
                durationSeconds,
                won,
                new UUID(4, 1),
                "Opponent",
                3,
                null,
                null,
                null,
                playerRows);
    }

    public static TeamPlayerFact teamRow(TeamGameFact game, int slot, int kills, int deaths) {
        return new TeamPlayerFact(game.matchGameId(), new UUID(5, slot), "Player " + slot, null, null, null, null,
                kills, deaths, 5, 500, 500);
    }

    public static TeamRef team(long id, String name) {
        return new TeamRef(new UUID(6, id), name, name.substring(0, 2).toUpperCase(), name.toLowerCase(), null);
    }

    public static HeroRef hero(long id) {
        return new HeroRef(new UUID(7, id), (int) id, "Hero " + id, "hero-" + id, null, null);
    }

    public static GameRow tournamentGame(int index, String winnerSide, boolean counted) {
        return new GameRow(new UUID(8, index), new UUID(9, index), Long.toString(7_000_000_000L + index),
                NOW.minusHours(index), 2400, false, winnerSide, null, team(1, "Alpha"), team(2, "Bravo"), counted,
                false, "ready");
    }

    public static PlayerRow pick(GameRow game, HeroRef hero, boolean radiant, Boolean won) {
        return new PlayerRow(game.id(), radiant, won, 5, hero);
    }

    public static PublicSeriesAnalytics.Series series(TeamRef teamA, TeamRef teamB, int bestOf) {
        return new PublicSeriesAnalytics.Series(new UUID(10, 1), "finished", "main", "Final", 1, 1, bestOf, null,
                null, null, teamA, teamB, 2, 1, teamA == null ? null : teamA.id());
    }

    public static SeriesGameRow seriesGame(int number, TeamRef radiant, TeamRef dire, int playerRows) {
        return new SeriesGameRow(new UUID(11, number), number, Long.toString(6_000_000_000L + number),
                NOW.minusHours(10 - number), 2400, false, 30, 20, "RADIANT", radiant.id(), radiant, dire, true,
                playerRows, "ready");
    }

    public static SeriesPlayerRow seriesRow(
            SeriesGameRow game,
            TeamRef team,
            boolean radiant,
            int slot,
            PlayerRef player,
            Integer kills,
            Integer deaths,
            Integer assists,
            Integer gpm
    ) {
        return new SeriesPlayerRow(game.id(), false, Boolean.TRUE, team.id(), radiant, "key-" + slot, player,
                hero(slot), kills, deaths, assists, gpm, 500, 100, 5, 10_000, 20_000, 1_000, 0, null, null,
                (BigDecimal) null, (BigDecimal) null, null, null);
    }

    public static PlayerRef player(long id, String name) {
        return new PlayerRef(new UUID(12, id), name);
    }
}

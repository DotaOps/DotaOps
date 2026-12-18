package si.um.feri.dotaops.backend.analytics.insight;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeMap;
import java.util.function.Function;
import java.util.stream.Collectors;

import io.swagger.v3.oas.annotations.media.Schema;

import si.um.feri.dotaops.backend.analytics.domain.HeroGameFact;

/** Descriptive series over the same filtered games as the personal rules. Both run oldest to newest. */
public record PersonalProgress(List<Period> groups, List<Period> months) {
    private static final int MAX_GROUPS = 12;
    private static final int MAX_MONTHS = 24;

    @Schema(name = "PersonalProgressPeriod")
    public record Period(
            OffsetDateTime from,
            OffsetDateTime to,
            int games,
            int wins,
            Sample deathsPerTen,
            Sample takedownsPerTen,
            Sample lastHitsPerMinute,
            Sample gpm,
            Sample xpm,
            Sample kda
    ) {
        static Period of(List<HeroGameFact> games) {
            return new Period(games.getFirst().playedAt(), games.getLast().playedAt(), games.size(),
                    (int) games.stream().filter(HeroGameFact::won).count(),
                    mean(games, game -> rate(game.deaths(), game.durationSeconds(), 600)),
                    mean(games, game -> rate(game.kills() + game.assists(), game.durationSeconds(), 600)),
                    mean(games, game -> rate(game.lastHits(), game.durationSeconds(), 60)),
                    mean(games, HeroGameFact::goldPerMinute),
                    mean(games, HeroGameFact::experiencePerMinute),
                    mean(games, game -> InsightRules.kda(game.kills(), game.deaths(), game.assists())));
        }
    }

    /** The denominator of each mean is the number of games that actually provided it. */
    @Schema(name = "PersonalProgressSample")
    public record Sample(BigDecimal value, int games) {
    }

    private static Double rate(Integer value, Integer seconds, int interval) {
        return value == null || seconds == null || seconds <= 0 ? null : value * (double) interval / seconds;
    }

    private static Sample mean(List<HeroGameFact> games, Function<HeroGameFact, Number> read) {
        var stats = games.stream().map(read).filter(java.util.Objects::nonNull)
                .mapToDouble(Number::doubleValue).summaryStatistics();
        return stats.getCount() == 0 ? new Sample(null, 0)
                : new Sample(BigDecimal.valueOf(stats.getAverage()).setScale(2, RoundingMode.HALF_UP),
                        (int) stats.getCount());
    }

    static PersonalProgress from(List<HeroGameFact> newestFirst) {
        var dated = newestFirst.reversed().stream().filter(game -> game.playedAt() != null).toList();
        var months = dated.stream().collect(Collectors.groupingBy(
                game -> YearMonth.from(game.playedAt().withOffsetSameInstant(ZoneOffset.UTC)),
                TreeMap::new, Collectors.toList()));
        return new PersonalProgress(groups(dated), months.values().stream()
                .skip(Math.max(0, months.size() - MAX_MONTHS)).map(Period::of).toList());
    }

    /** Divide all dated games evenly, leaving the remainder in the oldest groups. No overlapping samples. */
    private static List<Period> groups(List<HeroGameFact> dated) {
        if (dated.isEmpty()) {
            return List.of();
        }
        int count = Math.clamp(dated.size() / PersonalInsightRules.MINIMUM, 1, MAX_GROUPS);
        List<Period> periods = new ArrayList<>(count);
        int start = 0;
        for (int i = 0; i < count; i++) {
            int end = start + dated.size() / count + (i < dated.size() % count ? 1 : 0);
            periods.add(Period.of(dated.subList(start, end)));
            start = end;
        }
        return List.copyOf(periods);
    }
}

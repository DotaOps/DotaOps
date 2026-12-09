package si.um.feri.dotaops.backend.analytics.domain;

/**
 * The metrics of the DotaOps team benchmark cohort (#165, docs/reference/analytics-benchmarks.md section 4). Each one knows how
 * a cohort member's value is built from their game rows: a time-weighted rate (a per-minute stat averaged by minutes
 * played), a total per minute, or a plain mean over the games that have the value.
 */
public enum TeamBenchmarkMetric {

    GOLD_PER_MIN("gold_per_min", "gold_per_min", Kind.WEIGHTED_RATE, true),
    XP_PER_MIN("xp_per_min", "xp_per_min", Kind.WEIGHTED_RATE, true),
    KILLS_PER_MIN("kills_per_min", "kills", Kind.PER_MINUTE, true),
    DEATHS_PER_MIN("deaths_per_min", "deaths", Kind.PER_MINUTE, false),
    ASSISTS_PER_MIN("assists_per_min", "assists", Kind.PER_MINUTE, true),
    LAST_HITS_PER_MIN("last_hits_per_min", "last_hits", Kind.PER_MINUTE, true),
    HERO_DAMAGE_PER_MIN("hero_damage_per_min", "hero_damage", Kind.PER_MINUTE, true),
    TOWER_DAMAGE_PER_MIN("tower_damage_per_min", "tower_damage", Kind.PER_MINUTE, true),
    LANE_EFFICIENCY_PCT("lane_efficiency_pct", "lane_efficiency_pct", Kind.MEAN, true),
    TEAMFIGHT_PARTICIPATION("teamfight_participation", "teamfight_participation", Kind.MEAN_PERCENT, true);

    private final String key;
    private final String column;
    private final Kind kind;
    private final boolean higherIsBetter;

    TeamBenchmarkMetric(String key, String column, Kind kind, boolean higherIsBetter) {
        this.key = key;
        this.column = column;
        this.kind = kind;
        this.higherIsBetter = higherIsBetter;
    }

    public String key() {
        return key;
    }

    public boolean higherIsBetter() {
        return higherIsBetter;
    }

    /** The SQL aggregate for one cohort member over rows aliased {@code r} with a {@code minutes} column. */
    public String valueSql() {
        String present = "filter (where r." + column + " is not null)";
        return switch (kind) {
            case WEIGHTED_RATE -> "sum(r." + column + " * r.minutes) " + present
                    + " / nullif(sum(r.minutes) " + present + ", 0)";
            case PER_MINUTE -> "sum(r." + column + ") " + present
                    + " / nullif(sum(r.minutes) " + present + ", 0)";
            case MEAN -> "avg(r." + column + ") " + present;
            case MEAN_PERCENT -> "avg(r." + column + ") " + present + " * 100";
        };
    }

    /** The SQL count of the member's games that have this metric. */
    public String gamesSql() {
        return "count(*) filter (where r." + column + " is not null)";
    }

    private enum Kind {
        WEIGHTED_RATE,
        PER_MINUTE,
        MEAN,
        MEAN_PERCENT
    }
}

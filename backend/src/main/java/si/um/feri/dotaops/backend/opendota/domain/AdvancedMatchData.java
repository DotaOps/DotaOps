package si.um.feri.dotaops.backend.opendota.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Advanced metrics of one game (#170, {@code docs/analytics-metric-dictionary.md}). Everything except the benchmarks
 * is empty when OpenDota has not parsed the game ({@link #parseVersion()} is null): missing is never zero.
 *
 * @param parseVersion      OpenDota's parse version of the payload; null for an unparsed game
 * @param firstBloodSeconds game time of first blood
 * @param playersBySlot     per-player metrics keyed by player slot
 * @param draft             picks and bans in draft order
 * @param objectives        objectives in game-time order
 */
public record AdvancedMatchData(
        Integer parseVersion,
        Integer firstBloodSeconds,
        Map<Integer, PlayerMetrics> playersBySlot,
        List<DraftEntry> draft,
        List<Objective> objectives
) {

    /** Normalizer version that produced these metrics; stored in match_games.analytics_normalizer_version. */
    public static final int NORMALIZER_VERSION = 2;

    public AdvancedMatchData {
        playersBySlot = playersBySlot == null ? Map.of() : Map.copyOf(playersBySlot);
        draft = draft == null ? List.of() : List.copyOf(draft);
        objectives = objectives == null ? List.of() : List.copyOf(objectives);
    }

    public static AdvancedMatchData none() {
        return new AdvancedMatchData(null, null, Map.of(), List.of(), List.of());
    }

    public PlayerMetrics player(int playerSlot) {
        return playersBySlot.getOrDefault(playerSlot, PlayerMetrics.EMPTY);
    }

    /**
     * Per-player advanced metrics. Every field is nullable.
     *
     * @param benchmarksJson OpenDota's per-hero benchmarks ({@code {"gold_per_min": {"raw": .., "pct": ..}, ..}}),
     *                       kept also for unparsed games because OpenDota computes them from basic stats; null when
     *                       absent
     */
    public record PlayerMetrics(
            Integer position,
            String positionConfidence,
            Integer lane,
            String laneRole,
            Boolean roaming,
            Integer lastHits10,
            Integer denies10,
            Integer gold10,
            Integer xp10,
            Integer laneEfficiencyPct,
            Integer observersPlaced,
            Integer sentriesPlaced,
            Integer observersKilled,
            Integer sentriesKilled,
            Integer campsStacked,
            BigDecimal stunSeconds,
            BigDecimal teamfightParticipation,
            Integer towerKills,
            Integer roshanKills,
            Boolean firstbloodClaimed,
            String benchmarksJson
    ) {

        public static final PlayerMetrics EMPTY = new PlayerMetrics(
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null);
    }

    public record DraftEntry(int order, boolean pick, String teamSide, int dotaHeroId) {
    }

    public record Objective(
            int seq,
            int timeSeconds,
            String objective,
            String teamSide,
            Integer playerSlot,
            String detail
    ) {
    }
}

package si.um.feri.dotaops.backend.opendota.domain;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;

/**
 * Advanced metrics of one game (#170 and the public game page, {@code docs/reference/analytics-metric-dictionary.md}).
 * Everything except the benchmarks and the patch is empty when OpenDota has not parsed the game
 * ({@link #parseVersion()} is null): missing is never zero.
 *
 * @param parseVersion      OpenDota's parse version of the payload; null for an unparsed game
 * @param firstBloodSeconds game time of first blood
 * @param patchId           OpenDota's patch id (an index into the patch constants); known also for unparsed games
 * @param playersBySlot     per-player metrics keyed by player slot
 * @param draft             picks and bans in draft order
 * @param objectives        objectives in game-time order
 * @param timeline          per-minute curves, per-player series and builds, kills and teamfights (V42)
 */
public record AdvancedMatchData(
        Integer parseVersion,
        Integer firstBloodSeconds,
        Integer patchId,
        Map<Integer, PlayerMetrics> playersBySlot,
        List<DraftEntry> draft,
        List<Objective> objectives,
        GameTimeline timeline
) {

    /**
     * Normalizer version that produced these metrics; stored in match_games.analytics_normalizer_version.
     * Version 2: the V39 metrics. Version 3: also the V42 patch, curves, timelines, builds, kills and teamfights.
     */
    public static final int NORMALIZER_VERSION = 3;

    public AdvancedMatchData {
        playersBySlot = playersBySlot == null ? Map.of() : Map.copyOf(playersBySlot);
        draft = draft == null ? List.of() : List.copyOf(draft);
        objectives = objectives == null ? List.of() : List.copyOf(objectives);
        timeline = timeline == null ? GameTimeline.EMPTY : timeline;
    }

    public static AdvancedMatchData none() {
        return new AdvancedMatchData(null, null, null, Map.of(), List.of(), List.of(), GameTimeline.EMPTY);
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

    /**
     * The time-based data of a parsed game (V42). Lists given as null stay null: null means the payload had no
     * valid value, an empty list means it had none.
     *
     * @param radiantGoldAdv Radiant lead in gold earned at the start of each minute; null when absent or invalid
     * @param radiantXpAdv   Radiant XP lead at the start of each minute; null when absent or invalid
     * @param playersBySlot  per-player series and builds keyed by player slot
     * @param kills          hero kills in game-time order
     * @param teamfights     OpenDota teamfights in payload order
     */
    public record GameTimeline(
            List<Integer> radiantGoldAdv,
            List<Integer> radiantXpAdv,
            Map<Integer, PlayerTimeline> playersBySlot,
            List<Kill> kills,
            List<Teamfight> teamfights
    ) {

        public static final GameTimeline EMPTY = new GameTimeline(null, null, Map.of(), List.of(), List.of());

        public GameTimeline {
            radiantGoldAdv = copyOrNull(radiantGoldAdv);
            radiantXpAdv = copyOrNull(radiantXpAdv);
            playersBySlot = playersBySlot == null ? Map.of() : Map.copyOf(playersBySlot);
            kills = kills == null ? List.of() : List.copyOf(kills);
            teamfights = teamfights == null ? List.of() : List.copyOf(teamfights);
        }
    }

    /**
     * One player's per-minute series and build. Every field is nullable; the purchase lists are both null or both
     * set and of equal length.
     *
     * @param goldT             total gold earned by the start of each minute (OpenDota {@code gold_t}; not net
     *                          worth, it never falls)
     * @param purchaseTimes     seconds from the horn of each purchase, negative before it
     * @param purchaseItemKeys  OpenDota item key of each purchase (for example {@code blink})
     * @param abilityUpgradeIds the ability id learned at each level, in order
     */
    public record PlayerTimeline(
            List<Integer> goldT,
            List<Integer> xpT,
            List<Integer> lhT,
            List<Integer> dnT,
            List<Integer> purchaseTimes,
            List<String> purchaseItemKeys,
            List<Integer> abilityUpgradeIds
    ) {

        public PlayerTimeline {
            goldT = copyOrNull(goldT);
            xpT = copyOrNull(xpT);
            lhT = copyOrNull(lhT);
            dnT = copyOrNull(dnT);
            purchaseTimes = copyOrNull(purchaseTimes);
            purchaseItemKeys = copyOrNull(purchaseItemKeys);
            abilityUpgradeIds = copyOrNull(abilityUpgradeIds);
            if ((purchaseTimes == null) != (purchaseItemKeys == null)
                    || (purchaseTimes != null && purchaseTimes.size() != purchaseItemKeys.size())) {
                throw new IllegalArgumentException("Purchase times and item keys must be given together.");
            }
        }
    }

    /**
     * A hero kill. The victim is named by its OpenDota unit name ({@code npc_dota_hero_*}); the repository resolves
     * it to the player slot of the game's player on that hero.
     */
    public record Kill(int seq, int timeSeconds, int killerSlot, String victimHeroName) {
    }

    /** An OpenDota teamfight; the per-side sums are null when the per-player values are incomplete. */
    public record Teamfight(
            int seq,
            int startSeconds,
            int endSeconds,
            Integer lastDeathSeconds,
            int deaths,
            Integer radiantGoldDelta,
            Integer direGoldDelta,
            Integer radiantXpDelta,
            Integer direXpDelta
    ) {
    }

    private static <T> List<T> copyOrNull(List<T> values) {
        return values == null ? null : List.copyOf(values);
    }
}

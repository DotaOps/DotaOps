package si.um.feri.dotaops.backend.analytics.domain;

import java.util.ArrayList;
import java.util.List;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Lane;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Laning;

/**
 * The lane cards of the game page ({@code docs/reference/public-analytics-api.md} section 12, {@code laning}). A player is in a
 * map lane when OpenDota's {@code lane} is 3 (top), 2 (mid) or 1 (bottom) and the player is not roaming; everyone else
 * is listed apart. The verdict rule is the phase 3 default recorded in the metric dictionary.
 */
public final class PublicGameLaning {

    /** A lane is even while the gold difference at minute 10 stays below this much per player on each side. */
    public static final int EVEN_GOLD_PER_PLAYER = 500;

    public static final String VERDICT_EVEN = "EVEN";
    public static final String VERDICT_RADIANT = "RADIANT";
    public static final String VERDICT_DIRE = "DIRE";

    private static final int RADIANT_SLOT_LIMIT = 128;

    /** Map lanes in display order with OpenDota's lane code. */
    private static final List<MapLane> MAP_LANES = List.of(
            new MapLane("TOP", 3),
            new MapLane("MID", 2),
            new MapLane("BOT", 1));

    private PublicGameLaning() {
    }

    /** The cards for the players of one game, in slot order. */
    public static Laning of(List<Entry> players) {
        List<Lane> lanes = new ArrayList<>();
        List<Integer> unlaned = new ArrayList<>();
        for (Entry player : players) {
            if (mapLaneOf(player) == null) {
                unlaned.add(player.slot());
            }
        }
        for (MapLane mapLane : MAP_LANES) {
            List<Entry> radiant = new ArrayList<>();
            List<Entry> dire = new ArrayList<>();
            for (Entry player : players) {
                if (mapLaneOf(player) == mapLane) {
                    (player.slot() < RADIANT_SLOT_LIMIT ? radiant : dire).add(player);
                }
            }
            if (radiant.isEmpty() && dire.isEmpty()) {
                continue;
            }
            lanes.add(lane(mapLane.name(), radiant, dire));
        }
        return new Laning(List.copyOf(lanes), List.copyOf(unlaned));
    }

    private static Lane lane(String name, List<Entry> radiant, List<Entry> dire) {
        Integer radiantGold = sum(radiant, true);
        Integer direGold = sum(dire, true);
        Integer radiantXp = sum(radiant, false);
        Integer direXp = sum(dire, false);
        Integer goldDiff = difference(radiantGold, direGold);
        return new Lane(
                name,
                radiant.stream().map(Entry::slot).toList(),
                dire.stream().map(Entry::slot).toList(),
                radiantGold,
                direGold,
                goldDiff,
                radiantXp,
                direXp,
                difference(radiantXp, direXp),
                verdict(radiant.size(), dire.size(), goldDiff));
    }

    /**
     * Null when a side is missing, the sides have a different number of players, or the difference is unknown; else
     * {@code EVEN} below {@link #EVEN_GOLD_PER_PLAYER} per player, otherwise the side with more gold.
     */
    static String verdict(int radiantPlayers, int direPlayers, Integer goldDiff) {
        if (radiantPlayers == 0 || direPlayers == 0 || radiantPlayers != direPlayers || goldDiff == null) {
            return null;
        }
        if (Math.abs(goldDiff) < EVEN_GOLD_PER_PLAYER * radiantPlayers) {
            return VERDICT_EVEN;
        }
        return goldDiff > 0 ? VERDICT_RADIANT : VERDICT_DIRE;
    }

    private static Integer sum(List<Entry> side, boolean gold) {
        if (side.isEmpty()) {
            return null;
        }
        int total = 0;
        for (Entry player : side) {
            Integer value = gold ? player.gold10() : player.xp10();
            if (value == null) {
                return null;
            }
            total += value;
        }
        return total;
    }

    private static Integer difference(Integer radiant, Integer dire) {
        return radiant == null || dire == null ? null : radiant - dire;
    }

    private static MapLane mapLaneOf(Entry player) {
        if (Boolean.TRUE.equals(player.isRoaming()) || player.lane() == null) {
            return null;
        }
        for (MapLane mapLane : MAP_LANES) {
            if (mapLane.code() == player.lane()) {
                return mapLane;
            }
        }
        return null;
    }

    /** One player row as the lane cards need it; {@code lane} is OpenDota's lane code. */
    public record Entry(int slot, Integer lane, Boolean isRoaming, Integer gold10, Integer xp10) {
    }

    private record MapLane(String name, int code) {
    }
}

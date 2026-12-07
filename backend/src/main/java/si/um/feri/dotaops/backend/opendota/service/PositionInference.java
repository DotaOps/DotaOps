package si.um.feri.dotaops.backend.opendota.service;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Infers positions 1-5 for one team in one game (plan section 5, decision 14).
 *
 * <ul>
 *   <li>mid lane: 2;</li>
 *   <li>safe lane: the highest net worth is 1, the others 5;</li>
 *   <li>off lane: the highest net worth is 3, the others 4;</li>
 *   <li>roaming or jungle: 4, or 5 if 4 is taken (by farm order);</li>
 *   <li>net-worth ties are broken by last hits, then by player slot.</li>
 * </ul>
 *
 * If the team does not end up with exactly one player per position, each position keeps its highest-farm holder and
 * the remaining players take the free positions in farm order; the confidence is then {@code low}. A standard
 * two-one-two lane split without ties is {@code high}; any other clean result, or one that needed a tie-break, is
 * {@code medium}. A team without lane data for all five players gets no positions.
 */
public final class PositionInference {

    public static final String HIGH = "high";
    public static final String MEDIUM = "medium";
    public static final String LOW = "low";

    private static final int SAFE = 1;
    private static final int MID = 2;
    private static final int OFF = 3;
    private static final int JUNGLE = 4;

    private PositionInference() {
    }

    /** A player's lane data. {@code laneRole} is OpenDota's code: 1 safe, 2 mid, 3 off, 4 jungle. */
    public record PlayerLane(int playerSlot, Integer laneRole, Boolean roaming, Integer netWorth, Integer lastHits) {

        int farm() {
            return netWorth == null ? -1 : netWorth;
        }

        int hits() {
            return lastHits == null ? -1 : lastHits;
        }
    }

    public record Position(int position, String confidence) {
    }

    private static final Comparator<PlayerLane> BY_FARM = Comparator
            .comparingInt(PlayerLane::farm).reversed()
            .thenComparing(Comparator.comparingInt(PlayerLane::hits).reversed())
            .thenComparingInt(PlayerLane::playerSlot);

    /** Positions keyed by player slot; empty when the team has no complete lane data. */
    public static Map<Integer, Position> infer(List<PlayerLane> team) {
        if (team.size() != 5 || team.stream().anyMatch(player -> player.laneRole() == null
                || player.laneRole() < SAFE || player.laneRole() > JUNGLE)) {
            return Map.of();
        }

        List<PlayerLane> safe = new ArrayList<>();
        List<PlayerLane> mid = new ArrayList<>();
        List<PlayerLane> off = new ArrayList<>();
        List<PlayerLane> roamers = new ArrayList<>();
        for (PlayerLane player : team) {
            if (Boolean.TRUE.equals(player.roaming()) || player.laneRole() == JUNGLE) {
                roamers.add(player);
            } else if (player.laneRole() == SAFE) {
                safe.add(player);
            } else if (player.laneRole() == MID) {
                mid.add(player);
            } else {
                off.add(player);
            }
        }

        boolean tieBroken = false;
        Map<Integer, Integer> candidate = new HashMap<>();
        mid.forEach(player -> candidate.put(player.playerSlot(), 2));
        tieBroken |= assignCore(safe, 1, 5, candidate);
        tieBroken |= assignCore(off, 3, 4, candidate);
        roamers.sort(BY_FARM);
        tieBroken |= hasFarmTie(roamers);
        for (PlayerLane roamer : roamers) {
            candidate.put(roamer.playerSlot(), candidate.containsValue(4) ? 5 : 4);
        }

        if (Set.copyOf(candidate.values()).size() == 5) {
            boolean standard = safe.size() == 2 && mid.size() == 1 && off.size() == 2 && roamers.isEmpty();
            String confidence = standard && !tieBroken ? HIGH : MEDIUM;
            Map<Integer, Position> result = new HashMap<>();
            candidate.forEach((slot, position) -> result.put(slot, new Position(position, confidence)));
            return result;
        }

        return fallback(team, candidate);
    }

    /** First by farm takes {@code first}, the rest {@code rest}; returns whether a net-worth tie decided it. */
    private static boolean assignCore(List<PlayerLane> lane, int first, int rest, Map<Integer, Integer> candidate) {
        lane.sort(BY_FARM);
        for (int index = 0; index < lane.size(); index++) {
            candidate.put(lane.get(index).playerSlot(), index == 0 ? first : rest);
        }
        return hasFarmTie(lane);
    }

    private static boolean hasFarmTie(List<PlayerLane> sortedByFarm) {
        return sortedByFarm.size() > 1 && sortedByFarm.get(0).farm() == sortedByFarm.get(1).farm();
    }

    private static Map<Integer, Position> fallback(List<PlayerLane> team, Map<Integer, Integer> candidate) {
        List<PlayerLane> byFarm = new ArrayList<>(team);
        byFarm.sort(BY_FARM);
        Map<Integer, Position> result = new HashMap<>();
        Set<Integer> taken = new HashSet<>();
        List<PlayerLane> unplaced = new ArrayList<>();
        for (PlayerLane player : byFarm) {
            int position = candidate.get(player.playerSlot());
            if (taken.add(position)) {
                result.put(player.playerSlot(), new Position(position, LOW));
            } else {
                unplaced.add(player);
            }
        }
        int next = 1;
        for (PlayerLane player : unplaced) {
            while (taken.contains(next)) {
                next++;
            }
            taken.add(next);
            result.put(player.playerSlot(), new Position(next, LOW));
        }
        return result;
    }
}

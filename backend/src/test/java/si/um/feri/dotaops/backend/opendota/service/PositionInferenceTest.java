package si.um.feri.dotaops.backend.opendota.service;

import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.opendota.service.PositionInference.PlayerLane;
import si.um.feri.dotaops.backend.opendota.service.PositionInference.Position;

import static org.assertj.core.api.Assertions.assertThat;

class PositionInferenceTest {

    private static final int SAFE = 1;
    private static final int MID = 2;
    private static final int OFF = 3;
    private static final int JUNGLE = 4;

    @Test
    void standardTwoOneTwoSplitWithoutTiesIsHighConfidence() {
        Map<Integer, Position> positions = PositionInference.infer(List.of(
                lane(0, SAFE, false, 20_000, 300),
                lane(1, SAFE, false, 6_000, 30),
                lane(2, MID, false, 17_000, 280),
                lane(3, OFF, false, 14_000, 150),
                lane(4, OFF, false, 8_000, 40)));

        assertThat(positionsBySlot(positions)).containsExactlyInAnyOrderEntriesOf(
                Map.of(0, 1, 1, 5, 2, 2, 3, 3, 4, 4));
        assertThat(confidences(positions)).containsExactly(PositionInference.HIGH);
    }

    @Test
    void netWorthTieIsBrokenByLastHitsAndLowersConfidenceToMedium() {
        Map<Integer, Position> positions = PositionInference.infer(List.of(
                lane(128, SAFE, false, 9_000, 40),
                lane(129, SAFE, false, 9_000, 120),
                lane(130, MID, false, 15_000, 250),
                lane(131, OFF, false, 12_000, 140),
                lane(132, OFF, false, 5_000, 20)));

        assertThat(positions.get(129).position()).isEqualTo(1);
        assertThat(positions.get(128).position()).isEqualTo(5);
        assertThat(confidences(positions)).containsExactly(PositionInference.MEDIUM);
    }

    @Test
    void roamerTakesFourOrFiveWhenFourIsTakenByTheOffLane() {
        Map<Integer, Position> positions = PositionInference.infer(List.of(
                lane(0, SAFE, false, 21_000, 320),
                lane(1, MID, false, 16_000, 260),
                lane(2, OFF, false, 13_000, 150),
                lane(3, OFF, false, 7_000, 30),
                lane(4, OFF, true, 6_000, 15)));

        assertThat(positionsBySlot(positions)).containsExactlyInAnyOrderEntriesOf(
                Map.of(0, 1, 1, 2, 2, 3, 3, 4, 4, 5));
        assertThat(confidences(positions)).containsExactly(PositionInference.MEDIUM);
    }

    @Test
    void junglerWithFreeFourIsPositionFour() {
        Map<Integer, Position> positions = PositionInference.infer(List.of(
                lane(0, SAFE, false, 21_000, 320),
                lane(1, SAFE, false, 5_000, 20),
                lane(2, MID, false, 16_000, 260),
                lane(3, OFF, false, 13_000, 150),
                lane(4, JUNGLE, false, 9_000, 90)));

        assertThat(positions.get(4).position()).isEqualTo(4);
        assertThat(positions.get(1).position()).isEqualTo(5);
        assertThat(confidences(positions)).containsExactly(PositionInference.MEDIUM);
    }

    @Test
    void conflictingRolesFallBackToFarmOrderWithLowConfidence() {
        Map<Integer, Position> positions = PositionInference.infer(List.of(
                lane(0, MID, false, 18_000, 290),
                lane(1, MID, false, 11_000, 120),
                lane(2, SAFE, false, 20_000, 310),
                lane(3, OFF, false, 9_000, 80),
                lane(4, OFF, false, 4_000, 10)));

        assertThat(Set.copyOf(positionsBySlot(positions).values())).containsExactlyInAnyOrder(1, 2, 3, 4, 5);
        assertThat(positions.get(0).position()).as("highest-farm mid keeps 2").isEqualTo(2);
        assertThat(positions.get(1).position()).as("the other mid takes the first free position").isEqualTo(5);
        assertThat(confidences(positions)).containsExactly(PositionInference.LOW);
    }

    @Test
    void teamWithoutCompleteLaneDataGetsNoPositions() {
        assertThat(PositionInference.infer(List.of(
                lane(0, SAFE, false, 20_000, 300),
                lane(1, SAFE, false, 6_000, 30),
                lane(2, null, false, 17_000, 280),
                lane(3, OFF, false, 14_000, 150),
                lane(4, OFF, false, 8_000, 40)))).isEmpty();
        assertThat(PositionInference.infer(List.of(lane(0, SAFE, false, 1, 1)))).isEmpty();
    }

    private static PlayerLane lane(int slot, Integer laneRole, boolean roaming, int netWorth, int lastHits) {
        return new PlayerLane(slot, laneRole, roaming, netWorth, lastHits);
    }

    private static Map<Integer, Integer> positionsBySlot(Map<Integer, Position> positions) {
        return positions.entrySet().stream()
                .collect(Collectors.toMap(Map.Entry::getKey, entry -> entry.getValue().position()));
    }

    private static Set<String> confidences(Map<Integer, Position> positions) {
        return positions.values().stream().map(Position::confidence).collect(Collectors.toSet());
    }
}

package si.um.feri.dotaops.backend.tournament.domain;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

public record GroupMatchPairing(int roundNumber, UUID teamAId, UUID teamBId) {

    public static List<GroupMatchPairing> roundRobin(List<UUID> teamIds) {
        List<UUID> rotation = new ArrayList<>(teamIds);
        if (rotation.size() % 2 != 0) {
            rotation.add(null);
        }

        List<GroupMatchPairing> pairings = new ArrayList<>();
        for (int round = 1; round < rotation.size(); round++) {
            for (int index = 0; index < rotation.size() / 2; index++) {
                UUID first = rotation.get(index);
                UUID second = rotation.get(rotation.size() - 1 - index);
                if (first != null && second != null) {
                    pairings.add(new GroupMatchPairing(round, first, second));
                }
            }
            // Hold the first seed in place and rotate the remaining teams for the next round.
            rotation.add(1, rotation.removeLast());
        }
        return List.copyOf(pairings);
    }
}

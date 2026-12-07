package si.um.feri.dotaops.backend.tournament.dto;

import java.util.UUID;

import si.um.feri.dotaops.backend.tournament.domain.PublicManualPlayer;

/** A team's player without an account, as the public sees it. The captain's note about them stays internal (#145). */
public record PublicManualPlayerResponse(
        UUID id,
        String displayName,
        String nickname
) {

    public static PublicManualPlayerResponse from(PublicManualPlayer manualPlayer) {
        return new PublicManualPlayerResponse(
                manualPlayer.id(),
                manualPlayer.displayName(),
                manualPlayer.nickname());
    }
}

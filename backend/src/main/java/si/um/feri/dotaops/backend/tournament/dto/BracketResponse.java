package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;
import java.util.UUID;

import si.um.feri.dotaops.backend.tournament.domain.BracketMatch;

public record BracketResponse(
        UUID tournamentId,
        String stageName,
        String bracketType,
        int bracketSize,
        List<BracketMatchResponse> matches
) {

    public static BracketResponse from(
            UUID tournamentId,
            String stageName,
            String bracketType,
            int bracketSize,
            List<BracketMatch> matches
    ) {
        return from(tournamentId, stageName, bracketType, bracketSize, matches, true);
    }

    public static BracketResponse fromPublic(
            UUID tournamentId, String stageName, String bracketType, int bracketSize, List<BracketMatch> matches
    ) {
        return from(tournamentId, stageName, bracketType, bracketSize, matches, false);
    }

    private static BracketResponse from(
            UUID tournamentId, String stageName, String bracketType, int bracketSize,
            List<BracketMatch> matches, boolean includeCancellationReason
    ) {
        return new BracketResponse(
                tournamentId,
                stageName,
                bracketType,
                bracketSize,
                matches.stream()
                        .map(match -> BracketMatchResponse.from(match, includeCancellationReason))
                        .toList());
    }
}

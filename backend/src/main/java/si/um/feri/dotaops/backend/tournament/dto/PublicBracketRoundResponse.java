package si.um.feri.dotaops.backend.tournament.dto;

import java.util.List;

public record PublicBracketRoundResponse(
        /** upper, lower, grand_final or third_place; null for the main bracket of a single-elimination stage. */
        String bracketSection,
        int roundNumber,
        String roundName,
        List<PublicTournamentMatchResponse> matches
) {
}

package si.um.feri.dotaops.backend.tournament.dto;

import java.util.UUID;


/**
 * One public match (a series) at {@code GET /api/public/matches/{matchId}} (#154). The match has the same shape as in
 * the tournament's match list. Its games are listed by {@code GET /api/public/games?seriesId=}, and each game has its
 * own page at {@code /api/public/games/{dotaMatchId}}.
 */
public record PublicMatchDetailResponse(
        PublicTournamentMatchResponse match,
        Tournament tournament,
        Links links
) {

    public record Tournament(UUID id, String slug, String title, String status) {
    }

    public record Links(String self, String tournament, String games) {
    }

    public static PublicMatchDetailResponse from(
            si.um.feri.dotaops.backend.tournament.domain.Tournament tournament,
            PublicTournamentMatchResponse match
    ) {
        return new PublicMatchDetailResponse(
                match,
                new Tournament(
                        tournament.id(),
                        tournament.slug(),
                        tournament.title(),
                        tournament.status().databaseValue()),
                new Links(
                        "/api/public/matches/" + match.matchId(),
                        "/api/public/tournaments/" + tournament.id(),
                        "/api/public/games?seriesId=" + match.matchId()));
    }
}

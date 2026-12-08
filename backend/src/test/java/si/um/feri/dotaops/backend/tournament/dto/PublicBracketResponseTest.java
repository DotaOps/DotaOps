package si.um.feri.dotaops.backend.tournament.dto;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.tournament.domain.MatchStatus;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentMatch;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentTeam;

class PublicBracketResponseTest {

    private static final UUID TOURNAMENT_ID = UUID.fromString("00000000-0000-0000-0000-000000000001");

    @Test
    void doubleEliminationRoundsAreGroupedBySectionInReadingOrder() {
        List<PublicTournamentMatch> matches = List.of(
                match("grand_final", 1, 1, "Grand final", "a", "c"),
                match("lower", 1, 1, "Lower bracket final", "b", "c"),
                match("upper", 1, 1, "Upper bracket final", "a", "b"),
                match("lower", 2, 1, "Lower bracket final", "b", "c"));

        PublicBracketResponse bracket = PublicBracketResponse.from(TOURNAMENT_ID, "Playoffs", matches);

        assertThat(bracket.bracketType()).isEqualTo("double_elimination");
        assertThat(bracket.bracketSize()).isEqualTo(3);
        assertThat(bracket.rounds())
                .extracting(PublicBracketRoundResponse::bracketSection, PublicBracketRoundResponse::roundNumber)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple("upper", 1),
                        org.assertj.core.groups.Tuple.tuple("lower", 1),
                        org.assertj.core.groups.Tuple.tuple("lower", 2),
                        org.assertj.core.groups.Tuple.tuple("grand_final", 1));
        assertThat(bracket.rounds().getFirst().matches().getFirst().bracketSection()).isEqualTo("upper");
    }

    @Test
    void aBracketWithoutSectionsStaysSingleElimination() {
        List<PublicTournamentMatch> matches = List.of(
                match(null, 1, 1, "Semifinals", "a", "b"),
                match(null, 1, 2, "Semifinals", "c", "d"),
                match(null, 2, 1, "Final", "a", "c"));

        PublicBracketResponse bracket = PublicBracketResponse.from(TOURNAMENT_ID, "Playoffs", matches);

        assertThat(bracket.bracketType()).isEqualTo("single_elimination");
        assertThat(bracket.bracketSize()).isEqualTo(4);
        assertThat(bracket.rounds()).extracting(PublicBracketRoundResponse::roundName).containsExactly("Semifinals", "Final");
    }

    private static PublicTournamentMatch match(
            String section, int round, int position, String roundName, String teamA, String teamB) {
        OffsetDateTime at = OffsetDateTime.parse("2026-08-20T10:00:00Z");
        return new PublicTournamentMatch(
                UUID.nameUUIDFromBytes((section + round + position).getBytes()),
                TOURNAMENT_ID,
                null,
                null,
                round,
                position,
                "Playoffs",
                section,
                roundName,
                MatchStatus.FINISHED,
                3,
                team(teamA),
                team(teamB),
                2,
                0,
                team(teamA),
                at,
                at,
                at,
                null,
                null,
                List.of());
    }

    private static PublicTournamentTeam team(String name) {
        return new PublicTournamentTeam(UUID.nameUUIDFromBytes(name.getBytes()), name, null, null, null, null, null, List.of());
    }
}

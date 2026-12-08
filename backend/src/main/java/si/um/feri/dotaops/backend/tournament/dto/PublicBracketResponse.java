package si.um.feri.dotaops.backend.tournament.dto;

import java.util.Arrays;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentMatch;
import si.um.feri.dotaops.backend.tournament.domain.PublicTournamentTeam;

public record PublicBracketResponse(
        UUID tournamentId,
        String stageName,
        String bracketType,
        int bracketSize,
        List<PublicBracketRoundResponse> rounds
) {

    private static final String SINGLE_ELIMINATION = "single_elimination";
    private static final String DOUBLE_ELIMINATION = "double_elimination";

    /** Sections in reading order: the upper (or only) bracket, the lower bracket, then the matches that end it. */
    private static final List<String> SECTION_ORDER = Arrays.asList(null, "upper", "lower", "third_place", "grand_final");

    /**
     * Groups a stage's matches into rounds. A round is a section and a round number: a double-elimination stage has an
     * upper and a lower bracket that each count their rounds from 1, then the grand final.
     */
    public static PublicBracketResponse from(UUID tournamentId, String stageName, List<PublicTournamentMatch> matches) {
        Map<RoundKey, List<PublicTournamentMatch>> byRound = matches.stream()
                .collect(Collectors.groupingBy(
                        match -> new RoundKey(match.bracketSection(), match.roundNumber()),
                        LinkedHashMap::new,
                        Collectors.toList()));

        List<PublicBracketRoundResponse> rounds = byRound.entrySet()
                .stream()
                .sorted(Comparator
                        .comparingInt((Map.Entry<RoundKey, List<PublicTournamentMatch>> entry) -> sectionOrder(entry.getKey().section()))
                        .thenComparingInt(entry -> entry.getKey().roundNumber()))
                .map(entry -> {
                    List<PublicTournamentMatchResponse> roundMatches = entry.getValue()
                            .stream()
                            .sorted(Comparator
                                    .comparing(PublicTournamentMatch::bracketPosition, Comparator.nullsLast(Integer::compareTo))
                                    .thenComparing(PublicTournamentMatch::id))
                            .map(PublicTournamentMatchResponse::from)
                            .toList();
                    String roundName = roundMatches.isEmpty() ? null : roundMatches.getFirst().roundName();

                    return new PublicBracketRoundResponse(
                            entry.getKey().section(), entry.getKey().roundNumber(), roundName, roundMatches);
                })
                .toList();

        boolean doubleElimination = matches.stream()
                .anyMatch(match -> "lower".equals(match.bracketSection()) || "grand_final".equals(match.bracketSection()));

        return new PublicBracketResponse(
                tournamentId,
                stageName,
                doubleElimination ? DOUBLE_ELIMINATION : SINGLE_ELIMINATION,
                doubleElimination ? teamCount(matches) : inferBracketSize(matches),
                rounds);
    }

    private static int sectionOrder(String section) {
        int index = SECTION_ORDER.indexOf(section);
        return index < 0 ? SECTION_ORDER.size() : index;
    }

    private static int inferBracketSize(List<PublicTournamentMatch> matches) {
        if (matches.isEmpty()) {
            return 0;
        }

        long firstRoundMatches = matches.stream()
                .filter(match -> match.roundNumber() == 1 && match.bracketSection() == null)
                .count();

        return (int) firstRoundMatches * 2;
    }

    /** A double-elimination stage may start teams in either bracket, so its size is the teams that play in it. */
    private static int teamCount(List<PublicTournamentMatch> matches) {
        Set<UUID> teams = new HashSet<>();
        for (PublicTournamentMatch match : matches) {
            addTeam(teams, match.teamA());
            addTeam(teams, match.teamB());
        }
        return teams.size();
    }

    private static void addTeam(Set<UUID> teams, PublicTournamentTeam team) {
        if (team != null && team.id() != null) {
            teams.add(team.id());
        }
    }

    private record RoundKey(String section, int roundNumber) {
    }
}

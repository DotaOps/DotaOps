package si.um.feri.dotaops.backend.analytics.insight;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicSeriesAnalytics;
import si.um.feri.dotaops.backend.analytics.insight.InsightCandidate.Measure;
import si.um.feri.dotaops.backend.analytics.insight.InsightEngine.RuleResult;
import si.um.feri.dotaops.backend.analytics.insight.InsightRules.Frame;
import si.um.feri.dotaops.backend.analytics.insight.InsightStatistics.Comparison;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesGameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicSeriesRepository.SeriesPlayerRow;

/**
 * The match rules (docs/reference/insights.md): the imported games of one public series that have all ten player rows, the games
 * of the series panel. An unlinked player counts in the other players' baseline but is never a subject.
 */
public final class MatchInsightRules {

    public static final InsightFeed.Rule ECONOMY_GAP = new InsightFeed.Rule("match.economy-gap", 1);
    public static final InsightFeed.Rule PLAYER_STANDOUT = new InsightFeed.Rule("match.player-standout", 1);

    static final int MINIMUM = 3;
    static final int FULL = 5;
    static final int TEAM_ROWS = 5;

    private MatchInsightRules() {
    }

    /**
     * {@code games} are the series' imported games with all ten rows, {@code rowsByGame} their counted rows and
     * {@code playedGames} the series' played games (the completeness denominator).
     */
    public static List<RuleResult> evaluate(
            PublicSeriesAnalytics.Series series,
            List<SeriesGameRow> games,
            Map<UUID, List<SeriesPlayerRow>> rowsByGame,
            int playedGames
    ) {
        InsightFeed.Link link = new InsightFeed.Link(InsightFeed.LinkTarget.SERIES, series.id(), null);
        List<SeriesGameRow> sorted = games.stream()
                .sorted(Comparator.comparing(SeriesGameRow::gameNumber, Comparator.nullsLast(Comparator.naturalOrder()))
                        .thenComparing(SeriesGameRow::id))
                .toList();
        return List.of(
                economyGap(series, sorted, rowsByGame, playedGames, link),
                playerStandout(sorted, rowsByGame, link));
    }

    /** The two teams' combined gold per minute, game by game. */
    static RuleResult economyGap(
            PublicSeriesAnalytics.Series series,
            List<SeriesGameRow> games,
            Map<UUID, List<SeriesPlayerRow>> rowsByGame,
            int playedGames,
            InsightFeed.Link link
    ) {
        TeamRef teamA = series.teamA();
        TeamRef teamB = series.teamB();
        if (teamA == null || teamB == null || teamA.id() == null || teamB.id() == null) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(ECONOMY_GAP,
                    InsightFeed.NotEvaluatedReason.NO_ELIGIBLE_SUBJECT,
                    "The economy comparison needs both teams of the series.", games.size(), MINIMUM));
        }
        List<Double> teamAGold = new ArrayList<>();
        List<Double> teamBGold = new ArrayList<>();
        List<SeriesGameRow> counted = new ArrayList<>();
        for (SeriesGameRow game : games) {
            Double a = teamGold(rowsByGame.get(game.id()), teamA.id());
            Double b = teamGold(rowsByGame.get(game.id()), teamB.id());
            if (a != null && b != null) {
                teamAGold.add(a);
                teamBGold.add(b);
                counted.add(game);
            }
        }
        if (counted.size() < MINIMUM) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(ECONOMY_GAP,
                    InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES,
                    "The economy comparison needs at least " + MINIMUM
                            + " imported games with gold per minute for all ten players.",
                    counted.size(), MINIMUM));
        }

        boolean teamAAhead = InsightStatistics.mean(teamAGold) >= InsightStatistics.mean(teamBGold);
        TeamRef ahead = teamAAhead ? teamA : teamB;
        TeamRef behind = teamAAhead ? teamB : teamA;
        Comparison comparison = teamAAhead
                ? InsightStatistics.paired(teamAGold, teamBGold)
                : InsightStatistics.paired(teamBGold, teamAGold);
        InsightCandidate candidate = new InsightCandidate(
                ECONOMY_GAP,
                new InsightFeed.Subject(InsightFeed.SubjectType.TEAM, ahead.id(), ahead.name(), ahead.slug(),
                        ahead.logoUrl()),
                ahead.id().toString(),
                Measure.TEAM_GPM,
                comparison,
                counted.size(),
                counted.size(),
                Math.max(playedGames, counted.size()),
                counted.size(),
                null,
                MINIMUM,
                FULL,
                300,
                1,
                name(ahead) + "'s players earned " + Measure.TEAM_GPM.format(comparison.subject())
                        + " gold per minute combined on average over " + InsightRules.games(counted.size())
                        + ", compared with " + Measure.TEAM_GPM.format(comparison.baseline()) + " for "
                        + name(behind) + ".",
                InsightRules.window(counted, SeriesGameRow::startedAt),
                name(behind) + " in the same games",
                null,
                null,
                link);
        return new RuleResult(List.of(candidate), List.of());
    }

    /** Each linked player's KDA against the other nine players of the same games. */
    static RuleResult playerStandout(
            List<SeriesGameRow> games,
            Map<UUID, List<SeriesPlayerRow>> rowsByGame,
            InsightFeed.Link link
    ) {
        Map<UUID, List<SeriesPlayerRow>> byPlayer = new LinkedHashMap<>();
        for (SeriesGameRow game : games) {
            for (SeriesPlayerRow row : rowsByGame.getOrDefault(game.id(), List.of())) {
                if (row.player() != null && row.player().profileId() != null) {
                    byPlayer.computeIfAbsent(row.player().profileId(), ignored -> new ArrayList<>()).add(row);
                }
            }
        }
        List<UUID> eligible = byPlayer.entrySet().stream()
                .filter(entry -> entry.getValue().size() >= MINIMUM)
                .map(Map.Entry::getKey)
                .sorted(Comparator.naturalOrder())
                .toList();
        if (eligible.isEmpty()) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(PLAYER_STANDOUT,
                    games.size() < MINIMUM
                            ? InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES
                            : InsightFeed.NotEvaluatedReason.NO_ELIGIBLE_SUBJECT,
                    "Player comparisons need a linked player in at least " + MINIMUM + " imported games.",
                    games.size(), MINIMUM));
        }

        List<InsightCandidate> candidates = new ArrayList<>();
        for (UUID profileId : eligible) {
            List<SeriesPlayerRow> own = byPlayer.get(profileId);
            List<SeriesPlayerRow> others = new ArrayList<>();
            List<SeriesGameRow> played = new ArrayList<>();
            for (SeriesPlayerRow row : own) {
                rowsByGame.get(row.gameId()).stream()
                        .filter(other -> other != row)
                        .forEach(others::add);
                games.stream().filter(game -> game.id().equals(row.gameId())).findFirst().ifPresent(played::add);
            }
            String name = own.get(0).player().name() == null ? "This player" : own.get(0).player().name();
            Frame frame = new Frame(PLAYER_STANDOUT,
                    new InsightFeed.Subject(InsightFeed.SubjectType.PLAYER, profileId, own.get(0).player().name(),
                            null, null),
                    profileId.toString(), MINIMUM, FULL, eligible.size(), null,
                    InsightRules.window(played, SeriesGameRow::startedAt),
                    "The other players in the same games",
                    null,
                    link);
            InsightCandidate candidate = InsightRules.compare(frame, Measure.KDA, 2.0, own, others,
                    MatchInsightRules::kda,
                    groups -> name + " averaged a KDA of " + Measure.KDA.format(groups.comparison().subject())
                            + " over " + InsightRules.games(groups.games()) + ", compared with "
                            + Measure.KDA.format(groups.comparison().baseline())
                            + " for the other players in those games.");
            // Only a player who stands out above the others; a public feed does not single out a weak game.
            if (candidate != null && candidate.comparison().delta() > 0) {
                candidates.add(candidate);
            }
        }
        return new RuleResult(candidates, List.of());
    }

    private static Double teamGold(List<SeriesPlayerRow> rows, UUID teamId) {
        if (rows == null) {
            return null;
        }
        List<SeriesPlayerRow> team = rows.stream().filter(row -> teamId.equals(row.teamId())).toList();
        if (team.size() != TEAM_ROWS || team.stream().anyMatch(row -> row.gpm() == null)) {
            return null;
        }
        return team.stream().mapToDouble(SeriesPlayerRow::gpm).sum();
    }

    private static Double kda(SeriesPlayerRow row) {
        if (row.kills() == null || row.deaths() == null || row.assists() == null) {
            return null;
        }
        return InsightRules.kda(row.kills(), row.deaths(), row.assists());
    }

    private static String name(TeamRef team) {
        return team.name() == null ? "This team" : team.name();
    }
}

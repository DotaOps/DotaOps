package si.um.feri.dotaops.backend.analytics.insight;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.Function;

import si.um.feri.dotaops.backend.analytics.domain.TeamGameFact;
import si.um.feri.dotaops.backend.analytics.domain.TeamPlayerFact;
import si.um.feri.dotaops.backend.analytics.insight.InsightCandidate.Measure;
import si.um.feri.dotaops.backend.analytics.insight.InsightEngine.RuleResult;
import si.um.feri.dotaops.backend.analytics.insight.InsightRules.Frame;

/**
 * The team rules (docs/reference/insights.md): the team's application-linked games with a winner and all ten player rows, in the
 * time range, the same games as Team Analytics. Standalone games never count.
 */
public final class TeamInsightRules {

    public static final InsightFeed.Rule RECENT_FORM = new InsightFeed.Rule("team.recent-form", 1);
    public static final InsightFeed.Rule DURATION_SPLIT = new InsightFeed.Rule("team.duration-split", 1);

    static final int FORM_WINDOW = 15;
    static final int MINIMUM = 5;
    static final int FULL = 15;
    /** Games of at least this length are long ones. */
    static final int LONG_GAME_SECONDS = 40 * 60;

    private static final Comparator<TeamGameFact> NEWEST_FIRST = Comparator
            .comparing(TeamGameFact::playedAt, Comparator.nullsLast(Comparator.reverseOrder()))
            .thenComparing(TeamGameFact::matchGameId, Comparator.reverseOrder());

    private TeamInsightRules() {
    }

    /** {@code games} are the eligible games; {@code rows} the team's player rows in them. */
    public static List<RuleResult> evaluate(InsightFeed.Subject team, List<TeamGameFact> games,
            List<TeamPlayerFact> rows) {
        Map<UUID, List<TeamPlayerFact>> rowsByGame = new HashMap<>();
        for (TeamPlayerFact row : rows) {
            rowsByGame.computeIfAbsent(row.matchGameId(), ignored -> new ArrayList<>()).add(row);
        }
        List<TeamGameFact> sorted = games.stream().sorted(NEWEST_FIRST).toList();
        return List.of(recentForm(team, sorted, rowsByGame), durationSplit(team, sorted));
    }

    static RuleResult recentForm(InsightFeed.Subject team, List<TeamGameFact> games,
            Map<UUID, List<TeamPlayerFact>> rowsByGame) {
        List<TeamGameFact> timed = games.stream().filter(game -> game.playedAt() != null).toList();
        int window = Math.min(FORM_WINDOW, timed.size() / 2);
        if (window < MINIMUM) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(RECENT_FORM,
                    InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES,
                    "Recent form compares the team's last games with the games before them and needs at least "
                            + 2 * MINIMUM + " complete games.",
                    timed.size(), 2 * MINIMUM));
        }
        List<TeamGameFact> recent = timed.subList(0, window);
        List<TeamGameFact> previous = timed.subList(window, 2 * window);
        Frame frame = frame(team, RECENT_FORM, 3,
                InsightRules.window(recent, TeamGameFact::playedAt),
                "The team's " + window + " games before them",
                InsightRules.window(previous, TeamGameFact::playedAt));

        List<InsightCandidate> candidates = new ArrayList<>();
        add(candidates, InsightRules.compare(frame, Measure.WIN_RATE, 0.15, recent, previous,
                game -> InsightRules.win(game.won()),
                groups -> team.name() + " won " + groups.wins() + " of its last " + groups.games() + " games ("
                        + InsightRules.percent(groups.comparison().subject()) + "), compared with "
                        + InsightRules.percent(groups.comparison().baseline()) + " in the "
                        + InsightRules.games(groups.baselineGames()) + " before them."));
        add(candidates, total(team, frame, Measure.KILLS, recent, previous, rowsByGame, TeamPlayerFact::kills,
                "kills"));
        add(candidates, total(team, frame, Measure.DEATHS, recent, previous, rowsByGame, TeamPlayerFact::deaths,
                "deaths"));
        return new RuleResult(candidates, List.of());
    }

    private static InsightCandidate total(
            InsightFeed.Subject team,
            Frame frame,
            Measure measure,
            List<TeamGameFact> recent,
            List<TeamGameFact> previous,
            Map<UUID, List<TeamPlayerFact>> rowsByGame,
            Function<TeamPlayerFact, Integer> value,
            String noun
    ) {
        Function<TeamGameFact, Double> perGame = game -> {
            List<TeamPlayerFact> rows = rowsByGame.get(game.matchGameId());
            return rows == null || rows.isEmpty()
                    ? null
                    : rows.stream().mapToDouble(row -> value.apply(row)).sum();
        };
        return InsightRules.compare(frame, measure, 4.0, recent, previous, perGame,
                groups -> team.name() + " averaged " + measure.format(groups.comparison().subject()) + " " + noun
                        + " per game over its last " + InsightRules.games(groups.games()) + ", compared with "
                        + measure.format(groups.comparison().baseline()) + " in the "
                        + InsightRules.games(groups.baselineGames()) + " before them.");
    }

    /** Win rate in long games against shorter ones. */
    static RuleResult durationSplit(InsightFeed.Subject team, List<TeamGameFact> games) {
        List<TeamGameFact> longGames = games.stream()
                .filter(game -> game.durationSeconds() != null && game.durationSeconds() >= LONG_GAME_SECONDS)
                .toList();
        List<TeamGameFact> shortGames = games.stream()
                .filter(game -> game.durationSeconds() != null && game.durationSeconds() < LONG_GAME_SECONDS)
                .toList();
        if (longGames.size() < MINIMUM || shortGames.size() < MINIMUM) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(DURATION_SPLIT,
                    InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES,
                    "The duration split needs " + MINIMUM + " games of 40 minutes or longer and " + MINIMUM
                            + " shorter games.",
                    Math.min(longGames.size(), shortGames.size()), MINIMUM));
        }
        Frame frame = frame(team, DURATION_SPLIT, 1,
                InsightRules.window(longGames, TeamGameFact::playedAt),
                "The team's games shorter than 40 minutes",
                InsightRules.window(shortGames, TeamGameFact::playedAt));
        InsightCandidate candidate = InsightRules.compare(frame, Measure.WIN_RATE, 0.15, longGames, shortGames,
                game -> InsightRules.win(game.won()),
                groups -> team.name() + " won " + groups.wins() + " of " + InsightRules.games(groups.games())
                        + " that lasted 40 minutes or longer (" + InsightRules.percent(groups.comparison().subject())
                        + "), compared with " + InsightRules.percent(groups.comparison().baseline()) + " of its "
                        + groups.baselineGames() + " shorter games.");
        return new RuleResult(candidate == null ? List.of() : List.of(candidate.withGamesInScope(games.size())),
                List.of());
    }

    private static Frame frame(InsightFeed.Subject team, InsightFeed.Rule rule, int comparisons,
            InsightFeed.Window window, String baselineLabel, InsightFeed.Window baselineWindow) {
        return new Frame(rule, team, team.id().toString(), MINIMUM, FULL, comparisons, null, window, baselineLabel,
                baselineWindow, new InsightFeed.Link(InsightFeed.LinkTarget.TEAM_ANALYTICS, team.id(), team.slug()));
    }

    private static void add(List<InsightCandidate> candidates, InsightCandidate candidate) {
        if (candidate != null) {
            candidates.add(candidate);
        }
    }
}

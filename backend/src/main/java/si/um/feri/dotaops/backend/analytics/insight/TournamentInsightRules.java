package si.um.feri.dotaops.backend.analytics.insight;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.insight.InsightCandidate.Measure;
import si.um.feri.dotaops.backend.analytics.insight.InsightEngine.RuleResult;
import si.um.feri.dotaops.backend.analytics.insight.InsightStatistics.Comparison;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.GameRow;
import si.um.feri.dotaops.backend.analytics.repository.PublicTournamentAnalyticsRepository.PlayerRow;

/**
 * The tournament rules (docs/reference/insights.md): the imported games of a public tournament under the tab's filters, the same
 * selection as Tournament Analytics. The completeness factor is the share of the played games in scope that are
 * imported.
 */
public final class TournamentInsightRules {

    public static final InsightFeed.Rule SIDE_BALANCE = new InsightFeed.Rule("tournament.side-balance", 1);
    public static final InsightFeed.Rule HERO_WIN_RATE = new InsightFeed.Rule("tournament.hero-win-rate", 1);

    static final int SIDE_MINIMUM = 10;
    static final int SIDE_FULL = 40;
    static final int HERO_MINIMUM = 5;
    static final int HERO_FULL = 20;
    static final String RADIANT = "RADIANT";
    static final String DIRE = "DIRE";
    private static final String EVEN = "An even 50%";

    private TournamentInsightRules() {
    }

    /**
     * {@code sample} are the imported games in scope, {@code playedGames} all played games in scope and
     * {@code rowsByGame} the counted player rows.
     */
    public static List<RuleResult> evaluate(
            InsightFeed.Link link,
            List<GameRow> sample,
            Map<UUID, List<PlayerRow>> rowsByGame,
            int playedGames
    ) {
        return List.of(sideBalance(link, sample, playedGames), heroWinRate(sample, rowsByGame, playedGames));
    }

    static RuleResult sideBalance(InsightFeed.Link link, List<GameRow> sample, int playedGames) {
        List<GameRow> decided = sample.stream()
                .filter(game -> RADIANT.equals(game.winnerSide()) || DIRE.equals(game.winnerSide()))
                .toList();
        if (decided.size() < SIDE_MINIMUM) {
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(SIDE_BALANCE,
                    InsightFeed.NotEvaluatedReason.NOT_ENOUGH_GAMES,
                    "Side balance needs at least " + SIDE_MINIMUM + " imported games with a winner.",
                    decided.size(), SIDE_MINIMUM));
        }
        int radiant = (int) decided.stream().filter(game -> RADIANT.equals(game.winnerSide())).count();
        boolean radiantAhead = radiant * 2 >= decided.size();
        int wins = radiantAhead ? radiant : decided.size() - radiant;
        String side = radiantAhead ? "Radiant" : "Dire";
        Comparison comparison = InsightStatistics.oneProportion(wins, decided.size(), 0.5);
        InsightCandidate candidate = new InsightCandidate(
                SIDE_BALANCE,
                new InsightFeed.Subject(InsightFeed.SubjectType.SIDE, null, side, side.toLowerCase(), null),
                side.toLowerCase(),
                Measure.WIN_RATE,
                comparison,
                decided.size(),
                null,
                playedGames,
                sample.size(),
                null,
                SIDE_MINIMUM,
                SIDE_FULL,
                0.08,
                1,
                side + " won " + wins + " of " + decided.size() + " imported games ("
                        + InsightRules.percent(comparison.subject()) + "), compared with an even 50%.",
                InsightRules.window(decided, GameRow::playedAt),
                EVEN,
                null,
                null,
                link);
        return new RuleResult(List.of(candidate), List.of());
    }

    static RuleResult heroWinRate(List<GameRow> sample, Map<UUID, List<PlayerRow>> rowsByGame, int playedGames) {
        Map<UUID, List<PlayerRow>> picksByHero = new LinkedHashMap<>();
        Map<UUID, List<GameRow>> gamesByHero = new LinkedHashMap<>();
        for (GameRow game : sample) {
            for (PlayerRow row : rowsByGame.getOrDefault(game.id(), List.of())) {
                if (row.hero() == null || row.hero().id() == null || row.won() == null) {
                    continue;
                }
                picksByHero.computeIfAbsent(row.hero().id(), ignored -> new ArrayList<>()).add(row);
                gamesByHero.computeIfAbsent(row.hero().id(), ignored -> new ArrayList<>()).add(game);
            }
        }
        List<UUID> eligible = picksByHero.entrySet().stream()
                .filter(entry -> entry.getValue().size() >= HERO_MINIMUM)
                .map(Map.Entry::getKey)
                .sorted(Comparator.naturalOrder())
                .toList();
        if (eligible.isEmpty()) {
            int most = picksByHero.values().stream().mapToInt(List::size).max().orElse(0);
            return RuleResult.notEvaluated(new InsightFeed.NotEvaluated(HERO_WIN_RATE,
                    InsightFeed.NotEvaluatedReason.NO_ELIGIBLE_SUBJECT,
                    "Hero win rates need a hero picked in at least " + HERO_MINIMUM + " imported games.",
                    most, HERO_MINIMUM));
        }

        List<InsightCandidate> candidates = new ArrayList<>();
        for (UUID heroId : eligible) {
            List<PlayerRow> picks = picksByHero.get(heroId);
            HeroRef hero = picks.get(0).hero();
            int wins = (int) picks.stream().filter(row -> Boolean.TRUE.equals(row.won())).count();
            Comparison comparison = InsightStatistics.oneProportion(wins, picks.size(), 0.5);
            String name = hero.name() == null ? "This hero" : hero.name();
            candidates.add(new InsightCandidate(
                    HERO_WIN_RATE,
                    new InsightFeed.Subject(InsightFeed.SubjectType.HERO, hero.id(), hero.name(), hero.slug(),
                            hero.iconUrl()),
                    hero.id().toString(),
                    Measure.WIN_RATE,
                    comparison,
                    picks.size(),
                    null,
                    playedGames,
                    sample.size(),
                    null,
                    HERO_MINIMUM,
                    HERO_FULL,
                    0.20,
                    eligible.size(),
                    name + " won " + wins + " of the " + picks.size() + " imported games it was picked in ("
                            + InsightRules.percent(comparison.subject()) + "), compared with an even 50%.",
                    InsightRules.window(gamesByHero.get(heroId), GameRow::playedAt),
                    EVEN,
                    null,
                    null,
                    new InsightFeed.Link(InsightFeed.LinkTarget.HERO_PAGE, hero.id(), hero.slug())));
        }
        return new RuleResult(candidates, List.of());
    }
}

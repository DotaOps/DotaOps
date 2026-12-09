package si.um.feri.dotaops.backend.analytics.domain;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.AbilityRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.HeroRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.ItemRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PatchRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.PlayerRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TeamRef;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameRefs.TournamentRef;

/**
 * One public game for the game page ({@code docs/reference/public-analytics-api.md} section 12). {@code state} is {@code FULL}
 * when the game has the V42 data, else {@code PARTIAL}; sections without data are null, never zero.
 */
public record PublicGameDetail(
        String dotaMatchId,
        Integer gameNumber,
        OffsetDateTime startedAt,
        Integer durationSeconds,
        PatchRef patch,
        boolean parsed,
        String state,
        TournamentRef tournament,
        Series series,
        Side radiant,
        Side dire,
        String winnerSide,
        Integer firstBloodSeconds,
        List<DraftEntry> draft,
        List<Player> players,
        List<Objective> objectives,
        Timeline timeline,
        Laning laning
) {

    public static final String STATE_FULL = "FULL";
    public static final String STATE_PARTIAL = "PARTIAL";

    public PublicGameDetail withTimeline(Timeline newTimeline) {
        return new PublicGameDetail(dotaMatchId, gameNumber, startedAt, durationSeconds, patch, parsed, state,
                tournament, series, radiant, dire, winnerSide, firstBloodSeconds, draft, players, objectives,
                newTimeline, laning);
    }

    /** The series with every game of it that is not cancelled; a game without a page has no Dota match id here. */
    public record Series(
            UUID id,
            String stageName,
            String roundName,
            Integer roundNumber,
            Integer seriesNumber,
            Integer bestOf,
            List<SeriesGame> games
    ) {
    }

    public record SeriesGame(Integer gameNumber, String dotaMatchId, String winnerSide, boolean current) {
    }

    public record Side(TeamRef team, Integer score) {
    }

    public record DraftEntry(int order, boolean isPick, String side, Integer dotaHeroId, HeroRef hero) {
    }

    /** {@code building} is the building key for towers, barracks and ancients, else null. */
    public record Objective(int timeSeconds, String objective, String side, Integer playerSlot, String building) {
    }

    public record Player(
            int slot,
            String side,
            HeroRef hero,
            PlayerRef player,
            UUID teamId,
            Boolean won,
            Integer position,
            String positionConfidence,
            Integer lane,
            String laneRole,
            Boolean isRoaming,
            Integer level,
            Integer kills,
            Integer deaths,
            Integer assists,
            Integer lastHits,
            Integer denies,
            Integer gpm,
            Integer xpm,
            Integer netWorth,
            Integer heroDamage,
            Integer towerDamage,
            Integer healing,
            Items items,
            Vision vision,
            PlayerLaning laning,
            Build build
    ) {
    }

    /** Final items: six main slots and three backpack slots (null for an empty slot) and the neutral item. */
    public record Items(List<ItemRef> main, List<ItemRef> backpack, ItemRef neutral) {
    }

    public record Vision(
            Integer observersPlaced,
            Integer sentriesPlaced,
            Integer observersKilled,
            Integer sentriesKilled,
            Integer campsStacked,
            BigDecimal stunSeconds,
            BigDecimal teamfightParticipation,
            Integer towerKills,
            Integer roshanKills,
            Boolean firstbloodClaimed
    ) {
    }

    public record PlayerLaning(
            Integer gold5,
            Integer gold10,
            Integer xp10,
            Integer lastHits10,
            Integer denies10,
            Integer kills10,
            Integer deaths10,
            Integer laneEfficiencyPct,
            BigDecimal heroAvgGold10,
            BigDecimal gold10VsHeroAvg,
            BigDecimal heroAvgLastHits10,
            BigDecimal lastHits10VsHeroAvg
    ) {
    }

    public record Build(List<Purchase> purchases, List<SkillUpgrade> skillOrder) {
    }

    public record Purchase(int timeSeconds, ItemRef item) {
    }

    public record SkillUpgrade(int level, AbilityRef ability) {
    }

    public record Laning(List<Lane> lanes, List<Integer> unlaned) {
    }

    /** One map lane: each side's slots, gold and XP at minute 10 summed, Radiant minus Dire, and the verdict. */
    public record Lane(
            String lane,
            List<Integer> radiantSlots,
            List<Integer> direSlots,
            Integer radiantGold10,
            Integer direGold10,
            Integer goldDiff10,
            Integer radiantXp10,
            Integer direXp10,
            Integer xpDiff10,
            String verdict
    ) {
    }

    /** {@code winProbability} is null when either lead array is empty (section 20). */
    public record Timeline(
            List<Integer> radiantGoldAdv,
            List<Integer> radiantXpAdv,
            List<Kill> kills,
            List<Teamfight> teamfights,
            WinProbability winProbability
    ) {

        public Timeline withWinProbability(WinProbability line) {
            return new Timeline(radiantGoldAdv, radiantXpAdv, kills, teamfights, line);
        }
    }

    /** Radiant's estimated chance to win at each minute from the horn, 0 to 100 (section 20). */
    public record WinProbability(String modelVersion, List<BigDecimal> radiant) {
    }

    public record Kill(int timeSeconds, int killerSlot, Integer victimSlot) {
    }

    public record Teamfight(
            int startSeconds,
            int endSeconds,
            Integer lastDeathSeconds,
            int deaths,
            Integer radiantGoldDelta,
            Integer direGoldDelta,
            Integer radiantXpDelta,
            Integer direXpDelta
    ) {
    }
}

package si.um.feri.dotaops.backend.analytics.domain;

import java.util.List;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Lane;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Laning;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameLaning.Entry;

import static org.assertj.core.api.Assertions.assertThat;

class PublicGameLaningTest {

    @Test
    void cardsFollowTheMapLanesAndListTheRestApart() {
        Laning laning = PublicGameLaning.of(List.of(
                new Entry(0, 1, false, 4000, 4500),
                new Entry(1, 2, false, 4500, 5000),
                new Entry(2, 3, false, 3500, 4000),
                new Entry(3, 3, false, 2000, 2500),
                new Entry(4, 1, true, 1500, 2000),
                new Entry(128, 1, false, 3000, 3500),
                new Entry(129, 2, false, 4400, 4800),
                new Entry(130, 3, false, 3700, 4100),
                new Entry(131, 3, false, 2100, 2600),
                new Entry(132, 4, false, 2500, 3000)));

        assertThat(laning.lanes()).extracting(Lane::lane).containsExactly("TOP", "MID", "BOT");
        Lane top = laning.lanes().get(0);
        assertThat(top.radiantSlots()).containsExactly(2, 3);
        assertThat(top.direSlots()).containsExactly(130, 131);
        assertThat(top.radiantGold10()).isEqualTo(5500);
        assertThat(top.direGold10()).isEqualTo(5800);
        assertThat(top.goldDiff10()).isEqualTo(-300);
        assertThat(top.xpDiff10()).isEqualTo(-200);
        assertThat(top.verdict()).isEqualTo("EVEN");
        // Bot: the roamer in slot 4 is not part of the lane, so it is 1v1 and 1,000 gold apart.
        Lane bot = laning.lanes().get(2);
        assertThat(bot.radiantSlots()).containsExactly(0);
        assertThat(bot.goldDiff10()).isEqualTo(1000);
        assertThat(bot.verdict()).isEqualTo("RADIANT");
        assertThat(laning.unlaned()).containsExactly(4, 132);
    }

    @Test
    void verdictNeedsEqualSidesAndScalesWithTheirSize() {
        assertThat(PublicGameLaning.verdict(1, 1, 499)).isEqualTo("EVEN");
        assertThat(PublicGameLaning.verdict(1, 1, 500)).isEqualTo("RADIANT");
        assertThat(PublicGameLaning.verdict(1, 1, -500)).isEqualTo("DIRE");
        assertThat(PublicGameLaning.verdict(2, 2, 999)).isEqualTo("EVEN");
        assertThat(PublicGameLaning.verdict(2, 2, -1000)).isEqualTo("DIRE");
        assertThat(PublicGameLaning.verdict(3, 3, 1499)).isEqualTo("EVEN");
        // Uneven, one-sided or unknown lanes get no verdict.
        assertThat(PublicGameLaning.verdict(2, 1, 5000)).isNull();
        assertThat(PublicGameLaning.verdict(1, 0, 5000)).isNull();
        assertThat(PublicGameLaning.verdict(1, 1, null)).isNull();
    }

    @Test
    void aMissingValueLeavesItsSideAndTheDifferenceUnknown() {
        Laning laning = PublicGameLaning.of(List.of(
                new Entry(0, 2, false, 4000, null),
                new Entry(128, 2, null, null, 4000),
                new Entry(1, 3, false, 3000, 3000),
                new Entry(2, null, false, 3000, 3000)));

        Lane mid = laning.lanes().get(1);
        assertThat(mid.lane()).isEqualTo("MID");
        assertThat(mid.radiantGold10()).isEqualTo(4000);
        assertThat(mid.direGold10()).isNull();
        assertThat(mid.goldDiff10()).isNull();
        assertThat(mid.radiantXp10()).isNull();
        assertThat(mid.direXp10()).isEqualTo(4000);
        assertThat(mid.xpDiff10()).isNull();
        assertThat(mid.verdict()).isNull();
        // A lane with players of one side only: listed, no Dire numbers, no verdict.
        Lane top = laning.lanes().get(0);
        assertThat(top.lane()).isEqualTo("TOP");
        assertThat(top.direSlots()).isEmpty();
        assertThat(top.direGold10()).isNull();
        assertThat(top.verdict()).isNull();
        assertThat(laning.lanes()).extracting(Lane::lane).doesNotContain("BOT");
        assertThat(laning.unlaned()).containsExactly(2);
    }
}

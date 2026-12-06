package si.um.feri.dotaops.backend.tournament.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PublicTournamentVisibilityTest {

    @Test
    void conditionRequiresThePublicFlagAndAPublicStatus() {
        assertThat(PublicTournamentVisibility.sqlCondition("t"))
                .isEqualTo("(t.is_public = true and t.status in ('registration', 'published', 'live', 'finished'))");
    }

    @Test
    void statusListFollowsTheTournamentStatusRule() {
        String condition = PublicTournamentVisibility.sqlCondition("t");

        for (TournamentStatus status : TournamentStatus.values()) {
            assertThat(condition.contains("'" + status.databaseValue() + "'"))
                    .as(status.databaseValue())
                    .isEqualTo(status.isPublicVisible());
        }
    }

    @Test
    void rejectsSomethingThatIsNotATableAlias() {
        assertThatThrownBy(() -> PublicTournamentVisibility.sqlCondition("t; drop table x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PublicTournamentVisibility.sqlCondition(null))
                .isInstanceOf(IllegalArgumentException.class);
    }
}

package si.um.feri.dotaops.backend.replay;

import java.io.IOException;
import java.time.OffsetDateTime;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class ReplayManifestTest {

    private static final String MANIFEST = """
            {
              "season_id": "2026",
              "dataset": "replay:2026:v1",
              "events": [{
                "league_id": 19719,
                "name": "The International 2026",
                "load_order": 1,
                "starts_at": "2026-08-13T03:03:26+00:00",
                "teams": [{"opendota_team_id": 1, "name": "One", "tag": "ONE", "logo_url": null},
                          {"opendota_team_id": 2, "name": "Two", "tag": "", "logo_url": "https://example.test/2.png"}],
                "series": [
                  {"key": "s10", "series_id": 10, "best_of": 3, "team_ids": [1, 2], "score": {"1": 2, "2": 1},
                   "winner_team_id": 1, "draw": false, "stage": "Group stage", "round_number": 1,
                   "round_name": "Group A, opening match", "group": "Group A", "bracket_section": "upper",
                   "games": [{"match_id": 100, "game_number": 1, "start_time": "2026-08-13T03:03:26+00:00",
                              "duration": 1800, "radiant_team_id": 1, "dire_team_id": 2, "radiant_win": false}]},
                  {"key": "s11", "series_id": 11, "best_of": 3, "team_ids": [1, 2], "score": {"1": 1, "2": 0},
                   "winner_team_id": 1, "draw": false, "bracket_section": "lower",
                   "sources": {"1": {"type": "winner", "series": "s10"}}, "games": []}
                ],
                "rosters": {"1": [{"account_id": 5, "games": 3, "role": "starter"},
                                  {"account_id": 6, "games": 0, "role": "substitute"}]},
                "groups": [{"name": "Group A", "stage": "Group stage", "format": "gsl", "sort_order": 1,
                            "team_ids": [1, 2]}],
                "problems": ["series s11 is incomplete"]
              }],
              "players": {"5": "five", "6": "six"},
              "memberships": [{"opendota_team_id": 1, "account_id": 5, "joined_at": "2026-08-13T03:03:26+00:00",
                               "left_at": null, "events": [19719]}]
            }
            """;

    @Test
    void readsTheFieldsTheReplayUses() throws IOException {
        ReplayManifest manifest = ReplayManifest.parse(MANIFEST);

        assertThat(manifest.dataset()).isEqualTo("replay:2026:v1");
        assertThat(manifest.players()).containsEntry(5L, "five");
        ReplayManifest.Event event = manifest.events().getFirst();
        assertThat(event.leagueId()).isEqualTo(19719L);
        assertThat(event.teams().get(1).tag()).as("blank tag becomes null").isNull();
        assertThat(event.rosters().get(1L)).extracting(ReplayManifest.RosterEntry::starter).containsExactly(true, false);
        assertThat(manifest.memberships().getFirst().leftAt()).isNull();

        ReplayManifest.Series decided = event.series().getFirst();
        assertThat(decided.scoreOf(1L)).isEqualTo(2);
        assertThat(decided.scoreOf(3L)).isZero();
        assertThat(decided.incomplete()).isFalse();
        assertThat(decided.decidedWinnerTeamId()).isEqualTo(1L);
        ReplayManifest.Game game = decided.games().getFirst();
        assertThat(game.winnerTeamId()).isEqualTo(2L);
        assertThat(game.endTime()).isEqualTo(OffsetDateTime.parse("2026-08-13T03:33:26+00:00"));

        ReplayManifest.Series undecided = event.series().get(1);
        assertThat(undecided.incomplete()).as("1-0 in a Bo3, even with a winner named").isTrue();
        assertThat(undecided.decidedWinnerTeamId()).isNull();
        assertThat(event.series().get(1).stage()).as("missing stage defaults").isEqualTo("Main event");
        assertThat(decided.sources()).isEmpty();
        assertThat(undecided.bracketSection()).isEqualTo("lower");
        assertThat(undecided.sources()).containsExactly(
                java.util.Map.entry(1L, new ReplayManifest.Source("winner", "s10")));
    }

    @Test
    void readsTheGroupsOfAGroupStage() throws IOException {
        ReplayManifest.Event event = ReplayManifest.parse(MANIFEST).events().getFirst();

        assertThat(event.groups()).containsExactly(
                new ReplayManifest.Group("Group A", "Group stage", "gsl", 1, java.util.List.of(1L, 2L)));
        assertThat(event.series().getFirst().group()).isEqualTo("Group A");
        assertThat(event.series().getFirst().bracketSection()).as("a GSL group is a small bracket").isEqualTo("upper");
        assertThat(event.series().get(1).group()).as("no group outside a group stage").isNull();
    }

    @Test
    void readsAnEventWithoutGroups() throws IOException {
        ReplayManifest manifest = ReplayManifest.parse(MANIFEST.replace("\"groups\":", "\"unused\":"));

        assertThat(manifest.events().getFirst().groups()).isEmpty();
    }

    @Test
    void rejectsAnUnknownGroupFormat() {
        String manifest = MANIFEST.replace("\"format\": \"gsl\"", "\"format\": \"league\"");

        assertThatThrownBy(() -> ReplayManifest.parse(manifest))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("league");
    }

    @Test
    void rejectsAnUnknownSlotSource() {
        String manifest = MANIFEST.replace("\"type\": \"winner\"", "\"type\": \"seed\"");

        assertThatThrownBy(() -> ReplayManifest.parse(manifest))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("seed");
    }

    @Test
    void rejectsAManifestWithoutItsDataset() {
        assertThatThrownBy(() -> ReplayManifest.parse("{\"season_id\": \"2026\", \"events\": []}"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("dataset");
    }
}

package si.um.feri.dotaops.backend.opendota.service;

import java.math.BigDecimal;
import java.net.URISyntaxException;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;

import si.um.feri.dotaops.backend.config.properties.IntegrationHttpProperties;
import si.um.feri.dotaops.backend.config.properties.OpenDotaProperties;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.DraftEntry;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Objective;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.PlayerMetrics;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawPlayerResponse;

import static org.assertj.core.api.Assertions.assertThat;

class AdvancedMetricsExtractorTest {

    private static final long TI_GRAND_FINAL_GAME = 8960991322L;

    private final ObjectMapper objectMapper = new ObjectMapper();
    private final OpenDotaClient client = client();
    private final AdvancedMetricsExtractor extractor = new AdvancedMetricsExtractor(objectMapper);

    @Test
    void parsedProGameGetsPositionsLaningVisionFightsDraftAndObjectives() {
        OpenDotaRawMatchResponse match = new CachedMatchPayloadSource(fixtures(), client)
                .fetch(TI_GRAND_FINAL_GAME)
                .match();

        AdvancedMatchData advanced = extractor.extract(match);

        assertThat(advanced.parseVersion()).isEqualTo(22);
        assertThat(advanced.firstBloodSeconds()).isEqualTo(79);
        for (int[] side : new int[][] {{0, 1, 2, 3, 4}, {128, 129, 130, 131, 132}}) {
            Set<Integer> positions = java.util.Arrays.stream(side)
                    .mapToObj(slot -> advanced.player(slot).position())
                    .collect(Collectors.toSet());
            assertThat(positions).as("one player per position").containsExactlyInAnyOrder(1, 2, 3, 4, 5);
        }
        PlayerMetrics first = advanced.player(0);
        assertThat(first.laneRole()).isEqualTo("safe");
        assertThat(first.lane()).isEqualTo(1);
        assertThat(first.lastHits10()).isNotNull().isNotNegative();
        assertThat(first.gold10()).isPositive();
        assertThat(first.teamfightParticipation()).isBetween(BigDecimal.ZERO, BigDecimal.ONE);
        assertThat(first.campsStacked()).isEqualTo(1);
        assertThat(first.towerKills()).isEqualTo(2);
        assertThat(first.benchmarksJson()).contains("\"gold_per_min\"").contains("\"pct\"");

        Set<Integer> pickedByPlayers = match.players().stream()
                .map(OpenDotaRawPlayerResponse::heroId)
                .collect(Collectors.toSet());
        assertThat(advanced.draft()).filteredOn(DraftEntry::pick)
                .extracting(DraftEntry::dotaHeroId)
                .containsExactlyInAnyOrderElementsOf(pickedByPlayers);
        assertThat(advanced.draft()).filteredOn(entry -> !entry.pick()).isNotEmpty();
        assertThat(advanced.draft()).extracting(DraftEntry::order).isSorted();

        assertThat(advanced.objectives()).extracting(Objective::objective)
                .contains("first_blood", "tower", "roshan", "aegis");
        assertThat(advanced.objectives()).extracting(Objective::seq).isSorted().doesNotHaveDuplicates();
        Objective tower = advanced.objectives().stream()
                .filter(objective -> "npc_dota_badguys_tower1_mid".equals(objective.detail()))
                .findFirst()
                .orElseThrow();
        assertThat(tower.teamSide()).as("a Dire tower is gained by Radiant").isEqualTo("RADIANT");
        assertThat(advanced.objectives()).filteredOn(objective -> objective.objective().equals("first_blood"))
                .singleElement()
                .satisfies(objective -> assertThat(objective.timeSeconds()).isEqualTo(79));
    }

    @Test
    void unparsedGameKeepsOnlyBenchmarks() {
        AdvancedMatchData advanced = extractor.extract(client.parseMatch(1L, """
                {"match_id": 1, "duration": 1800, "radiant_win": true, "first_blood_time": 60,
                 "picks_bans": [{"is_pick": true, "hero_id": 1, "team": 0, "order": 0}],
                 "players": [{"account_id": 5, "player_slot": 0, "hero_id": 1, "lane_role": 1, "obs_placed": 3,
                              "benchmarks": {"gold_per_min": {"raw": 600, "pct": 0.7}}}]}
                """));

        assertThat(advanced.parseVersion()).isNull();
        assertThat(advanced.firstBloodSeconds()).isNull();
        assertThat(advanced.draft()).isEmpty();
        assertThat(advanced.objectives()).isEmpty();
        PlayerMetrics player = advanced.player(0);
        assertThat(player.laneRole()).isNull();
        assertThat(player.observersPlaced()).as("missing, not zero").isNull();
        assertThat(player.benchmarksJson()).isEqualTo("{\"gold_per_min\":{\"raw\":600,\"pct\":0.7}}");
    }

    @Test
    void outOfRangeOrMalformedProviderValuesBecomeNull() {
        AdvancedMatchData advanced = extractor.extract(client.parseMatch(2L, """
                {"match_id": 2, "version": 22, "duration": 1800, "radiant_win": true,
                 "picks_bans": [{"is_pick": true, "hero_id": 0, "team": 0, "order": 0},
                                {"is_pick": "yes", "hero_id": 3, "team": 1, "order": 1},
                                {"is_pick": false, "hero_id": 4, "team": 1, "order": 2}],
                 "objectives": [{"time": 100, "type": "building_kill", "key": "npc_dota_mystery"},
                                {"time": 200, "type": "CHAT_MESSAGE_ROSHAN_KILL", "team": 9}],
                 "players": [{"account_id": 5, "player_slot": 0, "hero_id": 1,
                              "lane_role": 7, "lane": 9, "is_roaming": "no",
                              "teamfight_participation": 1.75, "stuns": -7.98, "obs_placed": -1,
                              "lh_t": [0, 1, 2], "camps_stacked": 2.5, "firstblood_claimed": 1,
                              "benchmarks": {"gold_per_min": {"raw": 600, "pct": 1.5},
                                             "xp_per_min": {"raw": "high", "pct": 0.5}}}]}
                """));

        PlayerMetrics player = advanced.player(0);
        assertThat(player.laneRole()).isNull();
        assertThat(player.lane()).isNull();
        assertThat(player.roaming()).isNull();
        assertThat(player.teamfightParticipation()).isNull();
        assertThat(player.stunSeconds()).isNull();
        assertThat(player.observersPlaced()).isNull();
        assertThat(player.lastHits10()).as("game shorter than ten minutes of data").isNull();
        assertThat(player.campsStacked()).isNull();
        assertThat(player.firstbloodClaimed()).isTrue();
        assertThat(player.benchmarksJson()).isNull();
        assertThat(player.position()).as("no complete team, no positions").isNull();
        assertThat(advanced.draft()).singleElement()
                .satisfies(entry -> assertThat(entry.dotaHeroId()).isEqualTo(4));
        assertThat(advanced.objectives()).singleElement()
                .satisfies(objective -> assertThat(objective.teamSide()).isNull());
    }

    @Test
    void parsedGameWithMissingFieldsStoresNullsInsteadOfFailing() {
        AdvancedMatchData advanced = extractor.extract(client.parseMatch(3L, """
                {"match_id": 3, "version": 22, "duration": 1800, "radiant_win": true,
                 "players": [{"account_id": 5, "player_slot": 0, "hero_id": 1}]}
                """));

        PlayerMetrics player = advanced.player(0);
        assertThat(advanced.parseVersion()).isEqualTo(22);
        assertThat(player.firstbloodClaimed()).isNull();
        assertThat(player.roaming()).isNull();
        assertThat(player.observersPlaced()).isNull();
        assertThat(advanced.draft()).isEmpty();
        assertThat(advanced.objectives()).isEmpty();
    }

    private static Path fixtures() {
        try {
            return Path.of(Objects.requireNonNull(
                    AdvancedMetricsExtractorTest.class.getResource("/opendota/replay-fixtures")).toURI());
        } catch (URISyntaxException exception) {
            throw new IllegalStateException(exception);
        }
    }

    private static OpenDotaClient client() {
        return new OpenDotaClient(
                new OpenDotaProperties("https://api.opendota.com/api", ""),
                new IntegrationHttpProperties(
                        null,
                        new IntegrationHttpProperties.Client(
                                Duration.ofSeconds(2),
                                Duration.ofSeconds(5),
                                new IntegrationHttpProperties.Retry(1, Duration.ZERO))),
                RestClient.builder(),
                duration -> { });
    }
}

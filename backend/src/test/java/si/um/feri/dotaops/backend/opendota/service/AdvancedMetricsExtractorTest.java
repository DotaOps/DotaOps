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
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.GameTimeline;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Kill;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Objective;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.PlayerMetrics;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.PlayerTimeline;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Teamfight;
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
    void parsedProGameGetsPatchCurvesTimelinesBuildsKillsAndTeamfights() {
        OpenDotaRawMatchResponse match = new CachedMatchPayloadSource(fixtures(), client)
                .fetch(TI_GRAND_FINAL_GAME)
                .match();

        AdvancedMatchData advanced = extractor.extract(match);
        GameTimeline timeline = advanced.timeline();

        assertThat(advanced.patchId()).isEqualTo(60);
        assertThat(timeline.radiantGoldAdv()).hasSize(65);
        assertThat(timeline.radiantXpAdv()).hasSize(65);
        assertThat(timeline.playersBySlot()).hasSize(10);
        for (int minute : new int[] {0, 10, 64}) {
            int radiant = 0;
            int dire = 0;
            for (var entry : timeline.playersBySlot().entrySet()) {
                int gold = entry.getValue().goldT().get(minute);
                if (entry.getKey() < 128) {
                    radiant += gold;
                } else {
                    dire += gold;
                }
            }
            assertThat(radiant - dire).as("gold_t sums give the advantage curve at minute %d", minute)
                    .isEqualTo(timeline.radiantGoldAdv().get(minute));
        }

        PlayerTimeline first = timeline.playersBySlot().get(0);
        assertThat(first.goldT()).hasSize(65);
        assertThat(first.xpT()).hasSize(65);
        assertThat(first.lhT().get(10)).isEqualTo(advanced.player(0).lastHits10());
        assertThat(first.dnT()).hasSize(65);
        assertThat(first.purchaseTimes()).hasSize(49).isSorted();
        assertThat(first.purchaseTimes().getFirst()).as("bought before the horn").isEqualTo(-90);
        assertThat(first.purchaseItemKeys()).hasSize(49).startsWith("tango", "quelling_blade", "magic_stick");
        assertThat(first.abilityUpgradeIds()).hasSize(23).allMatch(id -> id > 0);

        assertThat(timeline.kills()).hasSize(64);
        assertThat(timeline.kills()).extracting(Kill::timeSeconds).isSorted();
        assertThat(timeline.kills()).extracting(Kill::seq).containsExactlyElementsOf(
                java.util.stream.IntStream.range(0, 64).boxed().toList());
        assertThat(timeline.kills()).allMatch(kill -> kill.victimHeroName().startsWith("npc_dota_hero_"));

        assertThat(timeline.teamfights()).hasSize(7);
        assertThat(timeline.teamfights().getFirst()).isEqualTo(
                new Teamfight(0, 772, 816, timeline.teamfights().getFirst().lastDeathSeconds(), 5, 1892, 1971,
                        timeline.teamfights().getFirst().radiantXpDelta(), timeline.teamfights().getFirst().direXpDelta()));
        assertThat(timeline.teamfights()).allMatch(fight -> fight.radiantXpDelta() != null && fight.direXpDelta() != null);
    }

    @Test
    void timelineListsAreValidOnlyAsAWholeWhileBadEventsAreSkipped() {
        AdvancedMatchData advanced = extractor.extract(client.parseMatch(4L, """
                {"match_id": 4, "version": 22, "duration": 1800, "radiant_win": true, "patch": -1,
                 "radiant_gold_adv": [0, 120.5], "radiant_xp_adv": [0, -40, 90],
                 "teamfights": [{"start": 300, "end": 290, "deaths": 3, "players": []},
                                {"start": 400, "end": 430, "last_death": 425, "deaths": 2,
                                 "players": [{"gold_delta": 100, "xp_delta": 50}]},
                                {"start": 500, "end": 540, "deaths": 4,
                                 "players": [{"gold_delta": 300, "xp_delta": 200}, {"gold_delta": -50, "xp_delta": "x"}]}],
                 "players": [{"account_id": 5, "player_slot": 0, "hero_id": 1,
                              "gold_t": [0, 500, -3], "xp_t": [0, 300], "lh_t": [0, 4], "dn_t": "none",
                              "purchase_log": [{"time": 30, "key": "boots"}, {"time": -20, "key": "tango"}],
                              "ability_upgrades_arr": [5003, 0],
                              "kills_log": [{"time": 700, "key": "npc_dota_hero_axe"},
                                            {"time": 650, "key": "npc_dota_lone_druid_bear1"},
                                            {"time": "late", "key": "npc_dota_hero_lina"}]},
                             {"account_id": 6, "player_slot": 128, "hero_id": 2,
                              "purchase_log": [{"time": 10, "key": "Bad Key"}],
                              "kills_log": [{"time": 650, "key": "npc_dota_hero_antimage"}]}]}
                """));

        GameTimeline timeline = advanced.timeline();
        assertThat(advanced.patchId()).isNull();
        assertThat(timeline.radiantGoldAdv()).as("a fraction makes the whole curve null").isNull();
        assertThat(timeline.radiantXpAdv()).containsExactly(0, -40, 90);

        PlayerTimeline radiant = timeline.playersBySlot().get(0);
        assertThat(radiant.goldT()).as("gold earned cannot be negative").isNull();
        assertThat(radiant.xpT()).containsExactly(0, 300);
        assertThat(radiant.dnT()).isNull();
        assertThat(radiant.purchaseTimes()).as("sorted by time").containsExactly(-20, 30);
        assertThat(radiant.purchaseItemKeys()).containsExactly("tango", "boots");
        assertThat(radiant.abilityUpgradeIds()).isNull();
        PlayerTimeline dire = timeline.playersBySlot().get(128);
        assertThat(dire.purchaseTimes()).isNull();
        assertThat(dire.purchaseItemKeys()).isNull();
        assertThat(dire.goldT()).as("missing, not empty").isNull();

        assertThat(timeline.kills()).containsExactly(
                new Kill(0, 650, 128, "npc_dota_hero_antimage"),
                new Kill(1, 700, 0, "npc_dota_hero_axe"));
        assertThat(timeline.teamfights()).containsExactly(
                new Teamfight(0, 400, 430, 425, 2, null, null, null, null),
                new Teamfight(1, 500, 540, null, 4, 300, -50, null, null));
    }

    @Test
    void unparsedGameKeepsOnlyBenchmarks() {
        AdvancedMatchData advanced = extractor.extract(client.parseMatch(1L, """
                {"match_id": 1, "duration": 1800, "radiant_win": true, "first_blood_time": 60, "patch": 58,
                 "radiant_gold_adv": [0, 100], "teamfights": [{"start": 1, "end": 2, "deaths": 3, "players": []}],
                 "picks_bans": [{"is_pick": true, "hero_id": 1, "team": 0, "order": 0}],
                 "players": [{"account_id": 5, "player_slot": 0, "hero_id": 1, "lane_role": 1, "obs_placed": 3,
                              "gold_t": [0, 500], "kills_log": [{"time": 60, "key": "npc_dota_hero_axe"}],
                              "benchmarks": {"gold_per_min": {"raw": 600, "pct": 0.7}}}]}
                """));

        assertThat(advanced.parseVersion()).isNull();
        assertThat(advanced.firstBloodSeconds()).isNull();
        assertThat(advanced.patchId()).as("the patch comes from the start time, not the parse").isEqualTo(58);
        assertThat(advanced.draft()).isEmpty();
        assertThat(advanced.objectives()).isEmpty();
        assertThat(advanced.timeline()).isEqualTo(GameTimeline.EMPTY);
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

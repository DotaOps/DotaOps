package si.um.feri.dotaops.backend.opendota.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ObjectNode;

import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.DraftEntry;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.Objective;
import si.um.feri.dotaops.backend.opendota.domain.AdvancedMatchData.PlayerMetrics;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawMatchResponse;
import si.um.feri.dotaops.backend.opendota.domain.OpenDotaRawPlayerResponse;
import si.um.feri.dotaops.backend.opendota.domain.PayloadProvenance;

/**
 * Reads the advanced metrics of {@code docs/analytics-metric-dictionary.md} from an OpenDota match payload. Provider
 * values are validated: a value that is absent, of the wrong type or outside its valid range becomes null, never zero.
 * Only the benchmarks are read from unparsed games.
 */
final class AdvancedMetricsExtractor {

    private static final int LANING_MINUTE = 10;
    private static final BigDecimal MAX_STUN_SECONDS = new BigDecimal("999999.99");
    private static final String[] LANE_ROLES = {null, "safe", "mid", "off", "jungle"};

    private final ObjectMapper objectMapper;

    AdvancedMetricsExtractor(ObjectMapper objectMapper) {
        this.objectMapper = objectMapper;
    }

    AdvancedMatchData extract(OpenDotaRawMatchResponse match) {
        Integer parseVersion = PayloadProvenance.payloadVersion(match);
        Map<Integer, PlayerMetrics> players = new HashMap<>();
        if (parseVersion == null || parseVersion <= 0) {
            for (OpenDotaRawPlayerResponse player : match.players()) {
                if (player.playerSlot() != null) {
                    players.put(player.playerSlot(), benchmarksOnly(node(player)));
                }
            }
            return new AdvancedMatchData(null, null, players, List.of(), List.of());
        }

        Map<Integer, PositionInference.Position> positions = positions(match);
        for (OpenDotaRawPlayerResponse player : match.players()) {
            if (player.playerSlot() != null) {
                players.put(player.playerSlot(), playerMetrics(node(player), positions.get(player.playerSlot())));
            }
        }

        JsonNode root = match.rawPayload() == null ? objectMapper.missingNode() : match.rawPayload();
        return new AdvancedMatchData(
                parseVersion,
                nonNegativeInt(root.path("first_blood_time")),
                players,
                draft(root.path("picks_bans")),
                objectives(root.path("objectives")));
    }

    private Map<Integer, PositionInference.Position> positions(OpenDotaRawMatchResponse match) {
        List<PositionInference.PlayerLane> radiant = new ArrayList<>();
        List<PositionInference.PlayerLane> dire = new ArrayList<>();
        for (OpenDotaRawPlayerResponse player : match.players()) {
            if (player.playerSlot() == null) {
                continue;
            }
            JsonNode node = node(player);
            Integer laneRole = intInRange(node.path("lane_role"), 1, 4);
            PositionInference.PlayerLane lane = new PositionInference.PlayerLane(
                    player.playerSlot(),
                    laneRole,
                    bool(node.path("is_roaming")),
                    player.netWorth(),
                    player.lastHits());
            (player.playerSlot() < 128 ? radiant : dire).add(lane);
        }
        Map<Integer, PositionInference.Position> positions = new HashMap<>(PositionInference.infer(radiant));
        positions.putAll(PositionInference.infer(dire));
        return positions;
    }

    private PlayerMetrics playerMetrics(JsonNode player, PositionInference.Position position) {
        Integer laneRole = intInRange(player.path("lane_role"), 1, 4);
        return new PlayerMetrics(
                position == null ? null : position.position(),
                position == null ? null : position.confidence(),
                intInRange(player.path("lane"), 1, 5),
                laneRole == null ? null : LANE_ROLES[laneRole],
                bool(player.path("is_roaming")),
                atMinute(player.path("lh_t")),
                atMinute(player.path("dn_t")),
                atMinute(player.path("gold_t")),
                atMinute(player.path("xp_t")),
                nonNegativeInt(player.path("lane_efficiency_pct")),
                nonNegativeInt(player.path("obs_placed")),
                nonNegativeInt(player.path("sen_placed")),
                nonNegativeInt(player.path("observer_kills")),
                nonNegativeInt(player.path("sentry_kills")),
                nonNegativeInt(player.path("camps_stacked")),
                decimal(player.path("stuns"), BigDecimal.ZERO, MAX_STUN_SECONDS, 2),
                decimal(player.path("teamfight_participation"), BigDecimal.ZERO, BigDecimal.ONE, 4),
                nonNegativeInt(player.path("tower_kills")),
                nonNegativeInt(player.path("roshan_kills")),
                flag(player.path("firstblood_claimed")),
                benchmarks(player.path("benchmarks")));
    }

    private PlayerMetrics benchmarksOnly(JsonNode player) {
        return new PlayerMetrics(
                null, null, null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, benchmarks(player.path("benchmarks")));
    }

    /** Keeps only well-formed entries: a numeric raw value and a percentile between 0 and 1. */
    private String benchmarks(JsonNode benchmarks) {
        if (!benchmarks.isObject()) {
            return null;
        }
        ObjectNode clean = objectMapper.createObjectNode();
        benchmarks.properties().forEach(entry -> {
            JsonNode raw = entry.getValue().path("raw");
            JsonNode pct = entry.getValue().path("pct");
            if (raw.isNumber() && Double.isFinite(raw.asDouble()) && pct.isNumber()
                    && pct.asDouble() >= 0 && pct.asDouble() <= 1 && entry.getKey().length() <= 40) {
                ObjectNode value = clean.putObject(entry.getKey());
                value.set("raw", raw);
                value.set("pct", pct);
            }
        });
        return clean.isEmpty() ? null : clean.toString();
    }

    private List<DraftEntry> draft(JsonNode picksBans) {
        if (!picksBans.isArray()) {
            return List.of();
        }
        List<DraftEntry> draft = new ArrayList<>();
        Set<Integer> orders = new HashSet<>();
        for (JsonNode entry : picksBans) {
            Integer order = intInRange(entry.path("order"), 0, Short.MAX_VALUE);
            Integer heroId = intInRange(entry.path("hero_id"), 1, Integer.MAX_VALUE);
            Integer team = intInRange(entry.path("team"), 0, 1);
            if (order == null || heroId == null || team == null || !entry.path("is_pick").isBoolean()
                    || !orders.add(order)) {
                continue;
            }
            draft.add(new DraftEntry(order, entry.path("is_pick").asBoolean(), team == 0 ? "RADIANT" : "DIRE", heroId));
        }
        draft.sort(Comparator.comparingInt(DraftEntry::order));
        return draft;
    }

    private List<Objective> objectives(JsonNode objectives) {
        if (!objectives.isArray()) {
            return List.of();
        }
        record Raw(int time, String objective, String side, Integer slot, String detail) {
        }
        List<Raw> found = new ArrayList<>();
        for (JsonNode entry : objectives) {
            if (!entry.path("time").isIntegralNumber()) {
                continue;
            }
            int time = entry.path("time").asInt();
            Integer slot = intInRange(entry.path("player_slot"), 0, 255);
            String type = entry.path("type").asText("");
            switch (type) {
                case "building_kill" -> {
                    String key = entry.path("key").asText("");
                    String objective = key.contains("tower") ? "tower"
                            : key.contains("rax") ? "barracks"
                            : key.contains("fort") ? "ancient"
                            : null;
                    String owner = key.contains("goodguys") ? "RADIANT" : key.contains("badguys") ? "DIRE" : null;
                    if (objective != null && owner != null) {
                        found.add(new Raw(time, objective, opposite(owner), slot, truncate(key)));
                    }
                }
                case "CHAT_MESSAGE_ROSHAN_KILL" -> found.add(new Raw(time, "roshan", teamSide(entry), null, null));
                case "CHAT_MESSAGE_MINIBOSS_KILL" ->
                        found.add(new Raw(time, "tormentor", teamSide(entry), slot, null));
                case "CHAT_MESSAGE_AEGIS" -> found.add(new Raw(time, "aegis", slotSide(slot), slot, null));
                case "CHAT_MESSAGE_FIRSTBLOOD" -> found.add(new Raw(time, "first_blood", slotSide(slot), slot, null));
                default -> {
                }
            }
        }
        found.sort(Comparator.comparingInt(Raw::time));
        List<Objective> result = new ArrayList<>();
        for (int seq = 0; seq < found.size() && seq <= Short.MAX_VALUE; seq++) {
            Raw raw = found.get(seq);
            result.add(new Objective(seq, raw.time(), raw.objective(), raw.side(), raw.slot(), raw.detail()));
        }
        return result;
    }

    private JsonNode node(OpenDotaRawPlayerResponse player) {
        return player.rawPayload() == null ? objectMapper.missingNode() : player.rawPayload();
    }

    private static String teamSide(JsonNode entry) {
        Integer team = intInRange(entry.path("team"), 2, 3);
        return team == null ? null : team == 2 ? "RADIANT" : "DIRE";
    }

    private static String slotSide(Integer slot) {
        return slot == null ? null : slot < 128 ? "RADIANT" : "DIRE";
    }

    private static String opposite(String side) {
        return "RADIANT".equals(side) ? "DIRE" : "RADIANT";
    }

    private static String truncate(String value) {
        return value.length() <= 80 ? value : value.substring(0, 80);
    }

    private static Integer atMinute(JsonNode perMinute) {
        return perMinute.isArray() && perMinute.size() > LANING_MINUTE
                ? nonNegativeInt(perMinute.get(LANING_MINUTE))
                : null;
    }

    private static Integer nonNegativeInt(JsonNode value) {
        return intInRange(value, 0, Integer.MAX_VALUE);
    }

    private static Integer intInRange(JsonNode value, int min, int max) {
        if (value == null || !value.isIntegralNumber() || !value.canConvertToInt()) {
            return null;
        }
        int number = value.asInt();
        return number < min || number > max ? null : number;
    }

    private static Boolean bool(JsonNode value) {
        return value != null && value.isBoolean() ? value.asBoolean() : null;
    }

    /** OpenDota reports first blood as 0 or 1. */
    private static Boolean flag(JsonNode value) {
        Integer number = intInRange(value, 0, 1);
        if (number == null) {
            // Not a ternary: mixing Boolean and boolean would unbox a missing value and throw.
            return bool(value);
        }
        return number == 1;
    }

    private static BigDecimal decimal(JsonNode value, BigDecimal min, BigDecimal max, int scale) {
        if (value == null || !value.isNumber() || !Double.isFinite(value.asDouble())) {
            return null;
        }
        BigDecimal number = value.decimalValue().setScale(scale, RoundingMode.HALF_UP);
        return number.compareTo(min) < 0 || number.compareTo(max) > 0 ? null : number;
    }
}

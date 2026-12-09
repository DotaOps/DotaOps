package si.um.feri.dotaops.backend.analytics.service;

import java.io.IOException;
import java.io.InputStream;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumSet;
import java.util.List;
import java.util.Set;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;

import org.springframework.stereotype.Component;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Objective;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.WinProbability;

/**
 * The win probability line of the game page ({@code docs/reference/public-analytics-api.md} section 20): a logistic regression
 * written by {@code tools/replay/win_probability.py} and read from the classpath at startup. A file that is
 * missing, has another version or names a feature this class does not know stops the application from starting,
 * so a line is never scored with a feature left out.
 */
@Component
public class WinProbabilityModel {

    public static final String MODEL_VERSION = "wp-2026-1";

    static final String RESOURCE = "analytics/win-probability/" + MODEL_VERSION + ".json";

    private static final String MODEL_TYPE = "logistic_regression";
    private static final String TARGET = "radiant_win";
    private static final double LEAD_SCALE = 10_000.0;
    private static final double MINUTE_SCALE = 10.0;
    private static final int SECONDS_PER_MINUTE = 60;
    /** The Aegis lasts five minutes. */
    private static final int AEGIS_SECONDS = 300;
    private static final String RADIANT = "RADIANT";
    private static final String DIRE = "DIRE";

    private final String modelVersion;
    private final double bias;
    private final Feature[] features;
    private final double[] weights;

    public WinProbabilityModel() {
        this(readResource());
    }

    WinProbabilityModel(JsonNode file) {
        this.modelVersion = text(file, "modelVersion");
        if (!MODEL_VERSION.equals(modelVersion)) {
            throw invalid("modelVersion is " + modelVersion + ", expected " + MODEL_VERSION);
        }
        if (!MODEL_TYPE.equals(text(file, "modelType"))) {
            throw invalid("modelType must be " + MODEL_TYPE);
        }
        if (!TARGET.equals(text(file, "target"))) {
            throw invalid("target must be " + TARGET);
        }
        this.bias = number(file.get("bias"), "bias");

        JsonNode list = file.get("features");
        if (list == null || !list.isArray() || list.isEmpty()) {
            throw invalid("features must be a non-empty list");
        }
        this.features = new Feature[list.size()];
        this.weights = new double[list.size()];
        Set<Feature> seen = EnumSet.noneOf(Feature.class);
        for (int index = 0; index < list.size(); index++) {
            JsonNode entry = list.get(index);
            String name = text(entry, "name");
            Feature feature = Feature.named(name);
            if (!seen.add(feature)) {
                throw invalid("feature " + name + " is listed twice");
            }
            features[index] = feature;
            weights[index] = number(entry.get("weight"), "weight of " + name);
        }
    }

    public String modelVersion() {
        return modelVersion;
    }

    /** The names of the features, in the file's order. */
    public List<String> featureNames() {
        return Arrays.stream(features).map(Feature::fileName).toList();
    }

    /**
     * Radiant's chance to win at each minute from the horn, from 0 to 100 with two decimals; null when either lead
     * array is missing or empty. {@code objectives} are the game page's objectives, where {@code side} is the side
     * that gained the objective.
     */
    public WinProbability score(List<Integer> radiantGoldAdv, List<Integer> radiantXpAdv, List<Objective> objectives) {
        if (radiantGoldAdv == null || radiantXpAdv == null || radiantGoldAdv.isEmpty() || radiantXpAdv.isEmpty()) {
            return null;
        }
        int minutes = Math.min(radiantGoldAdv.size(), radiantXpAdv.size());
        List<Objective> known = objectives == null ? List.of() : objectives;
        List<BigDecimal> radiant = new ArrayList<>(minutes);
        for (int minute = 0; minute < minutes; minute++) {
            Integer gold = radiantGoldAdv.get(minute);
            Integer xp = radiantXpAdv.get(minute);
            if (gold == null || xp == null) {
                return null;
            }
            Minute values = new Minute(minute, gold, xp, known);
            double z = bias;
            for (int index = 0; index < features.length; index++) {
                z += weights[index] * values.value(features[index]);
            }
            double probability = 1.0 / (1.0 + Math.exp(-z));
            radiant.add(BigDecimal.valueOf(100.0 * probability).setScale(2, RoundingMode.HALF_UP));
        }
        return new WinProbability(modelVersion, List.copyOf(radiant));
    }

    /** The feature vocabulary of section 20; the model file uses the lower-case names. */
    enum Feature {
        GOLD_LEAD("gold_lead"),
        XP_LEAD("xp_lead"),
        MINUTE("minute"),
        GOLD_LEAD_X_MINUTE("gold_lead_x_minute"),
        XP_LEAD_X_MINUTE("xp_lead_x_minute"),
        TOWER_LEAD("tower_lead"),
        BARRACKS_LEAD("barracks_lead"),
        AEGIS("aegis");

        private final String fileName;

        Feature(String fileName) {
            this.fileName = fileName;
        }

        String fileName() {
            return fileName;
        }

        static Feature named(String name) {
            for (Feature feature : values()) {
                if (feature.fileName.equals(name)) {
                    return feature;
                }
            }
            throw invalid("unknown feature " + name);
        }
    }

    /** The inputs at one minute; objectives count when they happened at or before the minute's second. */
    private record Minute(int minute, int gold, int xp, List<Objective> objectives) {

        double value(Feature feature) {
            return switch (feature) {
                case GOLD_LEAD -> goldLead();
                case XP_LEAD -> xpLead();
                case MINUTE -> minuteScaled();
                case GOLD_LEAD_X_MINUTE -> goldLead() * minuteScaled();
                case XP_LEAD_X_MINUTE -> xpLead() * minuteScaled();
                case TOWER_LEAD -> lead("tower");
                case BARRACKS_LEAD -> lead("barracks");
                case AEGIS -> aegis();
            };
        }

        private double goldLead() {
            return gold / LEAD_SCALE;
        }

        private double xpLead() {
            return xp / LEAD_SCALE;
        }

        private double minuteScaled() {
            return minute / MINUTE_SCALE;
        }

        private int second() {
            return minute * SECONDS_PER_MINUTE;
        }

        private double lead(String objective) {
            int lead = 0;
            for (Objective entry : objectives) {
                if (objective.equals(entry.objective()) && entry.timeSeconds() <= second()) {
                    lead += sign(entry.side());
                }
            }
            return lead;
        }

        /** The side of the latest Aegis pickup of the last five minutes; a later entry wins a tie in time. */
        private double aegis() {
            Objective latest = null;
            for (Objective entry : objectives) {
                if ("aegis".equals(entry.objective())
                        && entry.timeSeconds() > second() - AEGIS_SECONDS
                        && entry.timeSeconds() <= second()
                        && (latest == null || entry.timeSeconds() >= latest.timeSeconds())) {
                    latest = entry;
                }
            }
            return latest == null ? 0 : sign(latest.side());
        }

        private static int sign(String side) {
            if (RADIANT.equals(side)) {
                return 1;
            }
            return DIRE.equals(side) ? -1 : 0;
        }
    }

    private static JsonNode readResource() {
        try (InputStream input = WinProbabilityModel.class.getClassLoader().getResourceAsStream(RESOURCE)) {
            if (input == null) {
                throw invalid("the file " + RESOURCE + " is not on the classpath");
            }
            return new ObjectMapper().readTree(input);
        } catch (IOException exception) {
            throw new IllegalStateException("Win probability model: cannot read " + RESOURCE, exception);
        }
    }

    private static String text(JsonNode node, String field) {
        JsonNode value = node == null ? null : node.get(field);
        if (value == null || !value.isTextual() || value.asText().isBlank()) {
            throw invalid(field + " must be a non-blank string");
        }
        return value.asText();
    }

    private static double number(JsonNode value, String field) {
        if (value == null || !value.isNumber() || !Double.isFinite(value.asDouble())) {
            throw invalid(field + " must be a finite number");
        }
        return value.asDouble();
    }

    private static IllegalStateException invalid(String message) {
        return new IllegalStateException("Win probability model: " + message);
    }
}

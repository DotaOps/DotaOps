package si.um.feri.dotaops.backend.analytics.service;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;

import com.fasterxml.jackson.databind.ObjectMapper;

import org.junit.jupiter.api.Test;

import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.Objective;
import si.um.feri.dotaops.backend.analytics.domain.PublicGameDetail.WinProbability;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class WinProbabilityModelTest {

    private static final ObjectMapper MAPPER = new ObjectMapper();

    @Test
    void theShippedModelLoadsWithItsVersionAndKnownFeatures() {
        WinProbabilityModel model = new WinProbabilityModel();

        assertThat(model.modelVersion()).isEqualTo(WinProbabilityModel.MODEL_VERSION);
        assertThat(model.featureNames()).isNotEmpty().contains("gold_lead", "xp_lead", "minute");
    }

    @Test
    void scoresEveryMinuteOfTheShorterArrayFromTheFullFormula() throws Exception {
        WinProbabilityModel model = model(0.1, """
                {"name": "gold_lead", "weight": 2.0},
                {"name": "xp_lead", "weight": 1.0},
                {"name": "minute", "weight": -0.05},
                {"name": "gold_lead_x_minute", "weight": 0.5},
                {"name": "xp_lead_x_minute", "weight": 0.25}
                """);

        WinProbability line = model.score(List.of(0, 1000, -2000), List.of(0, 500, 800, 900), List.of());

        assertThat(line.modelVersion()).isEqualTo(WinProbabilityModel.MODEL_VERSION);
        assertThat(line.radiant()).containsExactly(
                percent(0.1),
                percent(0.1 + 2.0 * 0.1 + 0.05 - 0.05 * 0.1 + 0.5 * 0.01 + 0.25 * 0.005),
                percent(0.1 - 2.0 * 0.2 + 0.08 - 0.05 * 0.2 - 0.5 * 0.04 + 0.25 * 0.016));
        // z = 0.1 at the horn: 100 / (1 + e^-0.1) = 52.4979... -> 52.50, two decimals kept.
        assertThat(line.radiant().getFirst()).isEqualByComparingTo("52.50");
        assertThat(line.radiant().getFirst().scale()).isEqualTo(2);
    }

    @Test
    void towersAndBarracksCountForTheSideThatGainedThemOnceTheirSecondIsReached() throws Exception {
        List<Objective> objectives = List.of(
                objective(60, "tower", "RADIANT"),
                objective(61, "tower", "DIRE"),
                objective(125, "tower", "RADIANT"),
                objective(90, "barracks", "DIRE"),
                objective(100, "roshan", "RADIANT"),
                objective(110, "tower", null));
        List<Integer> zeros = List.of(0, 0, 0, 0);

        assertThat(model(0.0, feature("tower_lead")).score(zeros, zeros, objectives).radiant())
                .containsExactly(percent(0), percent(1), percent(0), percent(1));
        assertThat(model(0.0, feature("barracks_lead")).score(zeros, zeros, objectives).radiant())
                .containsExactly(percent(0), percent(0), percent(-1), percent(-1));
    }

    @Test
    void aegisCountsForFiveMinutesAndTheLatestPickupWins() throws Exception {
        List<Objective> objectives = List.of(
                objective(0, "aegis", "RADIANT"),
                objective(400, "aegis", "DIRE"),
                objective(410, "aegis", "RADIANT"),
                objective(410, "aegis", "DIRE"));
        List<Integer> zeros = List.of(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0);

        List<BigDecimal> line = model(0.0, feature("aegis")).score(zeros, zeros, objectives).radiant();

        // 0:00 is inside (-300, 0] and (-240, 60]; at 5:00 the window (0, 300] no longer holds it.
        assertThat(line.subList(0, 5)).containsOnly(percent(1));
        assertThat(line.get(5)).isEqualTo(percent(0));
        assertThat(line.get(6)).isEqualTo(percent(0));
        // 7:00 to 11:00: the later of the two entries at 6:50 wins the tie; at 12:00 (420, 720] is empty.
        assertThat(line.subList(7, 12)).containsOnly(percent(-1));
        assertThat(line.get(12)).isEqualTo(percent(0));
    }

    @Test
    void aGameWithoutLeadsHasNoLine() throws Exception {
        WinProbabilityModel model = model(0.0, feature("gold_lead"));

        assertThat(model.score(List.of(), List.of(1, 2), List.of())).isNull();
        assertThat(model.score(List.of(1, 2), List.of(), List.of())).isNull();
        assertThat(model.score(null, List.of(1), List.of())).isNull();
        assertThat(model.score(java.util.Arrays.asList(1, null), List.of(1, 2), List.of())).isNull();
    }

    @Test
    void keepsTwoDecimalsAtBothEnds() throws Exception {
        // A huge negative z gives exactly 0, a huge positive one exactly 100.
        WinProbabilityModel model = model(0.0, """
                {"name": "gold_lead", "weight": 1000.0}
                """);

        assertThat(model.score(List.of(-10000, 10000), List.of(0, 0), List.of()).radiant())
                .containsExactly(new BigDecimal("0.00"), new BigDecimal("100.00"));
    }

    @Test
    void aFileItCannotScoreExactlyIsRejected() {
        assertThatThrownBy(() -> model(0.0, feature("net_worth_lead")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("unknown feature net_worth_lead");
        assertThatThrownBy(() -> model(0.0, feature("gold_lead") + "," + feature("gold_lead")))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("listed twice");
        assertThatThrownBy(() -> model(0.0, "{\"name\": \"gold_lead\"}"))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("weight of gold_lead");
        assertThatThrownBy(() -> model(0.0, ""))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("features");
        assertThatThrownBy(() -> new WinProbabilityModel(MAPPER.readTree("""
                {"modelVersion": "wp-2025-9", "modelType": "logistic_regression", "target": "radiant_win",
                 "bias": 0, "features": [{"name": "gold_lead", "weight": 1}]}
                """)))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("expected wp-2026-1");
    }

    private static WinProbabilityModel model(double bias, String features) throws Exception {
        return new WinProbabilityModel(MAPPER.readTree("""
                {"modelVersion": "wp-2026-1", "modelType": "logistic_regression", "target": "radiant_win",
                 "bias": %s, "features": [%s]}
                """.formatted(bias, features)));
    }

    private static String feature(String name) {
        return "{\"name\": \"" + name + "\", \"weight\": 1.0}";
    }

    private static Objective objective(int timeSeconds, String objective, String side) {
        return new Objective(timeSeconds, objective, side, null, null);
    }

    private static BigDecimal percent(double z) {
        return BigDecimal.valueOf(100.0 / (1.0 + Math.exp(-z))).setScale(2, RoundingMode.HALF_UP);
    }
}

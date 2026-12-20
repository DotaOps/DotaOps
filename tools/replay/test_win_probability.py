"""Unit tests for win_probability.py: python -I -m unittest discover -s tools/replay -p "test_*.py".

Hand-built payloads and a throwaway cache in a temporary folder; no network, no database, no real cache, no model file.
"""

from __future__ import annotations

import json
import math
import sys
import tempfile
import unittest
from decimal import Decimal
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))

import win_probability as wp  # noqa: E402
from cache import RawCache  # noqa: E402


def objective(time_seconds: int, what: str, side: str | None) -> dict:
    return {"timeSeconds": time_seconds, "objective": what, "side": side, "playerSlot": None, "building": None}


def features_at(objectives: list[dict], minute: int, gold=None, xp=None) -> dict:
    gold = gold if gold is not None else [0] * (minute + 1)
    xp = xp if xp is not None else [0] * (minute + 1)
    return wp.minute_features(gold, xp, objectives, minute)


PAYLOAD_OBJECTIVES = [
    {"time": 700, "type": "building_kill", "key": "npc_dota_badguys_melee_rax_bot"},
    {"time": 300, "type": "building_kill", "key": "npc_dota_goodguys_tower1_top", "player_slot": 130},
    {"time": 300, "type": "building_kill", "key": "npc_dota_badguys_tower1_bot"},
    {"time": 900, "type": "building_kill", "key": "npc_dota_goodguys_fort"},
    {"time": 800, "type": "building_kill", "key": "npc_dota_badguys_healers"},
    {"time": 500, "type": "CHAT_MESSAGE_ROSHAN_KILL", "team": 2},
    {"time": 505, "type": "CHAT_MESSAGE_AEGIS", "player_slot": 3},
    {"time": 520, "type": "CHAT_MESSAGE_AEGIS_STOLEN", "player_slot": 131},
    {"time": 600, "type": "CHAT_MESSAGE_MINIBOSS_KILL", "team": 3, "player_slot": 129},
    {"time": 60, "type": "CHAT_MESSAGE_FIRSTBLOOD", "player_slot": 132},
    {"time": 90, "type": "CHAT_MESSAGE_COURIER_LOST", "team": 2},
    {"time": "100", "type": "building_kill", "key": "npc_dota_goodguys_tower2_top"},
    {"time": True, "type": "building_kill", "key": "npc_dota_goodguys_tower3_top"},
    "not an object",
]


class StoredValuesTest(unittest.TestCase):
    def test_advantage_series_keeps_a_valid_curve(self):
        self.assertEqual(wp.advantage_series([0, -5, 2**31 - 1, -(2**31)]), [0, -5, 2**31 - 1, -(2**31)])
        self.assertEqual(wp.advantage_series([]), [])

    def test_advantage_series_drops_an_invalid_curve(self):
        for values in (None, "1,2", [1, 2.5], [1, True], [2**31], [-(2**31) - 1], [0] * 601):
            self.assertIsNone(wp.advantage_series(values), values)
        self.assertEqual(len(wp.advantage_series([0] * 600)), 600)

    def test_objectives_follow_the_stored_mapping(self):
        found = wp.game_objectives({"version": 22, "objectives": PAYLOAD_OBJECTIVES})
        self.assertEqual([(o["timeSeconds"], o["objective"], o["side"]) for o in found], [
            (60, "first_blood", "DIRE"),
            (300, "tower", "DIRE"),  # a Radiant tower falls: Dire gained it
            (300, "tower", "RADIANT"),  # same second keeps the payload order
            (500, "roshan", "RADIANT"),
            (505, "aegis", "RADIANT"),
            (600, "tormentor", "DIRE"),
            (700, "barracks", "RADIANT"),
            (900, "ancient", "DIRE"),
        ])
        self.assertEqual(found[1]["playerSlot"], 130)
        self.assertEqual(found[1]["building"], "npc_dota_goodguys_tower1_top")
        self.assertIsNone(found[3]["playerSlot"])

    def test_unparsed_game_has_no_objectives(self):
        self.assertEqual(wp.game_objectives({"version": None, "objectives": PAYLOAD_OBJECTIVES}), [])
        self.assertEqual(wp.game_objectives({"version": 22, "objectives": None}), [])

    def test_objectives_equal_recompute_games(self):
        try:
            import recompute_games as rg
        except ImportError as error:  # pragma: no cover - only when the sibling script is missing
            self.skipTest(f"recompute_games is not importable: {error}")
        for payload in ({"version": 22, "objectives": PAYLOAD_OBJECTIVES},
                        {"version": 0, "objectives": PAYLOAD_OBJECTIVES},
                        {"version": 21, "objectives": [{"time": 5, "type": "CHAT_MESSAGE_AEGIS"}]}):
            self.assertEqual(wp.game_objectives(payload), rg.expected_objectives(payload))


class FeaturesTest(unittest.TestCase):
    def test_lead_and_minute_features(self):
        gold = [0, 1500, -2500, 12345]
        xp = [0, -700, 800, 20000]
        values = wp.minute_features(gold, xp, [], 3)
        self.assertEqual(values["gold_lead"], 12345 / 10000)
        self.assertEqual(values["xp_lead"], 2.0)
        self.assertEqual(values["minute"], 0.3)
        self.assertEqual(values["gold_lead_x_minute"], (12345 / 10000) * (3 / 10))
        self.assertEqual(values["xp_lead_x_minute"], 2.0 * 0.3)
        self.assertEqual(list(values), list(wp.FEATURE_ORDER))
        zero = wp.minute_features(gold, xp, [], 0)
        self.assertEqual([zero[name] for name in wp.FEATURE_ORDER], [0.0] * 8)

    def test_objectives_count_up_to_the_minute(self):
        objectives = [objective(299, "tower", "RADIANT"), objective(300, "tower", "RADIANT"),
                      objective(301, "tower", "DIRE"), objective(400, "barracks", "DIRE"),
                      objective(410, "ancient", "RADIANT"), objective(420, "roshan", "RADIANT"),
                      objective(430, "tower", None)]
        at5 = features_at(objectives, 5)
        self.assertEqual((at5["tower_lead"], at5["barracks_lead"]), (2.0, 0.0))  # 300 <= 60 * 5 counts
        at7 = features_at(objectives, 7)
        self.assertEqual((at7["tower_lead"], at7["barracks_lead"]), (1.0, -1.0))
        self.assertEqual(features_at(objectives, 4)["tower_lead"], 0.0)

    def test_aegis_window_is_five_minutes(self):
        objectives = [objective(600, "aegis", "RADIANT")]
        self.assertEqual(features_at(objectives, 9)["aegis"], 0.0)  # not yet taken
        self.assertEqual(features_at(objectives, 10)["aegis"], 1.0)  # t = 60 m
        self.assertEqual(features_at(objectives, 14)["aegis"], 1.0)  # 60 m - 300 = 540 < 600
        self.assertEqual(features_at(objectives, 15)["aegis"], 0.0)  # 60 m - 300 = 600, not < 600

    def test_latest_aegis_decides(self):
        objectives = [objective(600, "aegis", "RADIANT"), objective(700, "aegis", "DIRE")]
        self.assertEqual(features_at(objectives, 11)["aegis"], 1.0)
        self.assertEqual(features_at(objectives, 12)["aegis"], -1.0)
        same_second = [objective(700, "aegis", "DIRE"), objective(700, "aegis", "RADIANT")]
        self.assertEqual(features_at(same_second, 12)["aegis"], 1.0)  # the later one in seq order
        unknown_side = [objective(600, "aegis", "RADIANT"), objective(650, "aegis", None)]
        self.assertEqual(features_at(unknown_side, 11)["aegis"], 0.0)

    def test_game_rows_use_the_shorter_curve(self):
        payload = {"version": 22, "radiant_gold_adv": [0, 100, 200, 300], "radiant_xp_adv": [0, -50, 70],
                   "objectives": [{"time": 60, "type": "building_kill", "key": "npc_dota_badguys_tower1_mid"}]}
        rows = wp.game_rows(payload)
        self.assertEqual(rows.shape, (3, len(wp.FEATURE_ORDER)))
        self.assertEqual(list(rows[:, wp.FEATURE_ORDER.index("minute")]), [0.0, 0.1, 0.2])
        self.assertEqual(list(rows[:, wp.FEATURE_ORDER.index("tower_lead")]), [0.0, 1.0, 1.0])
        self.assertEqual(rows[2, 0], 0.02)

    def test_game_without_a_curve_has_no_rows(self):
        for gold, xp in (([0, 1], None), ([], [0]), ([0, 1.5], [0, 1]), (None, None)):
            self.assertIsNone(wp.game_rows({"radiant_gold_adv": gold, "radiant_xp_adv": xp}))


class FitTest(unittest.TestCase):
    @staticmethod
    def synthetic(rows: int = 4000):
        generator = np.random.default_rng(7)  # test data only; the fit itself has no randomness
        features = generator.normal(size=(rows, 2))
        z = 0.4 + 1.5 * features[:, 0] - 0.8 * features[:, 1]
        labels = (generator.random(rows) < 1.0 / (1.0 + np.exp(-z))).astype(np.float64)
        return features, labels

    def test_fit_reaches_the_optimum_and_is_deterministic(self):
        features, labels = self.synthetic()
        fit = wp.fit_logistic(features, labels, 1e-3)
        again = wp.fit_logistic(features, labels, 1e-3)
        self.assertEqual(fit.bias, again.bias)
        self.assertTrue(np.array_equal(fit.weights, again.weights))
        probabilities = wp.predict(fit, features)
        gradient_bias = np.mean(probabilities - labels)
        gradient_weights = features.T @ (probabilities - labels) / len(labels) + 1e-3 * fit.weights
        self.assertLess(abs(gradient_bias), 1e-12)
        self.assertLess(np.max(np.abs(gradient_weights)), 1e-12)
        self.assertAlmostEqual(fit.weights[0], 1.5, delta=0.2)
        self.assertAlmostEqual(fit.weights[1], -0.8, delta=0.2)

    def test_bias_is_not_penalised(self):
        features, labels = self.synthetic()
        fit = wp.fit_logistic(features, labels, 1e6)
        self.assertLess(np.max(np.abs(fit.weights)), 1e-5)
        rate = labels.mean()
        self.assertAlmostEqual(fit.bias, math.log(rate / (1.0 - rate)), places=4)

    def test_one_outcome_only_is_refused(self):
        with self.assertRaises(ValueError):
            wp.fit_logistic(np.array([[1.0], [2.0]]), np.array([1.0, 1.0]))

    def test_separable_data_still_converges(self):
        features = np.array([[-2.0], [-1.0], [1.0], [2.0]])
        labels = np.array([0.0, 0.0, 1.0, 1.0])
        fit = wp.fit_logistic(features, labels, 1e-3)
        self.assertTrue(np.isfinite(fit.weights).all())
        self.assertGreater(fit.weights[0], 0.0)


class MetricsTest(unittest.TestCase):
    def test_metrics(self):
        probabilities = np.array([0.9, 0.2, 0.5, 0.4])
        labels = np.array([1.0, 0.0, 0.0, 1.0])
        result = wp.metrics(probabilities, labels)
        self.assertEqual(result["rows"], 4)
        self.assertAlmostEqual(result["brier"], (0.01 + 0.04 + 0.25 + 0.36) / 4)
        self.assertAlmostEqual(result["logLoss"], -(math.log(0.9) + math.log(0.8) + math.log(0.5) + math.log(0.4)) / 4)
        self.assertEqual(result["accuracy"], 0.5)  # 0.5 counts as a Radiant win
        self.assertIsNone(wp.metrics(probabilities, labels, log_loss=False)["logLoss"])
        self.assertIsNone(wp.metrics(np.array([]), np.array([]))["brier"])

    def test_log_loss_is_clipped(self):
        result = wp.metrics(np.array([0.0]), np.array([1.0]))
        self.assertAlmostEqual(result["logLoss"], -math.log(1e-15), places=9)

    def test_calibration_bins(self):
        probabilities = np.array([0.0, 0.05, 0.1, 0.3, 0.95, 1.0])
        labels = np.array([0.0, 1.0, 0.0, 1.0, 1.0, 1.0])
        table = wp.calibration_table(probabilities, labels)
        self.assertEqual(len(table), 10)
        self.assertEqual([entry["rows"] for entry in table], [2, 1, 0, 1, 0, 0, 0, 0, 0, 2])
        self.assertEqual(table[0]["bin"], "0.0-0.1")
        self.assertAlmostEqual(table[0]["meanPredicted"], 0.025)
        self.assertEqual(table[0]["observedRadiantWinRate"], 0.5)
        self.assertIsNone(table[2]["meanPredicted"])
        self.assertEqual(table[9]["observedRadiantWinRate"], 1.0)

    def test_buckets(self):
        minutes = np.array([0, 9, 10, 19, 20, 29, 30, 75])
        found = [[int(m) for m in minutes[wp.bucket_mask(minutes, low, high)]] for _, low, high in wp.BUCKETS]
        self.assertEqual(found, [[0, 9], [10, 19], [20, 29], [30, 75]])

    def test_adoption_needs_both_numbers(self):
        base = {"logLoss": 0.53, "brier": 0.18}
        self.assertTrue(wp.adopt_objectives(base, {"logLoss": 0.52, "brier": 0.17}))
        self.assertFalse(wp.adopt_objectives(base, {"logLoss": 0.52, "brier": 0.18}))
        self.assertFalse(wp.adopt_objectives(base, {"logLoss": 0.54, "brier": 0.17}))


def synthetic_season() -> wp.Season:
    generator = np.random.default_rng(11)
    blocks, labels, minutes, games, leagues = [], [], [], [], []
    for game in range(30):
        length = 15 + game % 7
        won = (game // 3) % 2 == 0  # every event has wins and losses
        drift = (1 if won else -1) * 400 + generator.normal(0, 300)
        gold = [int(drift * m + generator.normal(0, 1500)) if m else 0 for m in range(length)]
        xp = [int(0.8 * value + generator.normal(0, 800)) for value in gold]
        objectives = [objective(600 + 10 * game, "tower", "RADIANT" if game % 2 else "DIRE"),
                      objective(900, "aegis", "RADIANT" if won else "DIRE")]
        rows = np.array([[wp.minute_features(gold, xp, objectives, m)[name] for name in wp.FEATURE_ORDER]
                         for m in range(length)])
        blocks.append(rows)
        labels.append(np.full(length, 1.0 if won else 0.0))
        minutes.append(np.arange(length))
        games.append(np.full(length, game))
        leagues.append(np.full(length, 100 + game % 3))
    events = [{"leagueId": 100 + k, "event": f"Event {k}", "games": 10,
               "rows": int(sum(len(b) for g, b in enumerate(blocks) if g % 3 == k))} for k in range(3)]
    return wp.Season(season_id="test", dataset="test", features=np.vstack(blocks), labels=np.concatenate(labels),
                     minutes=np.concatenate(minutes), games=np.concatenate(games), leagues=np.concatenate(leagues),
                     match_ids=list(range(30)), events=events, skipped=[])


class CrossValidationTest(unittest.TestCase):
    def test_each_event_is_scored_by_a_model_that_never_saw_it(self):
        season = synthetic_season()
        predictions, fits = wp.cross_validate(season, wp.BASE_FEATURES)
        self.assertFalse(np.isnan(predictions).any())
        self.assertEqual(len(fits), 3)
        selected = season.features[:, wp.columns(wp.BASE_FEATURES)]
        for position, event in enumerate(season.events):
            test = season.leagues == event["leagueId"]
            self.assertFalse(set(season.games[test]) & set(season.games[~test]))
            expected = wp.fit_logistic(selected[~test], season.labels[~test], wp.L2)
            self.assertEqual(fits[position].bias, expected.bias)
            self.assertTrue(np.array_equal(predictions[test], wp.predict(expected, selected[test])))

    def test_evaluate_reports_overall_buckets_calibration_and_folds(self):
        season = synthetic_season()
        predictions, fits = wp.cross_validate(season, wp.GOLD_ONLY_FEATURES)
        result = wp.evaluate(season, predictions, fits=fits, names=wp.GOLD_ONLY_FEATURES)
        self.assertEqual(result["overall"]["rows"], len(season.labels))
        self.assertEqual(sum(entry["rows"] for entry in result["buckets"].values()), len(season.labels))
        self.assertEqual(sum(entry["rows"] for entry in result["calibration"]), len(season.labels))
        self.assertEqual([fold["leagueId"] for fold in result["folds"]], [100, 101, 102])
        self.assertEqual(sorted(result["folds"][0]["weights"]), sorted(wp.GOLD_ONLY_FEATURES))
        sign = wp.evaluate(season, wp.gold_sign_probabilities(season), log_loss=False)
        self.assertIsNone(sign["overall"]["logLoss"])
        self.assertLessEqual(set(np.unique(wp.gold_sign_probabilities(season))), {0.0, 0.5, 1.0})


class ScoringTest(unittest.TestCase):
    MODEL = {"modelVersion": "wp-test", "modelType": "logistic_regression", "target": "radiant_win",
             "bias": 0.25, "features": [{"name": "gold_lead", "weight": 2.0}, {"name": "aegis", "weight": -0.5}]}

    def test_round_percent_is_half_away_from_zero(self):
        self.assertEqual(wp.round_percent(0.50625), Decimal("50.63"))
        self.assertEqual(wp.round_percent(0.123449), Decimal("12.34"))
        self.assertEqual(wp.round_percent(0.12345), Decimal("12.35"))  # repr(12.345) is "12.345"
        self.assertEqual(wp.round_percent(0.5), Decimal("50.00"))
        self.assertEqual(wp.round_percent(0.0), Decimal("0.00"))
        self.assertEqual(wp.round_percent(1.0), Decimal("100.00"))

    def test_probability(self):
        self.assertEqual(wp.probability(0.0), 0.5)
        self.assertEqual(wp.probability(-1000.0), 0.0)
        self.assertEqual(wp.probability(1000.0), 1.0)
        self.assertAlmostEqual(wp.probability(1.0), 1.0 / (1.0 + math.exp(-1.0)))

    def test_score_follows_the_file(self):
        features = {"gold_lead": 0.3, "aegis": 1.0}
        self.assertEqual(wp.score_z(self.MODEL, features), (0.25 + 2.0 * 0.3) + -0.5 * 1.0)
        line = wp.score_game(self.MODEL, [0, 3000], [0, -100], [objective(30, "aegis", "RADIANT")])
        z1 = (0.25 + 2.0 * 0.3) + -0.5 * 1.0  # minute 1: the Aegis taken at second 30 is held
        self.assertEqual(line, [wp.round_percent(1.0 / (1.0 + math.exp(-0.25))),
                                wp.round_percent(1.0 / (1.0 + math.exp(-z1)))])
        self.assertIsNone(wp.score_game(self.MODEL, [], [0], []))
        self.assertIsNone(wp.score_payload(self.MODEL, {"radiant_gold_adv": [0], "radiant_xp_adv": None}))

    def test_unknown_feature_is_an_error(self):
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "model.json"
            path.write_text(json.dumps(dict(self.MODEL, features=[{"name": "net_worth", "weight": 1.0}])),
                            encoding="utf-8")
            with self.assertRaises(ValueError):
                wp.load_model(path)
        with self.assertRaises(ValueError):
            wp.score_z(dict(self.MODEL, features=[{"name": "net_worth", "weight": 1.0}]), {"net_worth": 1.0})


def fake_payload(game: int) -> dict:
    """A small parsed game: Radiant wins two of three; leads drift toward the winner with a wobble."""
    won = game % 3 != 2
    length = 12 + game % 5
    sign = 1 if won else -1
    wobble = [((game * 7 + m * 13) % 11 - 5) * 300 for m in range(length)]
    gold = [sign * 350 * m + wobble[m] if m else 0 for m in range(length)]
    xp = [int(0.7 * value) - wobble[m] // 3 if m else 0 for m, value in enumerate(gold)]
    side_tower = "badguys" if game % 2 else "goodguys"
    return {
        "match_id": 1000 + game, "version": 22, "radiant_win": won, "duration": 60 * length - 30,
        "radiant_gold_adv": gold, "radiant_xp_adv": xp,
        "objectives": [
            {"time": 240 + game, "type": "building_kill", "key": f"npc_dota_{side_tower}_tower1_mid"},
            {"time": 480, "type": "CHAT_MESSAGE_AEGIS", "player_slot": 2 if won else 130},
            {"time": 600, "type": "building_kill",
             "key": "npc_dota_badguys_melee_rax_top" if won else "npc_dota_goodguys_melee_rax_top"},
        ],
    }


class TrainTest(unittest.TestCase):
    def test_train_writes_the_contract_model_and_the_report(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            cache = RawCache(root / "cache")
            events = []
            for event in range(3):
                games = []
                for number in range(8):
                    game = event * 8 + number
                    cache.put(1000 + game, json.dumps(fake_payload(game)).encode("utf-8"), 500 + event)
                    games.append({"match_id": 1000 + game})
                events.append({"league_id": 500 + event, "name": f"Cup {event}", "series": [{"games": games}]})
            no_result = dict(fake_payload(30), radiant_win=None)
            cache.put(1030, json.dumps(no_result).encode("utf-8"), 500)
            no_curve = dict(fake_payload(31), radiant_xp_adv=None)
            cache.put(1031, json.dumps(no_curve).encode("utf-8"), 500)
            events[0]["series"].append({"games": [{"match_id": 1030}, {"match_id": 1031}, {"match_id": 1099},
                                                  {"match_id": 1000}]})
            manifest = root / "manifest.json"
            manifest.write_text(json.dumps({"season_id": "t", "dataset": "replay:t:v1", "events": events}),
                                encoding="utf-8")
            output, report = root / "out" / "wp.json", root / "out" / "report.json"

            outcome = wp.train(cache, manifest, output, report)

            season = outcome["season"]
            self.assertEqual(len(season.match_ids), 24)
            self.assertEqual(len(season.labels), sum(12 + game % 5 for game in range(24)))
            self.assertEqual([entry["reason"] for entry in season.skipped],
                             ["no radiant_win", "no gold or XP curve", "not in the cache", "listed twice"])

            model = json.loads(output.read_text(encoding="utf-8"))
            self.assertEqual(list(model), ["modelVersion", "modelType", "target", "createdAtUtc", "bias", "features",
                                           "training", "validation"])
            self.assertEqual((model["modelVersion"], model["modelType"], model["target"]),
                             ("wp-2026-1", "logistic_regression", "radiant_win"))
            self.assertRegex(model["createdAtUtc"], r"^\d{4}-\d\d-\d\dT\d\d:\d\d:\d\dZ$")
            names = [feature["name"] for feature in model["features"]]
            adopted = model["validation"]["objectiveFeatures"]["adopted"]
            self.assertEqual(names, list(wp.OBJECTIVE_FEATURES if adopted else wp.BASE_FEATURES))
            self.assertEqual(model["bias"], outcome["final"].bias)  # full double precision
            self.assertEqual([feature["weight"] for feature in model["features"]],
                             [float(weight) for weight in outcome["final"].weights])
            self.assertEqual(model["training"]["games"], 24)
            self.assertEqual(len(model["validation"]["folds"]), 3)
            self.assertEqual(sorted(model["validation"]["models"]),
                             sorted([model["validation"]["chosenModel"], "constant50", "goldSign", "goldOnly"]))
            self.assertEqual(len(model["validation"]["calibration"]), 10)
            self.assertIsNone(model["validation"]["models"]["goldSign"]["overall"]["logLoss"])

            loaded = wp.load_model(output)
            fit = outcome["final"]
            selected = season.features[:, wp.columns(names)]
            expected = [wp.round_percent(float(p)) for p in wp.predict(fit, selected[season.games == 0])]
            self.assertEqual(wp.score_payload(loaded, cache.read(1000)), expected)

            full = json.loads(report.read_text(encoding="utf-8"))
            self.assertEqual(sorted(full["models"]), ["base", "baseObjectives", "constant50", "goldOnly", "goldSign"])
            self.assertEqual(full["decision"]["adopted"], adopted)


if __name__ == "__main__":
    unittest.main()

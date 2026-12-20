"""Win probability model of the DotaOps game page (public analytics plan, phase 5).

    python -I tools/replay/win_probability.py train [--cache replay-cache] [--manifest tools/replay/manifests/2026.json]
        [--output backend/src/main/resources/analytics/win-probability/wp-2026-1.json]
        [--report tools/replay/reports/win-probability-2026.json] [--l2 0.001]
    python -I tools/replay/win_probability.py score --match <dota match id> [--cache ...] [--model ...]

The contract is docs/reference/public-analytics-api.md section 20; the method is in docs/reference/analytics-win-probability.md. Reads
only the raw cache (RawCache.read, which verifies checksums) and the manifest; numpy is the only dependency.

Rows. One row per game per minute m = 0..n-1, n the shorter length of radiant_gold_adv and radiant_xp_adv; the
target is radiant_win. The arrays are read as the importer stores them (every entry an integer, at most 600 entries,
else no array and no line), and the objectives as match_game_objectives stores them (game_objectives is checked against
tools/replay/recompute_games.expected_objectives), so the features are the ones the backend computes from the stored
rows.

Fitting. L2-regularised logistic regression with an unpenalised bias, by Newton's method (IRLS) from zeros with step
halving: minimise the mean log loss over rows + L2 / 2 * sum of squared weights, L2 = 0.001. No randomness.

Validation. Leave one event out (eight folds by league_id): every game of the held-out event is scored by a model fitted
on the other seven. The held-out predictions are pooled; Brier score, log loss and accuracy (0.5 or more counts as a
Radiant win) are reported overall, per minute bucket (0-9, 10-19, 20-29, 30+) and per fold, with a ten-bin calibration
table. Baselines: a constant 50 %, "the side ahead in gold wins" (1, 0, or 0.5 at an even lead; no log loss) and a
gold-only model. The objective features (tower_lead, barracks_lead, aegis) are adopted only when they lower both the
pooled log loss and the Brier score of the base model.
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from dataclasses import dataclass
from datetime import UTC, datetime
from decimal import ROUND_HALF_UP, Decimal
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent))  # python -I leaves the script folder off the path

from cache import DEFAULT_CACHE, REPO_ROOT, RawCache  # noqa: E402

HERE = Path(__file__).resolve().parent
MODEL_VERSION = "wp-2026-1"
MODEL_TYPE = "logistic_regression"
TARGET = "radiant_win"
DEFAULT_MANIFEST = HERE / "manifests" / "2026.json"
DEFAULT_MODEL = REPO_ROOT / "backend" / "src" / "main" / "resources" / "analytics" / "win-probability" / f"{MODEL_VERSION}.json"
DEFAULT_REPORT = HERE / "reports" / "win-probability-2026.json"

# Every feature of section 20, in the order a model file lists them.
FEATURE_ORDER = (
    "gold_lead",
    "xp_lead",
    "minute",
    "gold_lead_x_minute",
    "xp_lead_x_minute",
    "tower_lead",
    "barracks_lead",
    "aegis",
)
GOLD_ONLY_FEATURES = ("gold_lead", "minute", "gold_lead_x_minute")
BASE_FEATURES = FEATURE_ORDER[:5]
OBJECTIVE_FEATURES = FEATURE_ORDER

L2 = 1e-3
LEAD_SCALE = 10000
MINUTE_SCALE = 10
AEGIS_SECONDS = 300
MAX_SERIES_ENTRIES = 600
INT_MIN, INT_MAX = -(2**31), 2**31 - 1
LOG_LOSS_EPS = 1e-15
SIDE_SIGN = {"RADIANT": 1, "DIRE": -1}
BUCKETS = (("0-9", 0, 9), ("10-19", 10, 19), ("20-29", 20, 29), ("30+", 30, None))
CALIBRATION_EDGES = [k / 10 for k in range(1, 10)]
ACCURACY_RULE = "a probability of 0.5 or more counts as a Radiant win"
ADOPTION_RULE = (
    "tower_lead, barracks_lead and aegis are adopted only when they lower both the pooled cross-validated "
    "log loss and the Brier score of the base model"
)
MODEL_DESCRIPTIONS = {
    "constant50": "baseline: a constant 50 %",
    "goldSign": "baseline: the side ahead in gold wins (1 or 0 by the sign of gold_lead, 0.5 at an even lead); "
                "log loss is not defined",
    "goldOnly": "baseline: logistic regression on gold_lead, minute and gold_lead_x_minute",
    "base": "candidate (a): logistic regression on the gold and XP leads, the minute and their interactions",
    "baseObjectives": "candidate (b): candidate (a) plus tower_lead, barracks_lead and aegis",
}
L2_FORM = "mean log loss over rows + l2 / 2 * sum of squared weights; the bias is not penalised"
SOLVER = "Newton's method (IRLS) from zeros with step halving, until no parameter moves by more than 1e-10"


# Stored values -----------------------------------------------------------------------------------------------------

def whole(value, low: int = 0, high: int = INT_MAX) -> int | None:
    """An integer (not a bool) inside [low, high], else None (recompute_advanced.whole)."""
    if isinstance(value, bool) or not isinstance(value, int):
        return None
    return value if low <= value <= high else None


def advantage_series(values) -> list[int] | None:
    """radiant_gold_adv or radiant_xp_adv as stored: every entry a 32-bit integer, at most 600 entries; else None."""
    if not isinstance(values, list) or len(values) > MAX_SERIES_ENTRIES:
        return None
    numbers = [whole(value, INT_MIN, INT_MAX) for value in values]
    return None if any(number is None for number in numbers) else numbers


def side_name(radiant: bool) -> str:
    return "RADIANT" if radiant else "DIRE"


def objective_event(entry: dict):
    time_seconds, kind = entry["time"], entry.get("type")
    slot = whole(entry.get("player_slot"), 0, 255)
    slot_side = None if slot is None else side_name(slot < 128)
    team = whole(entry.get("team"), 2, 3)
    team_side = None if team is None else side_name(team == 2)
    if kind == "building_kill":
        key = str(entry.get("key") or "")
        buildings = (("tower", "tower"), ("rax", "barracks"), ("fort", "ancient"))
        what = next((name for token, name in buildings if token in key), None)
        gaining_sides = (("goodguys", "DIRE"), ("badguys", "RADIANT"))
        gainer = next((side for token, side in gaining_sides if token in key), None)
        if what and gainer:
            return time_seconds, what, gainer, slot, key[:80]
    if kind == "CHAT_MESSAGE_ROSHAN_KILL":
        return time_seconds, "roshan", team_side, slot, None
    if kind == "CHAT_MESSAGE_MINIBOSS_KILL":
        return time_seconds, "tormentor", team_side, slot, None
    if kind == "CHAT_MESSAGE_AEGIS":
        return time_seconds, "aegis", slot_side, slot, None
    if kind == "CHAT_MESSAGE_FIRSTBLOOD":
        return time_seconds, "first_blood", slot_side, slot, None
    return None


def game_objectives(payload: dict) -> list[dict]:
    """The stored objectives in sequence order, checked independently of the replay comparison."""
    if whole(payload.get("version"), 1) is None or not isinstance(payload.get("objectives"), list):
        return []
    found = []
    for entry in payload["objectives"]:
        if not isinstance(entry, dict) or isinstance(entry.get("time"), bool) or not isinstance(entry.get("time"), int):
            continue
        objective = objective_event(entry)
        if objective is not None:
            found.append(objective)
    found.sort(key=lambda objective: objective[0])  # stable: events of the same second keep the payload order
    return [{"timeSeconds": t, "objective": o, "side": s, "playerSlot": p, "building": b}
            for t, o, s, p, b in found[:32768]]


# Features ----------------------------------------------------------------------------------------------------------

def minute_features(gold_adv: list[int], xp_adv: list[int], objectives: list[dict], minute: int) -> dict[str, float]:
    """The eight features of section 20 at minute m (second 60 m); objectives in seq order."""
    gold_lead = gold_adv[minute] / LEAD_SCALE
    xp_lead = xp_adv[minute] / LEAD_SCALE
    minute_value = minute / MINUTE_SCALE
    limit = 60 * minute
    tower_lead = barracks_lead = 0
    aegis_event = None
    for objective in objectives:
        time_seconds = objective["timeSeconds"]
        if time_seconds > limit:
            continue
        sign = SIDE_SIGN.get(objective["side"], 0)
        if objective["objective"] == "tower":
            tower_lead += sign
        elif objective["objective"] == "barracks":
            barracks_lead += sign
        elif objective["objective"] == "aegis" and time_seconds > limit - AEGIS_SECONDS:
            # the latest event in the window; of events in the same second the later one in seq order
            if aegis_event is None or time_seconds >= aegis_event["timeSeconds"]:
                aegis_event = objective
    aegis = 0 if aegis_event is None else SIDE_SIGN.get(aegis_event["side"], 0)
    return {
        "gold_lead": gold_lead,
        "xp_lead": xp_lead,
        "minute": minute_value,
        "gold_lead_x_minute": gold_lead * minute_value,
        "xp_lead_x_minute": xp_lead * minute_value,
        "tower_lead": float(tower_lead),
        "barracks_lead": float(barracks_lead),
        "aegis": float(aegis),
    }


def game_inputs(payload: dict) -> tuple[list[int], list[int], list[dict]] | None:
    """The stored arrays and objectives of one game; None when a curve is missing or empty (no line)."""
    gold_adv = advantage_series(payload.get("radiant_gold_adv"))
    xp_adv = advantage_series(payload.get("radiant_xp_adv"))
    if not gold_adv or not xp_adv:
        return None
    return gold_adv, xp_adv, game_objectives(payload)


def game_rows(payload: dict) -> np.ndarray | None:
    """One row per minute 0..n-1 with the features in FEATURE_ORDER; None when the game has no line."""
    inputs = game_inputs(payload)
    if inputs is None:
        return None
    gold_adv, xp_adv, objectives = inputs
    minutes = min(len(gold_adv), len(xp_adv))
    rows = [minute_features(gold_adv, xp_adv, objectives, minute) for minute in range(minutes)]
    return np.array([[row[name] for name in FEATURE_ORDER] for row in rows], dtype=np.float64)


# Season data -------------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Season:
    season_id: str
    dataset: str
    features: np.ndarray  # rows x len(FEATURE_ORDER)
    labels: np.ndarray  # 1.0 when Radiant won the row's game
    minutes: np.ndarray
    games: np.ndarray  # position of the row's game in match_ids
    leagues: np.ndarray
    match_ids: list[int]
    events: list[dict]  # leagueId, event, games, rows; in manifest order
    skipped: list[dict]


def event_rows_from_cache(event: dict, cache: RawCache, index: dict, seen: set[int], skipped: list[dict]):
    for series in event["series"]:
        for listed in series["games"]:
            match_id = int(listed["match_id"])
            if match_id in seen:
                skipped.append({"matchId": match_id, "reason": "listed twice"})
                continue
            seen.add(match_id)
            if not cache.has(match_id, index):
                skipped.append({"matchId": match_id, "reason": "not in the cache"})
                continue
            payload = cache.read(match_id, index)
            if not isinstance(payload.get("radiant_win"), bool):
                skipped.append({"matchId": match_id, "reason": "no radiant_win"})
                continue
            rows = game_rows(payload)
            if rows is None:
                skipped.append({"matchId": match_id, "reason": "no gold or XP curve"})
                continue
            yield match_id, payload["radiant_win"], rows


def load_season(cache: RawCache, manifest_path: Path) -> Season:
    """Every game the manifest lists, from the raw cache; one with no result or no curve is skipped and listed."""
    manifest = json.loads(manifest_path.read_text(encoding="utf-8"))
    index = cache.index()
    blocks, labels, minutes, games, leagues = [], [], [], [], []
    match_ids: list[int] = []
    events: list[dict] = []
    skipped: list[dict] = []
    seen: set[int] = set()
    for event in manifest["events"]:
        league = int(event["league_id"])
        event_games = event_rows = 0
        for match_id, radiant_won, rows in event_rows_from_cache(event, cache, index, seen, skipped):
            position = len(match_ids)
            match_ids.append(match_id)
            blocks.append(rows)
            labels.append(np.full(len(rows), 1.0 if radiant_won else 0.0))
            minutes.append(np.arange(len(rows)))
            games.append(np.full(len(rows), position))
            leagues.append(np.full(len(rows), league))
            event_games += 1
            event_rows += len(rows)
        events.append({"leagueId": league, "event": event["name"], "games": event_games, "rows": event_rows})
    return Season(
        season_id=str(manifest.get("season_id")),
        dataset=str(manifest.get("dataset")),
        features=np.vstack(blocks),
        labels=np.concatenate(labels),
        minutes=np.concatenate(minutes).astype(np.int64),
        games=np.concatenate(games).astype(np.int64),
        leagues=np.concatenate(leagues).astype(np.int64),
        match_ids=match_ids,
        events=events,
        skipped=skipped,
    )


def columns(names) -> list[int]:
    return [FEATURE_ORDER.index(name) for name in names]


# Fitting -----------------------------------------------------------------------------------------------------------

@dataclass(frozen=True)
class Fit:
    bias: float
    weights: np.ndarray
    iterations: int


def sigmoid(values: np.ndarray | float) -> np.ndarray | float:
    clipped = np.clip(values, -40, 40)
    return 1.0 / (1.0 + np.exp(-clipped))


def fit_logistic(features: np.ndarray, labels: np.ndarray, l2: float = L2, *,
                 max_iterations: int = 100, tolerance: float = 1e-10) -> Fit:
    """Minimises mean log loss + l2 / 2 * ||weights||^2 (bias unpenalised) by Newton's method from zeros."""
    rows, count = features.shape
    if rows == 0 or labels.min() == labels.max():
        raise ValueError("the training rows need both outcomes (the unpenalised bias has no finite optimum)")
    design = np.hstack([np.ones((rows, 1)), features])
    penalty = np.full(count + 1, float(l2))
    penalty[0] = 0.0

    def objective(beta: np.ndarray) -> float:
        z = design @ beta
        return float(np.mean(np.logaddexp(0.0, z) - labels * z) + 0.5 * np.sum(penalty * beta * beta))

    beta = np.zeros(count + 1)
    current = objective(beta)
    for iteration in range(1, max_iterations + 1):
        probabilities = sigmoid(design @ beta)
        gradient = design.T @ (probabilities - labels) / rows + penalty * beta
        hessian = (design.T * (probabilities * (1.0 - probabilities))) @ design / rows + np.diag(penalty)
        step = np.linalg.solve(hessian, gradient)
        if np.max(np.abs(step)) <= tolerance:
            beta = beta - step
            return Fit(bias=float(beta[0]), weights=beta[1:].copy(), iterations=iteration)
        scale = 1.0
        while True:
            candidate = beta - scale * step
            value = objective(candidate)
            if value <= current or scale < 1e-6:
                break
            scale *= 0.5
        beta, current = candidate, value
    raise RuntimeError(f"logistic regression did not converge in {max_iterations} iterations")


def predict(fit: Fit, features: np.ndarray) -> np.ndarray:
    return sigmoid(features @ fit.weights + fit.bias)


# Validation --------------------------------------------------------------------------------------------------------

def metrics(probabilities: np.ndarray, labels: np.ndarray, *, log_loss: bool = True) -> dict:
    """Brier score, log loss (None when not defined) and accuracy at 0.5 (ACCURACY_RULE)."""
    rows = len(labels)
    if rows == 0:
        return {"rows": 0, "brier": None, "logLoss": None, "accuracy": None}
    brier = float(np.mean((probabilities - labels) ** 2))
    loss = None
    if log_loss:
        clipped = np.clip(probabilities, LOG_LOSS_EPS, 1.0 - LOG_LOSS_EPS)
        loss = float(-np.mean(labels * np.log(clipped) + (1.0 - labels) * np.log(1.0 - clipped)))
    accuracy = float(np.mean((probabilities >= 0.5) == (labels >= 0.5)))  # labels are 0.0 or 1.0
    return {"rows": rows, "brier": brier, "logLoss": loss, "accuracy": accuracy}


def bucket_mask(minutes: np.ndarray, low: int, high: int | None) -> np.ndarray:
    return (minutes >= low) & (minutes <= high) if high is not None else minutes >= low


def bucket_metrics(probabilities: np.ndarray, season: Season, *, log_loss: bool = True) -> dict:
    result = {}
    for label, low, high in BUCKETS:
        mask = bucket_mask(season.minutes, low, high)
        entry = metrics(probabilities[mask], season.labels[mask], log_loss=log_loss)
        entry["games"] = int(len(np.unique(season.games[mask])))
        result[label] = entry
    return result


def calibration_table(probabilities: np.ndarray, labels: np.ndarray) -> list[dict]:
    """Ten bins of predicted probability [0, 0.1), ..., [0.9, 1.0]."""
    bins = np.searchsorted(CALIBRATION_EDGES, probabilities, side="right")
    table = []
    for position in range(10):
        mask = bins == position
        count = int(mask.sum())
        table.append({
            "bin": f"{position / 10:.1f}-{(position + 1) / 10:.1f}",
            "rows": count,
            "meanPredicted": float(probabilities[mask].mean()) if count else None,
            "observedRadiantWinRate": float(labels[mask].mean()) if count else None,
        })
    return table


def gold_sign_probabilities(season: Season) -> np.ndarray:
    """'The side ahead in gold wins': 1 when Radiant leads, 0 when Dire leads, 0.5 at an even lead."""
    lead = season.features[:, FEATURE_ORDER.index("gold_lead")]
    return np.where(lead > 0, 1.0, np.where(lead < 0, 0.0, 0.5))


def cross_validate(season: Season, names, l2: float = L2) -> tuple[np.ndarray, list[Fit]]:
    """Leave one event out: each event's rows are scored by a model fitted on the other events only."""
    selected = season.features[:, columns(names)]
    predictions = np.full(len(season.labels), np.nan)
    fits = []
    for event in season.events:
        test = season.leagues == event["leagueId"]
        if not test.any():
            raise ValueError(f"event {event['leagueId']} has no rows")
        fit = fit_logistic(selected[~test], season.labels[~test], l2)
        predictions[test] = predict(fit, selected[test])
        fits.append(fit)
    return predictions, fits


def evaluate(season: Season, probabilities: np.ndarray, *, log_loss: bool = True,
             fits: list[Fit] | None = None, names=None) -> dict:
    folds = []
    for position, event in enumerate(season.events):
        mask = season.leagues == event["leagueId"]
        fold = {"leagueId": event["leagueId"], "event": event["event"], "games": event["games"]}
        fold.update(metrics(probabilities[mask], season.labels[mask], log_loss=log_loss))
        if fits is not None:
            fold["bias"] = fits[position].bias
            fold["weights"] = {name: float(weight) for name, weight in zip(names, fits[position].weights)}
        folds.append(fold)
    return {
        "overall": metrics(probabilities, season.labels, log_loss=log_loss),
        "buckets": bucket_metrics(probabilities, season, log_loss=log_loss),
        "calibration": calibration_table(probabilities, season.labels),
        "folds": folds,
    }


def adopt_objectives(base: dict, with_objectives: dict) -> bool:
    """The objective features are adopted only when they lower both the pooled log loss and the Brier score."""
    return (with_objectives["logLoss"] < base["logLoss"]) and (with_objectives["brier"] < base["brier"])


def rounded(value, places: int = 6):
    """Metrics in the summaries are rounded for reading; weights are never rounded."""
    if isinstance(value, float):
        return round(value, places)
    if isinstance(value, dict):
        return {key: rounded(item, places) for key, item in value.items()}
    if isinstance(value, list):
        return [rounded(item, places) for item in value]
    return value


# Model file and scoring --------------------------------------------------------------------------------------------

def model_payload(*, fit: Fit, names, created_at: str, training: dict, validation: dict) -> dict:
    return {
        "modelVersion": MODEL_VERSION,
        "modelType": MODEL_TYPE,
        "target": TARGET,
        "createdAtUtc": created_at,
        "bias": float(fit.bias),
        "features": [{"name": name, "weight": float(weight)} for name, weight in zip(names, fit.weights)],
        "training": training,
        "validation": validation,
    }


def load_model(path: Path) -> dict:
    model = json.loads(Path(path).read_text(encoding="utf-8"))
    if model.get("modelType") != MODEL_TYPE or model.get("target") != TARGET:
        raise ValueError(f"{path} is not a {MODEL_TYPE} model of {TARGET}")
    for feature in model["features"]:
        if feature.get("name") not in FEATURE_ORDER:
            raise ValueError(f"unknown feature {feature.get('name')!r} in {path}")
    return model


def score_z(model: dict, features: dict[str, float]) -> float:
    """z = bias + sum(weight_i * feature_i): from the bias, each product added in the file's order (as the backend)."""
    z = float(model["bias"])
    for feature in model["features"]:
        name = feature["name"]
        if name not in FEATURE_ORDER:
            raise ValueError(f"unknown feature {name!r}")
        z += float(feature["weight"]) * features[name]
    return z


def probability(z: float) -> float:
    """p = 1 / (1 + exp(-z)); exp overflows to infinity (p = 0) as in Java."""
    try:
        return 1.0 / (1.0 + math.exp(-z))
    except OverflowError:
        return 0.0


def round_percent(p: float) -> Decimal:
    """100 p rounded to two decimals, half away from zero, from the double's shortest decimal form."""
    return Decimal(repr(100.0 * p)).quantize(Decimal("0.01"), rounding=ROUND_HALF_UP)


def score_game(model: dict, gold_adv: list[int], xp_adv: list[int], objectives: list[dict]) -> list[Decimal] | None:
    """timeline.winProbability.radiant for stored arrays and objectives; None when a curve is empty."""
    if not gold_adv or not xp_adv:
        return None
    return [round_percent(probability(score_z(model, minute_features(gold_adv, xp_adv, objectives, minute))))
            for minute in range(min(len(gold_adv), len(xp_adv)))]


def score_payload(model: dict, payload: dict) -> list[Decimal] | None:
    inputs = game_inputs(payload)
    return None if inputs is None else score_game(model, *inputs)


# Commands ----------------------------------------------------------------------------------------------------------

def display_path(path: Path) -> str:
    try:
        return Path(path).resolve().relative_to(REPO_ROOT).as_posix()
    except ValueError:
        return str(path)


def train(cache: RawCache, manifest: Path, output: Path, report: Path, *, l2: float = L2) -> dict:
    season = load_season(cache, manifest)
    labels = season.labels
    candidates = {"goldOnly": GOLD_ONLY_FEATURES, "base": BASE_FEATURES, "baseObjectives": OBJECTIVE_FEATURES}
    results = {
        "constant50": evaluate(season, np.full(len(labels), 0.5)),
        "goldSign": evaluate(season, gold_sign_probabilities(season), log_loss=False),
    }
    for name, names in candidates.items():
        predictions, fits = cross_validate(season, names, l2)
        results[name] = evaluate(season, predictions, fits=fits, names=names)
    for name, result in results.items():
        result["description"] = MODEL_DESCRIPTIONS[name]
        result["features"] = list(candidates.get(name, ("gold_lead",) if name == "goldSign" else ()))

    adopted = adopt_objectives(results["base"]["overall"], results["baseObjectives"]["overall"])
    chosen = "baseObjectives" if adopted else "base"
    chosen_names = candidates[chosen]
    final = fit_logistic(season.features[:, columns(chosen_names)], labels, l2)
    created_at = datetime.now(UTC).strftime("%Y-%m-%dT%H:%M:%SZ")

    def short(name: str) -> dict:
        overall = results[name]["overall"]
        return {"logLoss": overall["logLoss"], "brier": overall["brier"]}

    decision = {"rule": ADOPTION_RULE, "adopted": adopted, "chosenModel": chosen,
                "base": short("base"), "baseObjectives": short("baseObjectives")}
    radiant_games = int(labels[season.minutes == 0].sum())  # every game has a minute 0 row
    training = {
        "season": season.season_id,
        "dataset": season.dataset,
        "source": "OpenDota match payloads of the replay cache: radiant_gold_adv, radiant_xp_adv, objectives, "
                  "radiant_win",
        "games": len(season.match_ids),
        "rows": int(len(labels)),
        "radiantWinGames": radiant_games,
        "events": season.events,
        "featureSet": chosen,
        "l2": l2,
        "l2Form": L2_FORM,
        "solver": SOLVER,
        "iterations": final.iterations,
    }
    baselines = ("constant50", "goldSign", "goldOnly")
    validation = {
        "scheme": "leave one event out: eight folds by league_id, no game in both training and test; "
                  "held-out predictions pooled",
        "accuracyRule": ACCURACY_RULE,
        "chosenModel": chosen,
        "folds": [{key: fold[key] for key in ("leagueId", "event", "games", "rows", "brier", "logLoss", "accuracy")}
                  for fold in results[chosen]["folds"]],
        "models": {name: {"description": results[name]["description"], "features": results[name]["features"],
                          "overall": results[name]["overall"], "buckets": results[name]["buckets"]}
                   for name in (chosen, *baselines)},
        "objectiveFeatures": decision,
        "calibration": results[chosen]["calibration"],
    }
    model = model_payload(fit=final, names=chosen_names, created_at=created_at,
                          training=training, validation=rounded(validation))
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text(json.dumps(model, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")

    in_sample = metrics(predict(final, season.features[:, columns(chosen_names)]), labels)
    full_report = {
        "modelVersion": MODEL_VERSION,
        "createdAtUtc": created_at,
        "season": season.season_id,
        "dataset": season.dataset,
        "data": {"games": len(season.match_ids), "rows": int(len(labels)), "radiantWinGames": radiant_games,
                 "radiantWinRows": int(labels.sum()), "events": season.events, "skipped": season.skipped},
        "settings": {"l2": l2, "l2Form": L2_FORM, "solver": SOLVER, "accuracyRule": ACCURACY_RULE,
                     "logLossClip": LOG_LOSS_EPS, "buckets": [label for label, _, _ in BUCKETS],
                     "calibrationBins": 10, "scheme": validation["scheme"]},
        "models": rounded(results, 8),
        "decision": rounded(decision, 8),
        "finalModel": {
            "features": list(chosen_names),
            "bias": final.bias,
            "weights": {name: float(weight) for name, weight in zip(chosen_names, final.weights)},
            "iterations": final.iterations,
            "inSample": rounded(in_sample, 8),
            "note": "in-sample numbers of the shipped model, for reference only; the cross-validated ones are reported",
        },
    }
    report.parent.mkdir(parents=True, exist_ok=True)
    report.write_text(json.dumps(full_report, indent=2, ensure_ascii=False) + "\n", encoding="utf-8")
    return {"season": season, "results": results, "decision": decision, "final": final, "names": chosen_names}


def train_command(args: argparse.Namespace) -> None:
    outcome = train(RawCache(Path(args.cache)), Path(args.manifest), Path(args.output), Path(args.report),
                    l2=args.l2)
    season, results = outcome["season"], outcome["results"]
    print(f"season {season.season_id}: {len(season.match_ids)} games, {len(season.labels)} rows, "
          f"{len(season.events)} events, {len(season.skipped)} skipped")
    print("leave one event out, pooled   brier  log loss  accuracy")
    for name in ("constant50", "goldSign", "goldOnly", "base", "baseObjectives"):
        overall = results[name]["overall"]
        loss = "-" if overall["logLoss"] is None else f"{overall['logLoss']:.4f}"
        print(f"  {name:<28}{overall['brier']:.4f}  {loss:>8}  {overall['accuracy']:.4f}")
    decision = outcome["decision"]
    print(f"objective features adopted: {'yes' if decision['adopted'] else 'no'}; "
          f"shipped {decision['chosenModel']} ({', '.join(outcome['names'])})")
    print(f"wrote {display_path(Path(args.output))} and {display_path(Path(args.report))}")


def score_command(args: argparse.Namespace) -> None:
    model = load_model(Path(args.model))
    cache = RawCache(Path(args.cache))
    index = cache.index()
    if not cache.has(args.match, index):
        raise SystemExit(f"match {args.match} is not in the cache {display_path(Path(args.cache))}")
    payload = cache.read(args.match, index)
    values = score_payload(model, payload)
    outcome = {True: "Radiant won", False: "Dire won"}.get(payload.get("radiant_win"), "no result")
    if values is None:
        print(f"match {args.match}: {model['modelVersion']}, no line (no gold or XP curve)")
        return
    print(f"match {args.match}: {model['modelVersion']}, Radiant chance per minute, {len(values)} minutes, {outcome}")
    for start in range(0, len(values), 10):
        print(f"{start:>4}  " + " ".join(f"{value:>6}" for value in values[start:start + 10]))


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description="Train, validate and score the DotaOps win probability model.")
    subparsers = parser.add_subparsers(dest="command", required=True)

    train_parser = subparsers.add_parser("train", help="Validate by event, fit on the season and write the model.")
    train_parser.add_argument("--cache", default=str(DEFAULT_CACHE))
    train_parser.add_argument("--manifest", default=str(DEFAULT_MANIFEST))
    train_parser.add_argument("--output", default=str(DEFAULT_MODEL))
    train_parser.add_argument("--report", default=str(DEFAULT_REPORT))
    train_parser.add_argument("--l2", type=float, default=L2)
    train_parser.set_defaults(func=train_command)

    score_parser = subparsers.add_parser("score", help="Print the per-minute line of one cached match.")
    score_parser.add_argument("--match", type=int, required=True)
    score_parser.add_argument("--cache", default=str(DEFAULT_CACHE))
    score_parser.add_argument("--model", default=str(DEFAULT_MODEL))
    score_parser.set_defaults(func=score_command)
    return parser


def main() -> None:
    args = build_parser().parse_args()
    args.func(args)


if __name__ == "__main__":
    main()

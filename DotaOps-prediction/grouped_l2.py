"""Draft model with one L2 strength per feature group, trained to convergence.

`draft_model.py` trains every weight with the same L2 strength and a fixed number of Adam steps, then repairs the
scale of the scores with a calibration step. This script keeps the same features and the same model file layout, so
the application reads its output unchanged, and changes two things:

- the hero weights, the ally-pair weights and the counter weights each get their own L2 strength;
- the fit runs to convergence (L-BFGS), so the scores need no calibration and no second model to average with.

Commands, run from this folder (they need `archive/`):

    python grouped_l2.py select                      # compare L2 settings by 5-fold CV inside the train drafts
    python grouped_l2.py test                        # train on the train drafts, score the test drafts once
    python grouped_l2.py select --all-labels         # the same comparison over every labeled draft
    python grouped_l2.py train --output models/draft_grouped_l2.json   # train on every labeled draft
    python grouped_l2.py nested                      # nested cross-validation over every labeled draft

`select` without `--all-labels` never reads the test labels, and `test` uses the setting it chose. That pair is the
fair comparison with an older model file (`--compare`). The shipped model is trained on three times as many drafts,
which need less regularization, so its setting comes from `select --all-labels`.

`nested` measures that whole procedure without the optimism of `select --all-labels`: each of five folds is scored
by a model whose L2 strengths were chosen by cross-validation inside the other four folds only.
"""

from __future__ import annotations

import argparse
import json
import math
import time
from concurrent.futures import ProcessPoolExecutor
from datetime import UTC, datetime
from pathlib import Path

import numpy as np

from draft_model import UNKNOWN_HERO_ID, collect_hero_ids, load_draft_table, load_hero_names, load_match_labels

HERE = Path(__file__).resolve().parent
# L2 for heroes, ally pairs and counters, chosen on 9 December 2026:
TEST_L2 = (1e-4, 0.01, 0.01)  # by `select`, inside the 49,999 train drafts
# by `select --all-labels`, over all 149,999 labeled drafts: 0.003 and 0.005 are tied within 0.0001 of log loss,
# and the firmer one was taken
TRAIN_L2 = (1e-4, 0.005, 0.005)
FOLDS = 5
INNER_FOLDS = 3
SEED = 20261209
PAIR_L2 = (0.003, 0.005, 0.01, 0.03)
NESTED_SETTINGS = [(1e-4, allies, counters) for allies in PAIR_L2 for counters in PAIR_L2]


class Space:
    """The feature layout that `draft_model.py` and the application share: heroes, ally pairs, counters."""

    def __init__(self, hero_ids: list[int]):
        self.hero_ids = [int(hero_id) for hero_id in hero_ids]
        count = self.count = len(self.hero_ids)
        self.lookup = np.full(max(self.hero_ids) + 1, self.hero_ids.index(UNKNOWN_HERO_ID), dtype=np.int64)
        for position, hero_id in enumerate(self.hero_ids):
            self.lookup[hero_id] = position
        self.pair_offset = count
        self.counter_offset = count + count * (count - 1) // 2
        self.size = self.counter_offset + count * count
        self.group = np.zeros(self.size, dtype=np.int8)  # 0 heroes, 1 ally pairs, 2 counters
        self.group[self.pair_offset : self.counter_offset] = 1
        self.group[self.counter_offset :] = 2

    def rows(self, radiant: np.ndarray, dire: np.ndarray) -> tuple[np.ndarray, np.ndarray]:
        """Feature indices and values of every draft: 80 entries per row."""
        count = self.count
        a = self.lookup[np.clip(radiant, 0, len(self.lookup) - 1)]
        b = self.lookup[np.clip(dire, 0, len(self.lookup) - 1)]
        rows = len(a)
        indices = [a, b]
        values = [np.ones((rows, 5)), -np.ones((rows, 5))]
        for team, sign in ((a, 1.0), (b, -1.0)):
            for first in range(5):
                for second in range(first + 1, 5):
                    low = np.minimum(team[:, first], team[:, second])
                    high = np.maximum(team[:, first], team[:, second])
                    pair = (low * (2 * count - low - 1)) // 2 + (high - low - 1)
                    indices.append((self.pair_offset + pair)[:, None])
                    values.append(np.full((rows, 1), sign))
        for first in range(5):
            for second in range(5):
                indices.append((self.counter_offset + a[:, first] * count + b[:, second])[:, None])
                values.append(np.ones((rows, 1)))
                indices.append((self.counter_offset + b[:, second] * count + a[:, first])[:, None])
                values.append(-np.ones((rows, 1)))
        return np.hstack(indices).astype(np.int64), np.hstack(values)

    def l2(self, heroes: float, allies: float, counters: float) -> np.ndarray:
        return np.choose(self.group, [heroes, allies, counters]).astype(np.float64)


def sigmoid(values: np.ndarray) -> np.ndarray:
    return 1.0 / (1.0 + np.exp(-np.clip(values, -40.0, 40.0)))


def scores(weights: np.ndarray, bias: float, indices: np.ndarray, values: np.ndarray) -> np.ndarray:
    return (weights[indices] * values).sum(axis=1) + bias


def lbfgs_direction(gradient: np.ndarray, steps: list[np.ndarray], changes: list[np.ndarray]) -> np.ndarray:
    """The L-BFGS search direction from the stored steps and gradient changes (two-loop recursion)."""
    direction = gradient.copy()
    alphas = []
    for step, change in reversed(list(zip(steps, changes))):
        alpha = step.dot(direction) / change.dot(step)
        alphas.append(alpha)
        direction -= alpha * change
    if steps:
        direction *= steps[-1].dot(changes[-1]) / changes[-1].dot(changes[-1])
    for (step, change), alpha in zip(zip(steps, changes), reversed(alphas)):
        direction += step * (alpha - change.dot(direction) / change.dot(step))
    return -direction


def backtracking_line_search(objective, x: np.ndarray, direction: np.ndarray, loss: float,
                             slope: float) -> tuple[float, float, np.ndarray]:
    """Halves the step until the Armijo condition holds. Returns the step length and the new loss and gradient."""
    length = 1.0
    while True:
        new_loss, new_gradient = objective(x + length * direction)
        if new_loss <= loss + 1e-4 * length * slope or length < 1e-10:
            return length, new_loss, new_gradient
        length *= 0.5


def remember_step(steps: list[np.ndarray], changes: list[np.ndarray], step: np.ndarray, change: np.ndarray,
                  memory: int) -> None:
    """Keeps the last `memory` pairs whose curvature is positive."""
    if change.dot(step) > 1e-12:
        steps.append(step)
        changes.append(change)
        if len(steps) > memory:
            steps.pop(0)
            changes.pop(0)


def fit(indices: np.ndarray, values: np.ndarray, labels: np.ndarray, l2: np.ndarray, size: int,
        *, iterations: int = 300, tolerance: float = 1e-7, memory: int = 12) -> tuple[np.ndarray, float]:
    """Minimizes the mean log loss plus 0.5 * sum(l2 * weight^2) with L-BFGS. The bias is not penalized."""
    rows = len(labels)
    flat = indices.ravel()
    x = np.zeros(size + 1)
    x[-1] = math.log(labels.mean() / (1.0 - labels.mean()))

    def objective(point: np.ndarray) -> tuple[float, np.ndarray]:
        weights, bias = point[:-1], point[-1]
        z = scores(weights, bias, indices, values)
        errors = sigmoid(z) - labels
        loss = float(np.mean(np.logaddexp(0.0, z) - labels * z) + 0.5 * np.sum(l2 * weights * weights))
        gradient = np.bincount(flat, weights=(errors[:, None] * values).ravel(), minlength=size) / rows + l2 * weights
        return loss, np.concatenate([gradient, [errors.mean()]])

    loss, gradient = objective(x)
    steps: list[np.ndarray] = []
    changes: list[np.ndarray] = []
    for _ in range(iterations):
        direction = lbfgs_direction(gradient, steps, changes)
        slope = gradient.dot(direction)
        if slope > 0:
            direction, slope, steps, changes = -gradient, -gradient.dot(gradient), [], []
        length, new_loss, new_gradient = backtracking_line_search(objective, x, direction, loss, slope)
        step = length * direction
        remember_step(steps, changes, step, new_gradient - gradient, memory)
        converged = loss - new_loss < tolerance * max(1.0, abs(loss))
        x, loss, gradient = x + step, new_loss, new_gradient
        if converged:
            break
    return x[:-1], float(x[-1])


def metrics(probabilities: np.ndarray, labels: np.ndarray) -> dict[str, float]:
    p = np.clip(probabilities, 1e-15, 1.0 - 1e-15)
    order = np.argsort(p, kind="mergesort")
    ranks = np.empty(len(p))
    ranks[order] = np.arange(1, len(p) + 1)
    positive = labels == 1
    positives = int(positive.sum())
    negatives = len(labels) - positives
    return {
        "accuracy": float(np.mean((p >= 0.5) == positive)),
        "auc": float((ranks[positive].sum() - positives * (positives + 1) / 2) / (positives * negatives)),
        "log_loss": float(-np.mean(labels * np.log(p) + (1.0 - labels) * np.log(1.0 - p))),
        "brier": float(np.mean((p - labels) ** 2)),
    }


def show(name: str, result: dict[str, float]) -> None:
    print(f"{name:<52} accuracy={result['accuracy']:.4f} auc={result['auc']:.4f} "
          f"log_loss={result['log_loss']:.4f} brier={result['brier']:.4f}", flush=True)


def cross_validate(space: Space, indices: np.ndarray, values: np.ndarray, labels: np.ndarray,
                   l2: tuple[float, float, float], *, heroes_only: bool = False) -> dict[str, float]:
    fold = np.random.default_rng(SEED).permutation(len(labels)) % FOLDS
    if heroes_only:
        values = values * (space.group[indices] == 0)
    held_out = np.zeros(len(labels))
    for number in range(FOLDS):
        test = fold == number
        weights, bias = fit(indices[~test], values[~test], labels[~test], space.l2(*l2), space.size)
        held_out[test] = sigmoid(scores(weights, bias, indices[test], values[test]))
    return metrics(held_out, labels)


def load(archive: Path, *, with_test: bool):
    """The train drafts and, when asked, the test drafts: (radiant, dire, labels) each, plus the hero ids."""
    files = [archive / "players.csv", archive / "test_player.csv"]
    hero_ids = collect_hero_ids(files)
    train = load_draft_table(files[:1], load_match_labels(archive / "match.csv"), hero_ids)
    tables = [(train.radiant, train.dire, train.labels.astype(np.float64))]
    if with_test:
        test = load_draft_table(files[1:], load_match_labels(archive / "test_labels.csv"), hero_ids)
        tables.append((test.radiant, test.dire, test.labels.astype(np.float64)))
    return hero_ids, tables


def file_probabilities(model: dict, radiant: np.ndarray, dire: np.ndarray) -> np.ndarray:
    """Scores a model file the way the application does for a team A on Radiant."""
    components = model["components"] if model.get("model_type") == "ensemble" else [model]
    total, weight_sum = 0.0, 0.0
    for component in components:
        indices, values = Space(component["hero_ids"]).rows(radiant, dire)
        z = scores(np.array(component["weights"]), component["bias"], indices, values)
        calibration = component.get("calibration")
        if calibration:
            z = calibration["scale"] * z + calibration["offset"]
        weight = float(component.get("component_weight", 1.0))
        total = total + weight * sigmoid(z)
        weight_sum += weight
    return total / weight_sum


def select_command(args: argparse.Namespace) -> None:
    hero_ids, tables = load(args.archive, with_test=args.all_labels)
    radiant = np.vstack([table[0] for table in tables])
    dire = np.vstack([table[1] for table in tables])
    labels = np.concatenate([table[2] for table in tables])
    space = Space(hero_ids)
    indices, values = space.rows(radiant, dire)
    scope = "every labeled draft" if args.all_labels else "train drafts; the test drafts are not read"
    print(f"{len(labels)} drafts, {FOLDS}-fold cross-validation ({scope})")
    show("heroes only", cross_validate(space, indices, values, labels, (1e-4, 1.0, 1.0), heroes_only=True))
    for single in (0.003, 0.01, 0.02, 0.05):
        show(f"one L2 for every weight: {single}", cross_validate(space, indices, values, labels, (single,) * 3))
    pairs = (0.003, 0.005, 0.01, 0.03)
    settings = [(1e-4, allies, counters) for allies in pairs for counters in pairs]
    settings += [(0.0, 0.01, 0.01), (1e-3, 0.01, 0.01)]
    results = []
    for heroes, allies, counters in settings:
        result = cross_validate(space, indices, values, labels, (heroes, allies, counters))
        results.append((result["log_loss"], heroes, allies, counters, result))
        show(f"heroes={heroes} allies={allies} counters={counters}", result)
    results.sort(key=lambda entry: entry[0])
    print("lowest log loss:")
    for _, heroes, allies, counters, result in results[:3]:
        show(f"heroes={heroes} allies={allies} counters={counters}", result)


def test_command(args: argparse.Namespace) -> None:
    hero_ids, [(radiant, dire, labels), (test_radiant, test_dire, test_labels)] = load(args.archive, with_test=True)
    space = Space(hero_ids)
    indices, values = space.rows(radiant, dire)
    weights, bias = fit(indices, values, labels, space.l2(*args.l2), space.size)
    probabilities = sigmoid(scores(weights, bias, *space.rows(test_radiant, test_dire)))
    print(f"trained on {len(labels)} drafts, tested on {len(test_labels)} drafts")
    show(f"grouped L2 {tuple(args.l2)}", metrics(probabilities, test_labels))
    show("always the Radiant rate of the train drafts", metrics(np.full(len(test_labels), labels.mean()), test_labels))
    if args.compare and args.compare.exists():
        old = file_probabilities(json.loads(args.compare.read_text(encoding="utf-8")), test_radiant, test_dire)
        show(str(args.compare.name), metrics(old, test_labels))
        clip = lambda p: np.clip(p, 1e-15, 1.0 - 1e-15)  # noqa: E731
        loss = lambda p: -(test_labels * np.log(clip(p)) + (1.0 - test_labels) * np.log(1.0 - clip(p)))  # noqa: E731
        hit = lambda p: ((p >= 0.5) == (test_labels == 1)).astype(np.float64)  # noqa: E731
        loss_gap, hit_gap = loss(probabilities) - loss(old), hit(probabilities) - hit(old)
        samples = np.random.default_rng(1).integers(0, len(test_labels), (2000, len(test_labels)))
        low, high = np.percentile(loss_gap[samples].mean(axis=1), [2.5, 97.5])
        print(f"log loss, new minus old: {loss_gap.mean():+.5f} (95 % interval {low:+.5f} to {high:+.5f})")
        low, high = np.percentile(hit_gap[samples].mean(axis=1), [2.5, 97.5])
        print(f"accuracy, new minus old: {hit_gap.mean():+.4f} (95 % interval {low:+.4f} to {high:+.4f})")


def train_command(args: argparse.Namespace) -> None:
    hero_ids, tables = load(args.archive, with_test=True)
    radiant = np.vstack([table[0] for table in tables])
    dire = np.vstack([table[1] for table in tables])
    labels = np.concatenate([table[2] for table in tables])
    space = Space(hero_ids)
    indices, values = space.rows(radiant, dire)
    started = time.time()
    held_out = cross_validate(space, indices, values, labels, tuple(args.l2))
    show(f"{FOLDS}-fold cross-validation on {len(labels)} drafts", held_out)
    weights, bias = fit(indices, values, labels, space.l2(*args.l2), space.size)
    hero_names = load_hero_names(args.archive)
    payload = {
        "model_version": 2,
        "model_type": "sparse_logistic_regression",
        "created_at_utc": datetime.now(UTC).isoformat(),
        "description": "Draft model with one L2 strength per feature group, trained to convergence (grouped_l2.py).",
        "hero_ids": space.hero_ids,
        "hero_names": {str(hero_id): hero_names.get(hero_id, str(hero_id)) for hero_id in space.hero_ids},
        "feature_config": {
            "name": "pairs",
            "use_heroes": True,
            "use_ally_pairs": True,
            "use_counters": True,
            "use_roles": False,
            "num_features": space.size,
            "role_feature_names": [],
            "role_profiles": [[] for _ in space.hero_ids],
        },
        "weights": [float(value) for value in weights],
        "bias": bias,
        "calibration": None,
        "threshold": 0.5,
        "training_summary": {
            "trained_on": f"{len(labels)} drafts: players.csv and test_player.csv with their labels",
            "method": "logistic regression, L-BFGS to convergence, no calibration",
            "l2": {"heroes": args.l2[0], "ally_pairs": args.l2[1], "counters": args.l2[2]},
            "radiant_win_rate": float(labels.mean()),
            "validation": f"{FOLDS}-fold cross-validation on the same drafts, seed {SEED}",
            "validation_metrics": {name: round(value, 6) for name, value in held_out.items()},
        },
    }
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(payload, indent=2), encoding="utf-8")
    print(f"wrote {args.output} in {time.time() - started:.0f} s")


def nested_fold(task: tuple) -> dict:
    """One outer fold: choose the L2 strengths inside its training part, then score its held-out part."""
    number, hero_ids, indices, values, labels, outer = task
    space = Space(hero_ids)
    train = outer != number
    train_indices, train_values, train_labels = indices[train], values[train], labels[train]
    inner = np.random.default_rng(SEED + 1 + number).permutation(len(train_labels)) % INNER_FOLDS
    best = None
    for setting in NESTED_SETTINGS:
        held_out = np.zeros(len(train_labels))
        for inner_number in range(INNER_FOLDS):
            test = inner == inner_number
            weights, bias = fit(train_indices[~test], train_values[~test], train_labels[~test],
                                space.l2(*setting), space.size)
            held_out[test] = sigmoid(scores(weights, bias, train_indices[test], train_values[test]))
        loss = metrics(held_out, train_labels)["log_loss"]
        if best is None or loss < best[0]:
            best = (loss, setting)
    weights, bias = fit(train_indices, train_values, train_labels, space.l2(*best[1]), space.size)
    probabilities = sigmoid(scores(weights, bias, indices[~train], values[~train]))
    return {"fold": number, "setting": best[1], "inner_log_loss": best[0], "rows": np.flatnonzero(~train),
            "probabilities": probabilities}


def nested_command(args: argparse.Namespace) -> None:
    hero_ids, tables = load(args.archive, with_test=True)
    radiant = np.vstack([table[0] for table in tables])
    dire = np.vstack([table[1] for table in tables])
    labels = np.concatenate([table[2] for table in tables])
    indices, values = Space(hero_ids).rows(radiant, dire)
    outer = np.random.default_rng(SEED).permutation(len(labels)) % FOLDS
    print(f"{len(labels)} drafts, {FOLDS} outer folds; inside each, {len(NESTED_SETTINGS)} settings compared by "
          f"{INNER_FOLDS}-fold cross-validation", flush=True)
    started = time.time()
    tasks = [(number, hero_ids, indices, values, labels, outer) for number in range(FOLDS)]
    with ProcessPoolExecutor(max_workers=args.workers) as pool:
        results = list(pool.map(nested_fold, tasks))
    held_out = np.zeros(len(labels))
    for result in results:
        held_out[result["rows"]] = result["probabilities"]
        heroes, allies, counters = result["setting"]
        show(f"fold {result['fold']}: heroes={heroes} allies={allies} counters={counters}",
             metrics(result["probabilities"], labels[result["rows"]]))
    overall = metrics(held_out, labels)
    show("all folds together", overall)
    show("always the Radiant rate", metrics(np.full(len(labels), labels.mean()), labels))
    hits = ((held_out >= 0.5) == (labels == 1)).astype(np.float64)
    clipped = np.clip(held_out, 1e-15, 1.0 - 1e-15)
    losses = -(labels * np.log(clipped) + (1.0 - labels) * np.log(1.0 - clipped))
    rng = np.random.default_rng(1)
    samples = [rng.integers(0, len(labels), len(labels)) for _ in range(1000)]
    low, high = np.percentile([hits[sample].mean() for sample in samples], [2.5, 97.5])
    print(f"accuracy {overall['accuracy']:.4f} (95 % interval {low:.4f} to {high:.4f})")
    low, high = np.percentile([losses[sample].mean() for sample in samples], [2.5, 97.5])
    print(f"log loss {overall['log_loss']:.4f} (95 % interval {low:.4f} to {high:.4f})")
    print("chance band: drafts, mean chance, team A won")
    for low in np.arange(0.1, 0.9, 0.1):
        band = (held_out >= low) & (held_out < low + 0.1)
        if band.sum() >= 100:
            print(f"  {low:.0%} to {low + 0.1:.0%}: {int(band.sum()):6d}  {held_out[band].mean():.3f}  "
                  f"{labels[band].mean():.3f}")
    print(f"done in {time.time() - started:.0f} s")


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(description=__doc__.splitlines()[0])
    commands = parser.add_subparsers(dest="command", required=True)
    handlers = (("select", select_command), ("test", test_command), ("train", train_command),
                ("nested", nested_command))
    for name, handler in handlers:
        command = commands.add_parser(name)
        command.add_argument("--archive", type=Path, default=HERE / "archive")
        command.set_defaults(handler=handler)
        if name == "select":
            command.add_argument("--all-labels", action="store_true")
        elif name == "nested":
            command.add_argument("--workers", type=int, default=FOLDS, help="outer folds scored at the same time")
        else:
            command.add_argument("--l2", type=float, nargs=3, default=list(TEST_L2 if name == "test" else TRAIN_L2),
                                 metavar=("HEROES", "ALLIES", "COUNTERS"))
        if name == "test":
            command.add_argument("--compare", type=Path, default=HERE / "models" / "draft_ensemble_holdout.json")
        if name == "train":
            command.add_argument("--output", type=Path, default=HERE / "models" / "draft_grouped_l2.json")
    return parser


def main() -> None:
    args = build_parser().parse_args()
    args.handler(args)


if __name__ == "__main__":
    main()

from __future__ import annotations

import argparse
import csv
import json
import math
from dataclasses import dataclass
from datetime import UTC, datetime
from itertools import combinations
from pathlib import Path

import numpy as np


MODEL_VERSION = 2
UNKNOWN_HERO_ID = 0
DEFAULT_MODEL_PATH = "models/draft_logreg.json"
DEFAULT_ROLE_COLUMNS = [
    "gold_per_min",
    "xp_per_min",
    "last_hits",
    "kills",
    "assists",
    "stuns",
    "hero_damage",
    "tower_damage",
    "hero_healing",
]


@dataclass(frozen=True)
class DraftTable:
    match_ids: np.ndarray
    radiant: np.ndarray
    dire: np.ndarray
    labels: np.ndarray | None
    bad_match_count: int
    unknown_hero_rows: int


@dataclass(frozen=True)
class FeatureConfig:
    use_heroes: bool
    use_ally_pairs: bool
    use_counters: bool
    use_roles: bool


@dataclass(frozen=True)
class FeatureSpace:
    hero_ids: list[int]
    hero_to_position: dict[int, int]
    config: FeatureConfig
    num_features: int
    hero_offset: int
    ally_pair_offset: int
    counter_offset: int
    role_offset: int
    role_feature_names: list[str]
    role_profiles: np.ndarray


@dataclass(frozen=True)
class SparseRows:
    indices: np.ndarray
    values: np.ndarray
    row_indices: np.ndarray
    indptr: np.ndarray
    labels: np.ndarray | None
    match_ids: np.ndarray
    num_features: int


def sigmoid(values: np.ndarray | float) -> np.ndarray | float:
    clipped = np.clip(values, -40, 40)
    return 1.0 / (1.0 + np.exp(-clipped))


def logit(probability: float) -> float:
    probability = min(max(probability, 1e-6), 1.0 - 1e-6)
    return math.log(probability / (1.0 - probability))


def normalize_hero_name(value: str) -> str:
    value = value.strip().lower()
    value = value.removeprefix("npc_dota_hero_")
    return "".join(ch for ch in value if ch.isalnum())


def parse_hero_list(value: str) -> list[str]:
    return [part.strip() for part in value.split(",") if part.strip()]


def load_hero_names(archive_dir: Path) -> dict[int, str]:
    names = {UNKNOWN_HERO_ID: "Unknown"}
    with (archive_dir / "hero_names.csv").open(newline="", encoding="utf-8") as file:
        for row in csv.DictReader(file):
            names[int(row["hero_id"])] = row["localized_name"]
    return names


def build_name_index(hero_names: dict[int, str]) -> dict[str, int]:
    index: dict[str, int] = {}
    for hero_id, localized_name in hero_names.items():
        if hero_id == UNKNOWN_HERO_ID:
            continue
        index[normalize_hero_name(str(hero_id))] = hero_id
        index[normalize_hero_name(localized_name)] = hero_id
    return index


def resolve_hero(token: str, name_index: dict[str, int]) -> int:
    key = normalize_hero_name(token)
    if key not in name_index:
        raise ValueError(f"Unknown hero: {token!r}")
    return name_index[key]


def load_match_labels(path: Path, label_column: str = "radiant_win") -> dict[int, int]:
    labels: dict[int, int] = {}
    with path.open(newline="", encoding="utf-8") as file:
        for row in csv.DictReader(file):
            raw = row[label_column]
            if raw in {"True", "true", "1", "1.0"}:
                labels[int(row["match_id"])] = 1
            elif raw in {"False", "false", "0", "0.0"}:
                labels[int(row["match_id"])] = 0
            else:
                raise ValueError(f"Unsupported label value {raw!r} in {path}")
    return labels


def collect_hero_ids(players_csvs: list[Path]) -> list[int]:
    hero_ids = {UNKNOWN_HERO_ID}
    for players_csv in players_csvs:
        with players_csv.open(newline="", encoding="utf-8") as file:
            for row in csv.DictReader(file):
                hero_ids.add(int(row["hero_id"]))
    return sorted(hero_ids)


def validate_draft(team_a: list[int], team_b: list[int]) -> None:
    if len(team_a) != 5:
        raise ValueError(f"Team A must contain 5 heroes, got {len(team_a)}")
    if len(team_b) != 5:
        raise ValueError(f"Team B must contain 5 heroes, got {len(team_b)}")
    if len(set(team_a)) != 5:
        raise ValueError("Team A contains duplicate heroes")
    if len(set(team_b)) != 5:
        raise ValueError("Team B contains duplicate heroes")
    overlap = set(team_a) & set(team_b)
    if overlap:
        raise ValueError(f"Heroes cannot appear on both teams: {sorted(overlap)}")


def known_hero_id(hero_id: int, hero_id_set: set[int]) -> tuple[int, bool]:
    """The hero id to use for a player, and whether it counts as an unknown hero."""
    if hero_id == UNKNOWN_HERO_ID:
        return hero_id, True
    if hero_id not in hero_id_set:
        return UNKNOWN_HERO_ID, True
    return hero_id, False


def read_drafts(
    players_csvs: list[Path],
    labels: dict[int, int] | None,
    hero_id_set: set[int],
) -> tuple[dict[int, tuple[list[int], list[int]]], int]:
    """The radiant and dire heroes of every labelled match, and how many player rows had an unknown hero."""
    drafts: dict[int, tuple[list[int], list[int]]] = {}
    unknown_hero_rows = 0
    for players_csv in players_csvs:
        with players_csv.open(newline="", encoding="utf-8") as file:
            for row in csv.DictReader(file):
                match_id = int(row["match_id"])
                if labels is not None and match_id not in labels:
                    continue
                hero_id, unknown = known_hero_id(int(row["hero_id"]), hero_id_set)
                unknown_hero_rows += unknown
                radiant, dire = drafts.setdefault(match_id, ([], []))
                team = radiant if int(row["player_slot"]) < 128 else dire
                team.append(hero_id)
    return drafts, unknown_hero_rows


def is_complete_draft(radiant: list[int], dire: list[int]) -> bool:
    """Five different heroes on each side."""
    return len(radiant) == 5 and len(dire) == 5 and len(set(radiant)) == 5 and len(set(dire)) == 5


def load_draft_table(
    players_csvs: list[Path],
    labels: dict[int, int] | None,
    hero_ids: list[int],
) -> DraftTable:
    drafts, unknown_hero_rows = read_drafts(players_csvs, labels, set(hero_ids))

    match_ids: list[int] = []
    radiant_rows: list[list[int]] = []
    dire_rows: list[list[int]] = []
    label_rows: list[int] = []
    bad_match_count = 0

    for match_id in sorted(drafts):
        radiant, dire = drafts[match_id]
        if not is_complete_draft(radiant, dire):
            bad_match_count += 1
            continue

        match_ids.append(match_id)
        radiant_rows.append(radiant)
        dire_rows.append(dire)
        if labels is not None:
            label_rows.append(labels[match_id])

    return DraftTable(
        match_ids=np.array(match_ids, dtype=np.int64),
        radiant=np.array(radiant_rows, dtype=np.int32),
        dire=np.array(dire_rows, dtype=np.int32),
        labels=np.array(label_rows, dtype=np.float32) if labels is not None else None,
        bad_match_count=bad_match_count,
        unknown_hero_rows=unknown_hero_rows,
    )


def slice_table(table: DraftTable, indices: np.ndarray) -> DraftTable:
    return DraftTable(
        match_ids=table.match_ids[indices],
        radiant=table.radiant[indices],
        dire=table.dire[indices],
        labels=table.labels[indices] if table.labels is not None else None,
        bad_match_count=table.bad_match_count,
        unknown_hero_rows=table.unknown_hero_rows,
    )


def merge_tables(tables: list[DraftTable]) -> DraftTable:
    labels = None
    if all(table.labels is not None for table in tables):
        labels = np.concatenate([table.labels for table in tables])

    return DraftTable(
        match_ids=np.concatenate([table.match_ids for table in tables]),
        radiant=np.vstack([table.radiant for table in tables]),
        dire=np.vstack([table.dire for table in tables]),
        labels=labels,
        bad_match_count=sum(table.bad_match_count for table in tables),
        unknown_hero_rows=sum(table.unknown_hero_rows for table in tables),
    )


def parse_feature_set(value: str) -> FeatureConfig:
    if value == "heroes":
        return FeatureConfig(True, False, False, False)
    if value == "pairs":
        return FeatureConfig(True, True, True, False)
    if value == "pairs_roles":
        return FeatureConfig(True, True, True, True)
    raise ValueError(f"Unsupported feature set: {value}")


def pair_feature_count(hero_count: int) -> int:
    return hero_count * (hero_count - 1) // 2


def unordered_pair_index(first: int, second: int, hero_count: int) -> int:
    if first == second:
        raise ValueError("Pair features require two different heroes")
    if first > second:
        first, second = second, first
    return first * (2 * hero_count - first - 1) // 2 + (second - first - 1)


def compute_role_profiles(
    players_csv: Path,
    hero_ids: list[int],
    role_columns: list[str] | None = None,
) -> tuple[list[str], np.ndarray]:
    role_columns = role_columns or DEFAULT_ROLE_COLUMNS
    hero_to_position = {hero_id: index for index, hero_id in enumerate(hero_ids)}
    sums = np.zeros((len(hero_ids), len(role_columns)), dtype=np.float64)
    counts = np.zeros(len(hero_ids), dtype=np.float64)

    with players_csv.open(newline="", encoding="utf-8") as file:
        reader = csv.DictReader(file)
        for row in reader:
            hero_id = int(row["hero_id"])
            if hero_id not in hero_to_position or hero_id == UNKNOWN_HERO_ID:
                continue
            position = hero_to_position[hero_id]
            counts[position] += 1.0
            for column_index, column_name in enumerate(role_columns):
                raw = row.get(column_name) or "0"
                try:
                    value = float(raw)
                except ValueError:
                    value = 0.0
                sums[position, column_index] += math.log1p(max(value, 0.0))

    means = np.divide(
        sums,
        counts[:, None],
        out=np.zeros_like(sums),
        where=counts[:, None] > 0,
    )
    known_mask = counts > 0
    column_means = means[known_mask].mean(axis=0)
    column_stds = means[known_mask].std(axis=0)
    column_stds[column_stds <= 0.0] = 1.0
    profiles = (means - column_means) / column_stds
    profiles[~known_mask] = 0.0
    profiles[hero_to_position[UNKNOWN_HERO_ID]] = 0.0
    return role_columns, profiles.astype(np.float32)


def make_feature_space(
    *,
    hero_ids: list[int],
    config: FeatureConfig,
    role_feature_names: list[str] | None = None,
    role_profiles: np.ndarray | None = None,
) -> FeatureSpace:
    hero_to_position = {hero_id: index for index, hero_id in enumerate(hero_ids)}
    hero_count = len(hero_ids)
    offset = 0

    hero_offset = offset
    if config.use_heroes:
        offset += hero_count

    ally_pair_offset = offset
    if config.use_ally_pairs:
        offset += pair_feature_count(hero_count)

    counter_offset = offset
    if config.use_counters:
        offset += hero_count * hero_count

    role_offset = offset
    role_feature_names = role_feature_names or []
    if config.use_roles:
        if role_profiles is None:
            raise ValueError("Role profiles are required for role features")
        offset += len(role_feature_names)
    else:
        role_profiles = np.zeros((hero_count, 0), dtype=np.float32)

    return FeatureSpace(
        hero_ids=hero_ids,
        hero_to_position=hero_to_position,
        config=config,
        num_features=offset,
        hero_offset=hero_offset,
        ally_pair_offset=ally_pair_offset,
        counter_offset=counter_offset,
        role_offset=role_offset,
        role_feature_names=role_feature_names,
        role_profiles=role_profiles.astype(np.float32),
    )


def max_active_features(space: FeatureSpace) -> int:
    total = 0
    if space.config.use_heroes:
        total += 10
    if space.config.use_ally_pairs:
        total += 20
    if space.config.use_counters:
        total += 50
    if space.config.use_roles:
        total += len(space.role_feature_names)
    return total


def draft_feature_entries(
    team_a: np.ndarray | list[int],
    team_b: np.ndarray | list[int],
    space: FeatureSpace,
) -> tuple[list[int], list[float]]:
    unknown_position = space.hero_to_position[UNKNOWN_HERO_ID]
    team_a_positions = [
        space.hero_to_position.get(int(hero_id), unknown_position) for hero_id in team_a
    ]
    team_b_positions = [
        space.hero_to_position.get(int(hero_id), unknown_position) for hero_id in team_b
    ]
    indices: list[int] = []
    values: list[float] = []

    if space.config.use_heroes:
        add_hero_entries(team_a_positions, team_b_positions, space, indices, values)
    if space.config.use_ally_pairs:
        add_ally_pair_entries(team_a_positions, team_b_positions, space, indices, values)
    if space.config.use_counters:
        add_counter_entries(team_a_positions, team_b_positions, space, indices, values)
    if space.config.use_roles:
        add_role_entries(team_a_positions, team_b_positions, space, indices, values)

    return indices, values


def add_hero_entries(
    team_a_positions: list[int],
    team_b_positions: list[int],
    space: FeatureSpace,
    indices: list[int],
    values: list[float],
) -> None:
    for positions, sign in ((team_a_positions, 1.0), (team_b_positions, -1.0)):
        for position in positions:
            indices.append(space.hero_offset + position)
            values.append(sign)


def add_ally_pair_entries(
    team_a_positions: list[int],
    team_b_positions: list[int],
    space: FeatureSpace,
    indices: list[int],
    values: list[float],
) -> None:
    hero_count = len(space.hero_ids)
    for positions, sign in ((team_a_positions, 1.0), (team_b_positions, -1.0)):
        for first, second in combinations(positions, 2):
            if first == second:
                continue
            indices.append(
                space.ally_pair_offset + unordered_pair_index(first, second, hero_count)
            )
            values.append(sign)


def add_counter_entries(
    team_a_positions: list[int],
    team_b_positions: list[int],
    space: FeatureSpace,
    indices: list[int],
    values: list[float],
) -> None:
    hero_count = len(space.hero_ids)
    for team_a_position in team_a_positions:
        for team_b_position in team_b_positions:
            indices.append(
                space.counter_offset + team_a_position * hero_count + team_b_position
            )
            values.append(1.0)
            indices.append(
                space.counter_offset + team_b_position * hero_count + team_a_position
            )
            values.append(-1.0)


def add_role_entries(
    team_a_positions: list[int],
    team_b_positions: list[int],
    space: FeatureSpace,
    indices: list[int],
    values: list[float],
) -> None:
    role_values = (
        space.role_profiles[team_a_positions].sum(axis=0)
        - space.role_profiles[team_b_positions].sum(axis=0)
    )
    for role_index, role_value in enumerate(role_values):
        if abs(role_value) > 0.0:
            indices.append(space.role_offset + role_index)
            values.append(float(role_value))


def build_sparse_rows(table: DraftTable, space: FeatureSpace) -> SparseRows:
    capacity = max(1, len(table.match_ids) * max_active_features(space))
    indices = np.empty(capacity, dtype=np.int32)
    values = np.empty(capacity, dtype=np.float32)
    indptr = np.zeros(len(table.match_ids) + 1, dtype=np.int64)
    cursor = 0

    for row_index, (team_a, team_b) in enumerate(zip(table.radiant, table.dire)):
        row_indices, row_values = draft_feature_entries(team_a, team_b, space)
        count = len(row_indices)
        if cursor + count > len(indices):
            grow_by = max(capacity, count)
            indices = np.concatenate([indices, np.empty(grow_by, dtype=np.int32)])
            values = np.concatenate([values, np.empty(grow_by, dtype=np.float32)])
            capacity = len(indices)
        indices[cursor : cursor + count] = row_indices
        values[cursor : cursor + count] = row_values
        cursor += count
        indptr[row_index + 1] = cursor

    indices = indices[:cursor]
    values = values[:cursor]
    row_indices = np.repeat(
        np.arange(len(table.match_ids), dtype=np.int32),
        np.diff(indptr).astype(np.int32),
    )
    return SparseRows(
        indices=indices,
        values=values,
        row_indices=row_indices,
        indptr=indptr,
        labels=table.labels,
        match_ids=table.match_ids,
        num_features=space.num_features,
    )


def sparse_scores(rows: SparseRows, weights: np.ndarray, bias: float) -> np.ndarray:
    products = weights[rows.indices] * rows.values
    scores = np.add.reduceat(products, rows.indptr[:-1])
    return scores + bias


def sparse_predict(rows: SparseRows, weights: np.ndarray, bias: float) -> np.ndarray:
    return sigmoid(sparse_scores(rows, weights, bias))


def binary_metrics(
    probabilities: np.ndarray,
    labels: np.ndarray,
    threshold: float = 0.5,
) -> dict[str, float]:
    eps = 1e-15
    predictions = probabilities >= threshold
    accuracy = float((predictions == labels).mean())
    log_loss = float(
        -(
            labels * np.log(np.clip(probabilities, eps, 1.0 - eps))
            + (1.0 - labels) * np.log(np.clip(1.0 - probabilities, eps, 1.0 - eps))
        ).mean()
    )

    order = np.argsort(probabilities)
    ranks = np.empty_like(order, dtype=np.float64)
    ranks[order] = np.arange(1, len(probabilities) + 1)
    positive_mask = labels == 1
    positive_count = int(positive_mask.sum())
    negative_count = len(labels) - positive_count
    auc = float(
        (ranks[positive_mask].sum() - positive_count * (positive_count + 1) / 2)
        / (positive_count * negative_count)
    )

    return {
        "accuracy": accuracy,
        "log_loss": log_loss,
        "auc": auc,
        "positive_rate": float(labels.mean()),
        "mean_probability": float(probabilities.mean()),
        "threshold": threshold,
    }


def best_threshold(probabilities: np.ndarray, labels: np.ndarray) -> tuple[float, float]:
    best_t = 0.5
    best_acc = float(((probabilities >= best_t) == labels).mean())
    for threshold in np.linspace(0.35, 0.65, 121):
        accuracy = float(((probabilities >= threshold) == labels).mean())
        if accuracy > best_acc:
            best_t = float(threshold)
            best_acc = accuracy
    return best_t, best_acc


def fit_sparse_logistic_regression(
    rows: SparseRows,
    *,
    epochs: int,
    learning_rate: float,
    l2: float,
    verbose: bool,
) -> tuple[np.ndarray, float]:
    if rows.labels is None:
        raise ValueError("Training rows require labels")
    labels = rows.labels
    weights = np.zeros(rows.num_features, dtype=np.float64)
    bias = logit(float(labels.mean()))
    weight_momentum = np.zeros_like(weights)
    weight_velocity = np.zeros_like(weights)
    bias_momentum = 0.0
    bias_velocity = 0.0
    beta1 = 0.9
    beta2 = 0.999
    eps = 1e-8

    for epoch in range(1, epochs + 1):
        probabilities = sparse_predict(rows, weights, bias)
        errors = probabilities - labels
        gradient_weights = (
            np.bincount(
                rows.indices,
                weights=rows.values * errors[rows.row_indices],
                minlength=rows.num_features,
            )
            / len(labels)
            + l2 * weights
        )
        gradient_bias = float(errors.mean())

        weight_momentum = beta1 * weight_momentum + (1.0 - beta1) * gradient_weights
        weight_velocity = beta2 * weight_velocity + (1.0 - beta2) * (
            gradient_weights * gradient_weights
        )
        bias_momentum = beta1 * bias_momentum + (1.0 - beta1) * gradient_bias
        bias_velocity = beta2 * bias_velocity + (1.0 - beta2) * (
            gradient_bias * gradient_bias
        )

        weights -= learning_rate * (weight_momentum / (1.0 - beta1**epoch)) / (
            np.sqrt(weight_velocity / (1.0 - beta2**epoch)) + eps
        )
        bias -= learning_rate * (bias_momentum / (1.0 - beta1**epoch)) / (
            math.sqrt(bias_velocity / (1.0 - beta2**epoch)) + eps
        )

        if verbose and (epoch == 1 or epoch % 50 == 0 or epoch == epochs):
            metrics = binary_metrics(sparse_predict(rows, weights, bias), labels)
            print(
                f"epoch={epoch:04d} "
                f"loss={metrics['log_loss']:.4f} "
                f"acc={metrics['accuracy']:.4f}"
            )

    return weights, float(bias)


def fit_platt_calibration(
    scores: np.ndarray,
    labels: np.ndarray,
    *,
    epochs: int = 500,
    learning_rate: float = 0.05,
    l2: float = 1e-4,
) -> tuple[float, float]:
    scale = 1.0
    offset = 0.0
    scale_momentum = 0.0
    scale_velocity = 0.0
    offset_momentum = 0.0
    offset_velocity = 0.0
    beta1 = 0.9
    beta2 = 0.999
    eps = 1e-8

    for epoch in range(1, epochs + 1):
        probabilities = sigmoid(scale * scores + offset)
        errors = probabilities - labels
        gradient_scale = float((errors * scores).mean() + l2 * (scale - 1.0))
        gradient_offset = float(errors.mean() + l2 * offset)

        scale_momentum = beta1 * scale_momentum + (1.0 - beta1) * gradient_scale
        scale_velocity = beta2 * scale_velocity + (1.0 - beta2) * (
            gradient_scale * gradient_scale
        )
        offset_momentum = beta1 * offset_momentum + (1.0 - beta1) * gradient_offset
        offset_velocity = beta2 * offset_velocity + (1.0 - beta2) * (
            gradient_offset * gradient_offset
        )

        scale -= learning_rate * (scale_momentum / (1.0 - beta1**epoch)) / (
            math.sqrt(scale_velocity / (1.0 - beta2**epoch)) + eps
        )
        offset -= learning_rate * (offset_momentum / (1.0 - beta1**epoch)) / (
            math.sqrt(offset_velocity / (1.0 - beta2**epoch)) + eps
        )

    return float(scale), float(offset)


def calibrate_scores(
    scores: np.ndarray,
    calibration: dict[str, float] | None,
) -> np.ndarray:
    if calibration is None:
        return sigmoid(scores)
    return sigmoid(calibration["scale"] * scores + calibration["offset"])


def table_to_fm_inputs(table: DraftTable, hero_to_position: dict[int, int]) -> tuple[np.ndarray, np.ndarray]:
    unknown_position = hero_to_position[UNKNOWN_HERO_ID]
    hero_indices = np.empty((len(table.match_ids), 10), dtype=np.int32)
    values = np.empty((len(table.match_ids), 10), dtype=np.float32)
    values[:, :5] = 1.0
    values[:, 5:] = -1.0
    for row_index in range(len(table.match_ids)):
        heroes = list(table.radiant[row_index]) + list(table.dire[row_index])
        hero_indices[row_index] = [
            hero_to_position.get(int(hero_id), unknown_position) for hero_id in heroes
        ]
    return hero_indices, values


def fm_scores(
    hero_indices: np.ndarray,
    values: np.ndarray,
    linear_weights: np.ndarray,
    factors: np.ndarray,
    bias: float,
) -> np.ndarray:
    linear = (linear_weights[hero_indices] * values).sum(axis=1) + bias
    factor_values = factors[hero_indices] * values[:, :, None]
    summed = factor_values.sum(axis=1)
    squared_sum = (summed * summed).sum(axis=1)
    summed_square = (factor_values * factor_values).sum(axis=(1, 2))
    return linear + 0.5 * (squared_sum - summed_square)


def fit_factorization_machine(
    table: DraftTable,
    hero_ids: list[int],
    *,
    factors_count: int,
    epochs: int,
    learning_rate: float,
    l2_linear: float,
    l2_factors: float,
    batch_size: int,
    seed: int,
) -> tuple[np.ndarray, np.ndarray, float]:
    if table.labels is None:
        raise ValueError("Training table requires labels")
    rng = np.random.default_rng(seed)
    hero_to_position = {hero_id: index for index, hero_id in enumerate(hero_ids)}
    hero_indices, values = table_to_fm_inputs(table, hero_to_position)
    labels = table.labels
    linear_weights = np.zeros(len(hero_ids), dtype=np.float64)
    factors = rng.normal(0.0, 0.01, size=(len(hero_ids), factors_count))
    bias = logit(float(labels.mean()))
    order = np.arange(len(labels))

    for _ in range(epochs):
        rng.shuffle(order)
        for start in range(0, len(order), batch_size):
            batch = order[start : start + batch_size]
            batch_indices = hero_indices[batch]
            batch_values = values[batch]
            batch_labels = labels[batch]
            batch_size_actual = len(batch)

            scores = fm_scores(
                batch_indices,
                batch_values,
                linear_weights,
                factors,
                bias,
            )
            probabilities = sigmoid(scores)
            errors = probabilities - batch_labels

            gradient_linear = np.zeros_like(linear_weights)
            np.add.at(
                gradient_linear,
                batch_indices.ravel(),
                (errors[:, None] * batch_values / batch_size_actual).ravel(),
            )
            linear_weights -= learning_rate * (
                gradient_linear + l2_linear * linear_weights
            )
            bias -= learning_rate * float(errors.mean())

            factor_values = factors[batch_indices] * batch_values[:, :, None]
            summed = factor_values.sum(axis=1)
            active_factor_gradient = (
                errors[:, None, None]
                * batch_values[:, :, None]
                * (summed[:, None, :] - factors[batch_indices] * batch_values[:, :, None])
                / batch_size_actual
            )
            gradient_factors = np.zeros_like(factors)
            np.add.at(
                gradient_factors,
                batch_indices.ravel(),
                active_factor_gradient.reshape(-1, factors_count),
            )
            factors -= learning_rate * (gradient_factors + l2_factors * factors)

    return linear_weights, factors, float(bias)


def feature_config_to_name(config: FeatureConfig) -> str:
    if config == FeatureConfig(True, False, False, False):
        return "heroes"
    if config == FeatureConfig(True, True, True, False):
        return "pairs"
    if config == FeatureConfig(True, True, True, True):
        return "pairs_roles"
    return "custom"


def save_sparse_model(
    path: Path,
    *,
    weights: np.ndarray,
    bias: float,
    hero_names: dict[int, str],
    space: FeatureSpace,
    calibration: dict[str, float] | None,
    threshold: float,
    training_summary: dict[str, object],
) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "model_version": MODEL_VERSION,
        "model_type": "sparse_logistic_regression",
        "created_at_utc": datetime.now(UTC).isoformat(),
        "description": (
            "Binary classifier for Dota-style 5v5 drafts. Team A/Radiant features "
            "are positive; Team B/Dire features are negative."
        ),
        "hero_ids": space.hero_ids,
        "hero_names": {
            str(hero_id): hero_names.get(hero_id, str(hero_id))
            for hero_id in space.hero_ids
        },
        "feature_config": {
            "name": feature_config_to_name(space.config),
            "use_heroes": space.config.use_heroes,
            "use_ally_pairs": space.config.use_ally_pairs,
            "use_counters": space.config.use_counters,
            "use_roles": space.config.use_roles,
            "num_features": space.num_features,
            "role_feature_names": space.role_feature_names,
            "role_profiles": space.role_profiles.tolist(),
        },
        "weights": [float(value) for value in weights],
        "bias": float(bias),
        "calibration": calibration,
        "threshold": float(threshold),
        "training_summary": training_summary,
    }
    path.write_text(json.dumps(payload, indent=2), encoding="utf-8")


def feature_config_payload(space: FeatureSpace) -> dict[str, object]:
    return {
        "name": feature_config_to_name(space.config),
        "use_heroes": space.config.use_heroes,
        "use_ally_pairs": space.config.use_ally_pairs,
        "use_counters": space.config.use_counters,
        "use_roles": space.config.use_roles,
        "num_features": space.num_features,
        "role_feature_names": space.role_feature_names,
        "role_profiles": space.role_profiles.tolist(),
    }


def sparse_component_payload(
    *,
    name: str,
    weights: np.ndarray,
    bias: float,
    space: FeatureSpace,
    calibration: dict[str, float] | None,
    component_weight: float,
) -> dict[str, object]:
    return {
        "model_version": MODEL_VERSION,
        "model_type": "sparse_logistic_regression",
        "name": name,
        "hero_ids": space.hero_ids,
        "feature_config": feature_config_payload(space),
        "weights": [float(value) for value in weights],
        "bias": float(bias),
        "calibration": calibration,
        "component_weight": float(component_weight),
    }


def save_ensemble_model(
    path: Path,
    *,
    hero_ids: list[int],
    hero_names: dict[int, str],
    components: list[dict[str, object]],
    threshold: float,
    training_summary: dict[str, object],
) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    payload = {
        "model_version": MODEL_VERSION,
        "model_type": "ensemble",
        "created_at_utc": datetime.now(UTC).isoformat(),
        "description": "Average of draft sparse-logistic models.",
        "hero_ids": hero_ids,
        "hero_names": {
            str(hero_id): hero_names.get(hero_id, str(hero_id))
            for hero_id in hero_ids
        },
        "components": components,
        "threshold": float(threshold),
        "training_summary": training_summary,
    }
    path.write_text(json.dumps(payload, indent=2), encoding="utf-8")


def load_model(path: Path) -> dict[str, object]:
    payload = json.loads(path.read_text(encoding="utf-8"))
    if payload.get("model_version") not in {1, 2}:
        raise ValueError(f"Unsupported model version in {path}")
    return payload


def model_to_feature_space(model: dict[str, object]) -> FeatureSpace:
    hero_ids = [int(hero_id) for hero_id in model["hero_ids"]]
    feature_config = model.get("feature_config")
    if feature_config is None:
        return make_feature_space(hero_ids=hero_ids, config=parse_feature_set("heroes"))

    config = FeatureConfig(
        bool(feature_config["use_heroes"]),
        bool(feature_config["use_ally_pairs"]),
        bool(feature_config["use_counters"]),
        bool(feature_config["use_roles"]),
    )
    role_feature_names = list(feature_config.get("role_feature_names", []))
    role_profiles = np.array(feature_config.get("role_profiles", []), dtype=np.float32)
    return make_feature_space(
        hero_ids=hero_ids,
        config=config,
        role_feature_names=role_feature_names,
        role_profiles=role_profiles if config.use_roles else None,
    )


def hero_only_raw_probability(
    model: dict[str, object],
    team_a: list[int],
    team_b: list[int],
    team_a_side: str,
) -> float:
    """The probability from a version 1 model, which has one weight per hero."""
    hero_ids = [int(hero_id) for hero_id in model["hero_ids"]]
    hero_to_column = {hero_id: index for index, hero_id in enumerate(hero_ids)}
    unknown_column = hero_to_column[UNKNOWN_HERO_ID]
    features = np.zeros(len(hero_ids), dtype=np.float64)
    for hero_id in team_a:
        features[hero_to_column.get(hero_id, unknown_column)] += 1.0
    for hero_id in team_b:
        features[hero_to_column.get(hero_id, unknown_column)] -= 1.0
    weights = np.array(model["weights"], dtype=np.float64)
    bias = float(model["bias"])
    if team_a_side == "radiant":
        return float(sigmoid(features.dot(weights) + bias))
    if team_a_side == "dire":
        radiant_probability = float(sigmoid((-features).dot(weights) + bias))
        return 1.0 - radiant_probability
    if team_a_side == "neutral":
        return float(sigmoid(features.dot(weights)))
    raise ValueError(f"Unsupported side: {team_a_side}")


def model_raw_probability(
    model: dict[str, object],
    team_a: list[int],
    team_b: list[int],
    team_a_side: str,
) -> float:
    if model.get("model_type") == "ensemble":
        weighted_probability = 0.0
        total_weight = 0.0
        for component in model["components"]:
            component_weight = float(component.get("component_weight", 1.0))
            weighted_probability += component_weight * model_raw_probability(
                component,
                team_a,
                team_b,
                team_a_side,
            )
            total_weight += component_weight
        return weighted_probability / total_weight

    if model.get("model_version") == 1:
        return hero_only_raw_probability(model, team_a, team_b, team_a_side)

    space = model_to_feature_space(model)
    indices, values = draft_feature_entries(team_a, team_b, space)
    weights = np.array(model["weights"], dtype=np.float64)
    score = float(np.dot(weights[indices], np.array(values, dtype=np.float64)) + float(model["bias"]))
    calibration = model.get("calibration")
    probability = float(calibrate_scores(np.array([score]), calibration)[0])

    if team_a_side == "radiant":
        return probability
    if team_a_side == "dire":
        reverse_indices, reverse_values = draft_feature_entries(team_b, team_a, space)
        reverse_score = float(
            np.dot(weights[reverse_indices], np.array(reverse_values, dtype=np.float64))
            + float(model["bias"])
        )
        radiant_probability = float(
            calibrate_scores(np.array([reverse_score]), calibration)[0]
        )
        return 1.0 - radiant_probability
    if team_a_side == "neutral":
        neutral_score = score - float(model["bias"])
        neutral_calibration = None
        return float(calibrate_scores(np.array([neutral_score]), neutral_calibration)[0])
    raise ValueError(f"Unsupported side: {team_a_side}")


def predict_table_probabilities(
    model: dict[str, object],
    table: DraftTable,
) -> np.ndarray:
    if model.get("model_type") == "ensemble":
        probabilities = np.zeros(len(table.match_ids), dtype=np.float64)
        total_weight = 0.0
        for component in model["components"]:
            component_weight = float(component.get("component_weight", 1.0))
            probabilities += component_weight * predict_table_probabilities(component, table)
            total_weight += component_weight
        return probabilities / total_weight

    space = model_to_feature_space(model)
    rows = build_sparse_rows(table, space)
    weights = np.array(model["weights"], dtype=np.float64)
    bias = float(model["bias"])
    calibration = model.get("calibration")
    return calibrate_scores(sparse_scores(rows, weights, bias), calibration)


def train_sparse_model(
    *,
    archive_dir: Path,
    output: Path,
    feature_set: str,
    include_test_labels: bool,
    epochs: int,
    learning_rate: float,
    l2: float,
    validation_fraction: float,
    seed: int,
    calibrate: bool,
    retrain_full: bool,
    verbose: bool,
) -> None:
    train_players = archive_dir / "players.csv"
    test_players = archive_dir / "test_player.csv"
    hero_source_files = [train_players]
    if include_test_labels:
        hero_source_files.append(test_players)
    hero_ids = collect_hero_ids(hero_source_files)
    hero_names = load_hero_names(archive_dir)
    role_names, role_profiles = compute_role_profiles(train_players, hero_ids)
    config = parse_feature_set(feature_set)
    space = make_feature_space(
        hero_ids=hero_ids,
        config=config,
        role_feature_names=role_names,
        role_profiles=role_profiles,
    )

    labels = load_match_labels(archive_dir / "match.csv")
    player_files = [train_players]
    if include_test_labels:
        labels.update(load_match_labels(archive_dir / "test_labels.csv"))
        player_files.append(test_players)

    table = load_draft_table(player_files, labels, hero_ids)
    if table.labels is None:
        raise RuntimeError("Training labels were not loaded")

    rng = np.random.default_rng(seed)
    indices = np.arange(len(table.labels))
    rng.shuffle(indices)
    validation_size = int(len(indices) * validation_fraction)
    validation_metrics: dict[str, float] | None = None
    calibration: dict[str, float] | None = None
    threshold = 0.5

    if validation_size > 0:
        validation_indices = indices[:validation_size]
        training_indices = indices[validation_size:]
        training_table = slice_table(table, training_indices)
        validation_table = slice_table(table, validation_indices)
        training_rows = build_sparse_rows(training_table, space)
        validation_rows = build_sparse_rows(validation_table, space)

        split_weights, split_bias = fit_sparse_logistic_regression(
            training_rows,
            epochs=epochs,
            learning_rate=learning_rate,
            l2=l2,
            verbose=verbose,
        )
        validation_scores = sparse_scores(validation_rows, split_weights, split_bias)
        if calibrate:
            scale, offset = fit_platt_calibration(validation_scores, validation_table.labels)
            calibration = {"scale": scale, "offset": offset}
        validation_probabilities = calibrate_scores(validation_scores, calibration)
        threshold, threshold_accuracy = best_threshold(
            validation_probabilities,
            validation_table.labels,
        )
        validation_metrics = binary_metrics(
            validation_probabilities,
            validation_table.labels,
            threshold=threshold,
        )
        validation_metrics["best_threshold_accuracy"] = threshold_accuracy
        print(
            "validation "
            f"accuracy={validation_metrics['accuracy']:.4f} "
            f"best_threshold_accuracy={threshold_accuracy:.4f} "
            f"auc={validation_metrics['auc']:.4f} "
            f"log_loss={validation_metrics['log_loss']:.4f} "
            f"threshold={threshold:.3f}"
        )

        if retrain_full:
            rows = build_sparse_rows(table, space)
            weights, bias = fit_sparse_logistic_regression(
                rows,
                epochs=epochs,
                learning_rate=learning_rate,
                l2=l2,
                verbose=verbose,
            )
        else:
            weights, bias = split_weights, split_bias
    else:
        rows = build_sparse_rows(table, space)
        weights, bias = fit_sparse_logistic_regression(
            rows,
            epochs=epochs,
            learning_rate=learning_rate,
            l2=l2,
            verbose=verbose,
        )

    training_rows = build_sparse_rows(table, space)
    training_probabilities = calibrate_scores(
        sparse_scores(training_rows, weights, bias),
        calibration,
    )
    training_metrics = binary_metrics(training_probabilities, table.labels, threshold=threshold)
    summary: dict[str, object] = {
        "archive": str(archive_dir),
        "matches": len(table.match_ids),
        "features": space.num_features,
        "feature_set": feature_set,
        "include_test_labels": include_test_labels,
        "bad_match_count": table.bad_match_count,
        "unknown_hero_rows": table.unknown_hero_rows,
        "epochs": epochs,
        "learning_rate": learning_rate,
        "l2": l2,
        "validation_fraction": validation_fraction,
        "calibrated": calibrate,
        "retrained_full_dataset": retrain_full,
        "training_metrics": training_metrics,
        "validation_metrics": validation_metrics,
    }

    save_sparse_model(
        output,
        weights=weights,
        bias=bias,
        hero_names=hero_names,
        space=space,
        calibration=calibration,
        threshold=threshold,
        training_summary=summary,
    )
    print(f"saved_model={output}")
    print(
        "training "
        f"accuracy={training_metrics['accuracy']:.4f} "
        f"auc={training_metrics['auc']:.4f} "
        f"log_loss={training_metrics['log_loss']:.4f}"
    )


def train_command(args: argparse.Namespace) -> None:
    train_sparse_model(
        archive_dir=Path(args.archive),
        output=Path(args.output),
        feature_set=args.feature_set,
        include_test_labels=args.include_test_labels,
        epochs=args.epochs,
        learning_rate=args.learning_rate,
        l2=args.l2,
        validation_fraction=args.validation_fraction,
        seed=args.seed,
        calibrate=args.calibrate,
        retrain_full=args.retrain_full,
        verbose=args.verbose,
    )


def evaluate_command(args: argparse.Namespace) -> None:
    model = load_model(Path(args.model))
    hero_ids = [int(hero_id) for hero_id in model["hero_ids"]]
    labels = load_match_labels(Path(args.labels))
    table = load_draft_table([Path(args.players)], labels, hero_ids)
    if table.labels is None:
        raise RuntimeError("Evaluation labels were not loaded")

    probabilities = predict_table_probabilities(model, table)
    threshold = float(model.get("threshold", 0.5))
    metrics = binary_metrics(probabilities, table.labels, threshold=threshold)
    threshold_value, threshold_accuracy = best_threshold(probabilities, table.labels)
    print(
        f"matches={len(table.match_ids)} "
        f"accuracy={metrics['accuracy']:.4f} "
        f"best_threshold_accuracy={threshold_accuracy:.4f} "
        f"best_threshold={threshold_value:.3f} "
        f"auc={metrics['auc']:.4f} "
        f"log_loss={metrics['log_loss']:.4f} "
        f"positive_rate={metrics['positive_rate']:.4f}"
    )
    if table.unknown_hero_rows:
        print(f"unknown_hero_rows={table.unknown_hero_rows}")
    if table.bad_match_count:
        print(f"bad_match_count={table.bad_match_count}")


def predict_command(args: argparse.Namespace) -> None:
    model = load_model(Path(args.model))
    hero_names = {int(hero_id): name for hero_id, name in model["hero_names"].items()}
    name_index = build_name_index(hero_names)
    team_a = [resolve_hero(token, name_index) for token in parse_hero_list(args.team_a)]
    team_b = [resolve_hero(token, name_index) for token in parse_hero_list(args.team_b)]
    validate_draft(team_a, team_b)

    probability = model_raw_probability(
        model,
        team_a,
        team_b,
        args.team_a_side,
    )
    label = "Radiant" if args.team_a_side == "radiant" else "Team A"
    print(f"{label} win chance: {probability * 100:.1f}%")
    print(f"Team A win probability: {probability:.4f}")


def heroes_command(args: argparse.Namespace) -> None:
    model = load_model(Path(args.model))
    hero_names = {int(hero_id): name for hero_id, name in model["hero_names"].items()}
    for hero_id in sorted(hero_names):
        if hero_id == UNKNOWN_HERO_ID:
            continue
        print(f"{hero_id:>3}  {hero_names[hero_id]}")


def run_sparse_experiment(
    *,
    name: str,
    train_table: DraftTable,
    calibration_table: DraftTable,
    test_table: DraftTable,
    space: FeatureSpace,
    epochs: int,
    learning_rate: float,
    l2: float,
    calibrate: bool,
    verbose: bool,
) -> dict[str, object]:
    train_rows = build_sparse_rows(train_table, space)
    calibration_rows = build_sparse_rows(calibration_table, space)
    test_rows = build_sparse_rows(test_table, space)
    weights, bias = fit_sparse_logistic_regression(
        train_rows,
        epochs=epochs,
        learning_rate=learning_rate,
        l2=l2,
        verbose=verbose,
    )
    calibration_scores = sparse_scores(calibration_rows, weights, bias)
    calibration_payload = None
    if calibrate:
        scale, offset = fit_platt_calibration(
            calibration_scores,
            calibration_table.labels,
        )
        calibration_payload = {"scale": scale, "offset": offset}

    calibration_probabilities = calibrate_scores(calibration_scores, calibration_payload)
    threshold, threshold_accuracy = best_threshold(
        calibration_probabilities,
        calibration_table.labels,
    )
    test_probabilities = calibrate_scores(
        sparse_scores(test_rows, weights, bias),
        calibration_payload,
    )
    test_metrics = binary_metrics(test_probabilities, test_table.labels, threshold=threshold)
    test_metrics["best_threshold_accuracy"] = best_threshold(
        test_probabilities,
        test_table.labels,
    )[1]
    return {
        "name": name,
        "model": "sparse_logistic_regression",
        "feature_set": feature_config_to_name(space.config),
        "l2": l2,
        "calibrated": calibrate,
        "features": space.num_features,
        "threshold": threshold,
        "calibration_threshold_accuracy": threshold_accuracy,
        "accuracy": test_metrics["accuracy"],
        "best_threshold_accuracy": test_metrics["best_threshold_accuracy"],
        "auc": test_metrics["auc"],
        "log_loss": test_metrics["log_loss"],
        "weights": weights,
        "bias": bias,
        "calibration": calibration_payload,
        "space": space,
    }


def run_fm_experiment(
    *,
    train_table: DraftTable,
    calibration_table: DraftTable,
    test_table: DraftTable,
    hero_ids: list[int],
    epochs: int,
    seed: int,
) -> dict[str, object]:
    linear_weights, factors, bias = fit_factorization_machine(
        train_table,
        hero_ids,
        factors_count=16,
        epochs=epochs,
        learning_rate=0.04,
        l2_linear=0.001,
        l2_factors=0.001,
        batch_size=1024,
        seed=seed,
    )
    hero_to_position = {hero_id: index for index, hero_id in enumerate(hero_ids)}
    calibration_indices, calibration_values = table_to_fm_inputs(
        calibration_table,
        hero_to_position,
    )
    test_indices, test_values = table_to_fm_inputs(test_table, hero_to_position)
    calibration_scores = fm_scores(
        calibration_indices,
        calibration_values,
        linear_weights,
        factors,
        bias,
    )
    scale, offset = fit_platt_calibration(calibration_scores, calibration_table.labels)
    calibration_probabilities = sigmoid(scale * calibration_scores + offset)
    threshold, threshold_accuracy = best_threshold(
        calibration_probabilities,
        calibration_table.labels,
    )
    test_scores = fm_scores(test_indices, test_values, linear_weights, factors, bias)
    test_probabilities = sigmoid(scale * test_scores + offset)
    test_metrics = binary_metrics(test_probabilities, test_table.labels, threshold=threshold)
    test_metrics["best_threshold_accuracy"] = best_threshold(
        test_probabilities,
        test_table.labels,
    )[1]
    return {
        "name": "factorization_machine",
        "model": "factorization_machine",
        "feature_set": "heroes",
        "l2": 0.001,
        "calibrated": True,
        "features": len(hero_ids),
        "threshold": threshold,
        "calibration_threshold_accuracy": threshold_accuracy,
        "accuracy": test_metrics["accuracy"],
        "best_threshold_accuracy": test_metrics["best_threshold_accuracy"],
        "auc": test_metrics["auc"],
        "log_loss": test_metrics["log_loss"],
    }


def experiment_command(args: argparse.Namespace) -> None:
    archive_dir = Path(args.archive)
    train_players = archive_dir / "players.csv"
    test_players = archive_dir / "test_player.csv"
    hero_ids = collect_hero_ids([train_players, test_players])
    hero_names = load_hero_names(archive_dir)
    role_names, role_profiles = compute_role_profiles(train_players, hero_ids)

    train_labels = load_match_labels(archive_dir / "match.csv")
    test_labels = load_match_labels(archive_dir / "test_labels.csv")
    full_train_table = load_draft_table([train_players], train_labels, hero_ids)
    test_table = load_draft_table([test_players], test_labels, hero_ids)

    rng = np.random.default_rng(args.seed)
    indices = np.arange(len(full_train_table.match_ids))
    rng.shuffle(indices)
    calibration_size = int(len(indices) * args.calibration_fraction)
    calibration_indices = indices[:calibration_size]
    fit_indices = indices[calibration_size:]
    fit_table = slice_table(full_train_table, fit_indices)
    calibration_table = slice_table(full_train_table, calibration_indices)

    l2_values = [float(value) for value in args.l2_grid.split(",")]
    feature_sets = ["heroes", "pairs", "pairs_roles"]
    results: list[dict[str, object]] = []

    for feature_set in feature_sets:
        config = parse_feature_set(feature_set)
        space = make_feature_space(
            hero_ids=hero_ids,
            config=config,
            role_feature_names=role_names,
            role_profiles=role_profiles,
        )
        for l2 in l2_values:
            result = run_sparse_experiment(
                name=f"{feature_set}_l2_{l2:g}",
                train_table=fit_table,
                calibration_table=calibration_table,
                test_table=test_table,
                space=space,
                epochs=args.epochs,
                learning_rate=args.learning_rate,
                l2=l2,
                calibrate=False,
                verbose=args.verbose,
            )
            results.append(result)
            print_result(result)

        calibrated_result = run_sparse_experiment(
            name=f"{feature_set}_calibrated_l2_{args.calibrated_l2:g}",
            train_table=fit_table,
            calibration_table=calibration_table,
            test_table=test_table,
            space=space,
            epochs=args.epochs,
            learning_rate=args.learning_rate,
            l2=args.calibrated_l2,
            calibrate=True,
            verbose=args.verbose,
        )
        results.append(calibrated_result)
        print_result(calibrated_result)

    if args.run_fm:
        fm_result = run_fm_experiment(
            train_table=fit_table,
            calibration_table=calibration_table,
            test_table=test_table,
            hero_ids=hero_ids,
            epochs=args.fm_epochs,
            seed=args.seed,
        )
        results.append(fm_result)
        print_result(fm_result)

    best = max(results, key=lambda item: (float(item["accuracy"]), float(item["auc"])))
    print(
        "best "
        f"name={best['name']} "
        f"accuracy={float(best['accuracy']):.4f} "
        f"auc={float(best['auc']):.4f} "
        f"log_loss={float(best['log_loss']):.4f}"
    )

    if args.save_best and best["model"] == "sparse_logistic_regression":
        space = best["space"]
        save_sparse_model(
            Path(args.output),
            weights=best["weights"],
            bias=float(best["bias"]),
            hero_names=hero_names,
            space=space,
            calibration=best["calibration"],
            threshold=float(best["threshold"]),
            training_summary={
                "source": "experiment",
                "trained_on": "players.csv 80% split",
                "calibrated_on": "players.csv 20% split",
                "evaluated_on": "test_player.csv/test_labels.csv",
                "best_result": {
                    key: value
                    for key, value in best.items()
                    if key not in {"weights", "bias", "space"}
                },
                "all_results": [
                    {
                        key: value
                        for key, value in result.items()
                        if key not in {"weights", "bias", "space"}
                    }
                    for result in results
                ],
            },
        )
        print(f"saved_best_model={Path(args.output)}")


def print_result(result: dict[str, object]) -> None:
    print(
        f"result name={result['name']} "
        f"model={result['model']} "
        f"features={result['features']} "
        f"accuracy={float(result['accuracy']):.4f} "
        f"best_threshold_accuracy={float(result['best_threshold_accuracy']):.4f} "
        f"auc={float(result['auc']):.4f} "
        f"log_loss={float(result['log_loss']):.4f} "
        f"threshold={float(result['threshold']):.3f}"
    )


def build_parser() -> argparse.ArgumentParser:
    parser = argparse.ArgumentParser(
        description="Train and use a binary classifier for Dota 5v5 hero drafts.",
    )
    subparsers = parser.add_subparsers(dest="command", required=True)

    train = subparsers.add_parser("train", help="Train and save a draft model.")
    train.add_argument("--archive", default="archive")
    train.add_argument("--output", default=DEFAULT_MODEL_PATH)
    train.add_argument(
        "--feature-set",
        choices=["heroes", "pairs", "pairs_roles"],
        default="pairs_roles",
    )
    train.add_argument("--include-test-labels", action="store_true")
    train.add_argument("--epochs", type=int, default=350)
    train.add_argument("--learning-rate", type=float, default=0.04)
    train.add_argument("--l2", type=float, default=0.02)
    train.add_argument("--validation-fraction", type=float, default=0.2)
    train.add_argument("--seed", type=int, default=20260604)
    train.add_argument("--calibrate", action="store_true")
    train.add_argument("--retrain-full", action="store_true")
    train.add_argument("--verbose", action="store_true")
    train.set_defaults(func=train_command)

    evaluate = subparsers.add_parser("evaluate", help="Evaluate a saved model.")
    evaluate.add_argument("--model", default=DEFAULT_MODEL_PATH)
    evaluate.add_argument("--players", default="archive/test_player.csv")
    evaluate.add_argument("--labels", default="archive/test_labels.csv")
    evaluate.set_defaults(func=evaluate_command)

    predict = subparsers.add_parser("predict", help="Predict Team A win probability.")
    predict.add_argument("--model", default=DEFAULT_MODEL_PATH)
    predict.add_argument("--team-a", required=True, help="Comma-separated 5 hero names or IDs.")
    predict.add_argument("--team-b", required=True, help="Comma-separated 5 hero names or IDs.")
    predict.add_argument(
        "--team-a-side",
        choices=["radiant", "dire", "neutral"],
        default="radiant",
    )
    predict.set_defaults(func=predict_command)

    heroes = subparsers.add_parser("heroes", help="List heroes known by the model.")
    heroes.add_argument("--model", default=DEFAULT_MODEL_PATH)
    heroes.set_defaults(func=heroes_command)

    experiment = subparsers.add_parser("experiment", help="Try feature/model upgrades.")
    experiment.add_argument("--archive", default="archive")
    experiment.add_argument("--output", default="models/draft_best.json")
    experiment.add_argument("--epochs", type=int, default=250)
    experiment.add_argument("--learning-rate", type=float, default=0.04)
    experiment.add_argument("--l2-grid", default="0.005,0.01,0.02,0.05")
    experiment.add_argument("--calibrated-l2", type=float, default=0.02)
    experiment.add_argument("--calibration-fraction", type=float, default=0.2)
    experiment.add_argument("--seed", type=int, default=20260604)
    experiment.add_argument("--run-fm", action="store_true")
    experiment.add_argument("--fm-epochs", type=int, default=60)
    experiment.add_argument("--save-best", action="store_true")
    experiment.add_argument("--verbose", action="store_true")
    experiment.set_defaults(func=experiment_command)

    return parser


def main() -> None:
    parser = build_parser()
    args = parser.parse_args()
    args.func(args)


if __name__ == "__main__":
    main()

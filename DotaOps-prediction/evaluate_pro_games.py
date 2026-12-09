"""Tests the shipped draft model on the professional games of the 2026 season.

Reads the games from the raw cache of the season (`replay-cache/`, see `tools/replay/README.md`) and the model from
`frontend/public/models/draft_best.json`. Prints how many drafts the model can score, its accuracy, AUC, log loss
and Brier score on them, and the same numbers for a heroes-only model trained on the season itself, tested by
leaving one event out. Needs NumPy.

    python -I DotaOps-prediction/evaluate_pro_games.py
"""
import json
import math
import sys
from pathlib import Path

import numpy as np

REPO = Path(sys.argv[1]) if len(sys.argv) > 1 else Path(__file__).resolve().parent.parent
sys.path.insert(0, str(REPO / "tools" / "replay"))
from cache import RawCache  # noqa: E402

model = json.loads((REPO / "frontend/public/models/draft_best.json").read_text(encoding="utf-8"))
manifest = json.loads((REPO / "tools/replay/manifests/2026.json").read_text(encoding="utf-8"))
cache = RawCache(REPO / "replay-cache"); index = cache.index()

def sig(v):
    v = max(-40.0, min(40.0, v)); return 1 / (1 + math.exp(-v))

def entries(a_ids, b_ids, ids):
    n = len(ids); pos = {h: i for i, h in enumerate(ids)}
    a = [pos[h] for h in a_ids]; b = [pos[h] for h in b_ids]; out = []
    out += [(p, 1) for p in a] + [(p, -1) for p in b]
    def pair(x, y):
        lo, hi = min(x, y), max(x, y); return n + (lo * (2 * n - lo - 1)) // 2 + (hi - lo - 1)
    for team, sign in ((a, 1), (b, -1)):
        for i in range(5):
            for j in range(i + 1, 5): out.append((pair(team[i], team[j]), sign))
    co = n + n * (n - 1) // 2
    for x in a:
        for y in b: out += [(co + x * n + y, 1), (co + y * n + x, -1)]
    return out

def shipped(a_ids, b_ids):
    """Team A's chance on Radiant, as draft-prediction.ts computes it: one model, or the weighted mean of several."""
    components = model["components"] if model.get("model_type") == "ensemble" else [model]
    total = weight_sum = 0.0
    for c in components:
        s = sum(c["weights"][i] * v for i, v in entries(a_ids, b_ids, c["hero_ids"])) + c["bias"]
        calibration = c.get("calibration")
        if calibration:
            s = calibration["scale"] * s + calibration["offset"]
        weight = float(c.get("component_weight", 1.0))
        total += weight * sig(s)
        weight_sum += weight
    return total / weight_sum

games = []
for event in manifest["events"]:
    for series in event["series"]:
        for listed in series["games"]:
            mid = int(listed["match_id"])
            if not cache.has(mid, index): continue
            p = cache.read(mid, index)
            if not isinstance(p.get("radiant_win"), bool): continue
            rad = [pl["hero_id"] for pl in p["players"] if pl["player_slot"] < 128]
            dire = [pl["hero_id"] for pl in p["players"] if pl["player_slot"] >= 128]
            if len(rad) != 5 or len(dire) != 5: continue
            games.append((int(event["league_id"]), event["name"], rad, dire, 1.0 if p["radiant_win"] else 0.0))
print("games:", len(games), "| radiant won:", round(np.mean([g[4] for g in games]), 4))

def auc(p, y):
    order = np.argsort(p); ranks = np.empty(len(p)); ranks[order] = np.arange(1, len(p) + 1)
    # average ranks for ties
    for v in np.unique(p):
        m = p == v
        if m.sum() > 1: ranks[m] = ranks[m].mean()
    pos = y == 1; n1 = pos.sum(); n0 = len(y) - n1
    return (ranks[pos].sum() - n1 * (n1 + 1) / 2) / (n1 * n0)

def report(name, p, y):
    p = np.clip(np.asarray(p, float), 1e-15, 1 - 1e-15); y = np.asarray(y, float)
    acc = np.mean((p >= 0.5) == (y == 1)); ll = -np.mean(y * np.log(p) + (1 - y) * np.log(1 - p)); br = np.mean((p - y) ** 2)
    print(f"{name:<46} n={len(y):4d} acc={acc:.4f} auc={auc(p, y):.4f} logloss={ll:.4f} brier={br:.4f}")

known = set(i for i in model["hero_ids"] if i > 0)
all_heroes = sorted({h for g in games for h in g[2] + g[3]})
print("heroes seen in 2026:", len(all_heroes), "| known to the shipped model:", len(known & set(all_heroes)))
covered = [g for g in games if all(h in known for h in g[2] + g[3])]
print("drafts the shipped model can score:", len(covered), f"({len(covered) / len(games):.1%})")
picks = [h for g in games for h in g[2] + g[3]]
print("share of all picks that are heroes the model does not know:", round(np.mean([h not in known for h in picks]), 4))
if covered:
    y = [g[4] for g in covered]
    report("shipped model, drafts it can score", [shipped(g[2], g[3]) for g in covered], y)
    report("  always 50 %", [0.5] * len(y), y)
    report("  always the Radiant base rate", [np.mean(y)] * len(y), y)

# --- retrain on the 2026 games, leave one event out -------------------------------------------------------------
ids = all_heroes; pos = {h: i for i, h in enumerate(ids)}; n = len(ids)
leagues = np.array([g[0] for g in games]); y_all = np.array([g[4] for g in games])
def hero_matrix():
    x = np.zeros((len(games), n))
    for r, g in enumerate(games):
        for h in g[2]: x[r, pos[h]] += 1
        for h in g[3]: x[r, pos[h]] -= 1
    return x
def fit(x, y, l2, iters=60):
    x1 = np.hstack([np.ones((len(x), 1)), x]); w = np.zeros(x1.shape[1]); pen = np.full(x1.shape[1], l2); pen[0] = 0
    for _ in range(iters):
        p = 1 / (1 + np.exp(-np.clip(x1 @ w, -40, 40)))
        grad = x1.T @ (p - y) / len(y) + pen * w
        hess = (x1 * (p * (1 - p))[:, None]).T @ x1 / len(y) + np.diag(pen)
        w -= np.linalg.solve(hess + 1e-9 * np.eye(len(w)), grad)
    return w
def cv(x, l2):
    out = np.zeros(len(games))
    for lg in np.unique(leagues):
        te = leagues == lg; w = fit(x[~te], y_all[~te], l2)
        out[te] = 1 / (1 + np.exp(-(w[0] + x[te] @ w[1:])))
    return out
x = hero_matrix()
print("\nretrain on 2026 games, heroes only, leave one event out:")
report("  always the Radiant base rate (per fold)", np.concatenate([np.full((leagues == lg).sum(), y_all[leagues != lg].mean()) for lg in np.unique(leagues)]),
       np.concatenate([y_all[leagues == lg] for lg in np.unique(leagues)]))
for l2 in (0.003, 0.01, 0.03, 0.1, 0.3, 1.0):
    report(f"  heroes only, L2={l2}", cv(x, l2), y_all)

# 28. The draft model ships as an experiment

> **Status:** accepted · **Decided:** 9 December 2026 · **Recorded:** 9 December 2026

## Context

The draft simulation turns ten picked heroes into a chance to win. Its model was trained on public games of 2015
and knows 110 heroes. On the 905 professional games of 2026 it can score 61
drafts, and on those it is no better than a coin flip.

## Decision

- The page stays in the application. Its documentation marks it **experimental** and shows the failed test on
  current games next to the good test on old ones.
- The page **refuses** a draft that contains a hero the model does not know. It does not estimate one.
- The model was retrained on the same old data with a better method. No new data was collected.
- The training code is in the repository. The data, about 1.4 GB, is not.
- Scoring runs in the frontend from a model file. The backend supplies only the hero list; no stored game is used.

## Alternatives

| Option | Why not |
| --- | --- |
| Train on the 905 professional games | Tried: 54 % accuracy at best, with the log loss of a coin flip. Too few games |
| Collect current public games and retrain | Not done. The author decided on 9 December 2026 to use no new data |
| Score an unknown hero through the model's placeholder input | The answer would look as certain as any other |
| Present the number as a prediction | The measured quality does not support it |

## Consequences

- Most current drafts get "No prediction", because one new hero is enough to refuse a draft.
- The quality numbers cannot be reproduced from the repository alone: the data is missing.
- The model has no tie to the stored games. It cannot improve as DotaOps imports more of them.
- The [win probability model](0009-win-probability-model.md) is a separate model with its own validation.

## Evidence

| What | Where |
| --- | --- |
| Description | [Draft simulation](../features/draft-simulation.md), [Draft model](../features/draft-model.md) |
| Every number and what was tried | [How the draft model was trained](../features/draft-model-training.md) |
| Code | `frontend/src/lib/draft-prediction.ts`, `DotaOps-prediction/grouped_l2.py` |
| Tests | `frontend/src/lib/draft-prediction.test.ts` |
| The issue | "52. Validiraj in nadgradi Draft Simulation ter predictive analytics", closed as not planned |

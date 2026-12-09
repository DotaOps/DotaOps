# Dota Draft Win Predictor

Binary classifier for a Dota-style 5v5 draft.

This folder holds the code that trained the draft model of DotaOps. The application reads the trained model from
`frontend/public/models/draft_best.json`. What the model does and how good it is: `docs/features/draft-model.md`.

## The shipped model

Since 9 December 2026 the application's model comes from `grouped_l2.py`, not from the `train` command below:

```powershell
python grouped_l2.py select               # choose the L2 strengths inside the train drafts
python grouped_l2.py test                 # the fair test: train on 49,999 drafts, score 100,000 others once
python grouped_l2.py select --all-labels  # choose the L2 strengths for the fit on every labeled draft
python grouped_l2.py train                # writes models/draft_grouped_l2.json
python grouped_l2.py nested               # nested cross-validation of the two steps above
Copy-Item models/draft_grouped_l2.json ../frontend/public/models/draft_best.json
```

It keeps the features and the file layout of `draft_model.py`. It gives the hero weights, the ally-pair weights and
the counter weights each their own L2 strength and trains to convergence, so it needs no calibration and no second
model.

| On the 100,000 test drafts | Accuracy | AUC | Log loss |
| --- | ---: | ---: | ---: |
| `models/draft_ensemble_holdout.json` (the earlier method) | 60.0 % | 0.637 | 0.6627 |
| `grouped_l2.py test` | 60.2 % | 0.640 | 0.6614 |

Nested cross-validation over all 149,999 labeled drafts: accuracy 60.7 % (95 % interval 60.5 to 61.0 %), AUC 0.649,
log loss 0.6573. Every outer fold chose the L2 strengths that `train` uses.

The rest of this file describes `draft_model.py`, which trained the model that shipped until then.

## What is not in the repository

| Folder | Content | Why it is left out |
| --- | --- | --- |
| `archive/` | The training data: `players.csv`, `match.csv`, `hero_names.csv`, `test_player.csv`, `test_labels.csv` | About 1.4 GB |
| `models/` | The models that the commands below write | They are outputs; the one in use is copied to the frontend |

Without `archive/`, the `train`, `evaluate` and `experiment` commands cannot run. `predict` and `heroes` need only a
model file, for example `--model ../frontend/public/models/draft_best.json`.

Input:

```text
5 heroes on Team A + 5 heroes on Team B
```

Output:

```text
Probability Team A wins
```

The current best model is a sparse logistic regression over draft features:

```text
+1 = Team A/Radiant picked the hero
-1 = Team B/Dire picked the hero
target = Radiant win
```

It can use:

- hero strength features
- same-team hero pair synergy features
- cross-team hero counter features
- optional aggregate role/profile features
- optional Platt calibration for better probability output
- probability averaging across multiple sparse models

## Train

```powershell
python draft_model.py train `
  --archive archive `
  --output models/draft_best.json `
  --feature-set pairs `
  --include-test-labels `
  --l2 0.01 `
  --calibrate `
  --retrain-full
```

`models/draft_best.json` is the production ensemble trained/calibrated from all 150k labeled drafts. `models/draft_ensemble_holdout.json` is the fair holdout-tested ensemble trained only on the original train split and evaluated on `test_player.csv` / `test_labels.csv`.

## Evaluate

```powershell
python draft_model.py evaluate --model models/draft_ensemble_holdout.json
```

Measured holdout result:

```text
accuracy=0.6004  auc=0.6374  log_loss=0.6627
```

The original hero-only baseline was about:

```text
accuracy=0.5938  auc=0.6296  log_loss=0.6703
```

## Experiment

```powershell
python draft_model.py experiment --run-fm --save-best --output models/draft_best.json
```

This compares hero-only, pair/counter, pair/counter+role, calibrated variants, L2 values, and a small factorization-machine nonlinear model.

The latest extra pass also tried side-specific features, target-encoded empirical features, a NumPy embedding neural net, and a two-model ensemble. The ensemble was the only option that improved the fair holdout accuracy.

## Predict

```powershell
python draft_model.py predict `
  --model models/draft_best.json `
  --team-a "Omniknight,Spectre,Wraith King,Slardar,Lich" `
  --team-b "Lina,Queen of Pain,Nature's Prophet,Axe,Rubick"
```

By default Team A is treated as Radiant. Use `--team-a-side dire` if Team A is Dire, or `--team-a-side neutral` to remove the learned Radiant side bias.

To list accepted hero names and IDs:

```powershell
python draft_model.py heroes --model models/draft_best.json
```

## Test on professional games

```powershell
python -I DotaOps-prediction/evaluate_pro_games.py
```

Run it from the repository root. It scores the shipped model on the games of the 2026 season in `replay-cache/` and
needs no training data. Result of 9 December 2026: the model can score 61 of 905 drafts (6.7 %), with an accuracy of
50.8 % and a log loss of 0.710 on them.

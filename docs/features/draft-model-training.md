# How the draft model was trained

The data, the steps and the results behind the [draft model](draft-model.md), and what was tried without success.

> **Status:** current · **Tested:** 9 December 2026: every step was run with the scripts in `DotaOps-prediction/`

## In short

- The model learned from 149,999 drafts of public games played in 2015. It is a logistic regression.
- Its settings were chosen by cross-validation, then a twin model was tested once on 100,000 drafts it never saw.
- On that test it is right in 60.2 % of drafts. Always saying "Radiant" is right in 51.9 %.

## The data

| | Train drafts | Test drafts |
| --- | --- | --- |
| Files | `players.csv`, `match.csv` | `test_player.csv`, `test_labels.csv` |
| Drafts | 49,999 | 100,000 |
| Radiant won | 51.9 % | 51.9 % |
| Played | 5 to 18 November 2015 | Not recorded |

- A draft is the five heroes of each side and who won. Nothing else from the files is used.
- The train games are 97 % ranked All Pick and 3 % Captains Mode.
- One of 50,000 train games is left out: a side has two players without a hero.
- The data is about 1.4 GB and is not in the repository.

## The steps

| Step | Drafts used | Command | Result |
| --- | --- | --- | --- |
| 1. Choose the settings | The 49,999 train drafts, five-fold cross-validation | `select` | Hero weights almost free, pair weights held at 0.01 |
| 2. Test once | Train on the 49,999, score the 100,000 | `test` | 60.2 % accuracy |
| 3. Choose the settings for the final fit | All 149,999, five-fold cross-validation | `select --all-labels` | Pair weights held at 0.005 |
| 4. Train the model that ships | All 149,999 | `train` | `draft_best.json` |

Step 1 never reads the test drafts, so step 2 is a fair test. Steps 3 and 4 use them, because the final model
should learn from all the data. Three times as many drafts need a weaker hold on the weights.

## Step 1: the settings

"Held at" is the L2 strength: a higher number keeps the weights closer to zero. Results of the cross-validation
inside the train drafts:

| Setting | Accuracy | Log loss |
| --- | ---: | ---: |
| Heroes only, no pairs | 60.3 % | 0.6621 |
| One strength for all weights, 0.003 | 60.2 % | 0.6627 |
| One strength for all weights, 0.01 | 60.6 % | 0.6602 |
| One strength for all weights, 0.02 | 60.6 % | 0.6628 |
| Heroes 0.0001, allies 0.003, opponents 0.003 | 60.3 % | 0.6625 |
| **Heroes 0.0001, allies 0.01, opponents 0.01** | **60.6 %** | **0.6587** |
| Heroes 0.0001, allies 0.03, opponents 0.03 | 60.6 % | 0.6599 |

- 18 settings were compared, and the lowest log loss was taken. The hold on the hero weights hardly matters: 0,
  0.0001 and 0.001 give the same result.
- One strength for all weights is what the earlier training used, with 0.01 and 0.02. A single number has to hold
  the hero weights and the pair weights equally firmly.

## Step 2: the fair test

| Model | Accuracy | AUC | Log loss |
| --- | ---: | ---: | ---: |
| Always Radiant | 51.9 % | 0.500 | 0.6925 |
| Earlier method: two models averaged, then calibrated | 60.0 % | 0.637 | 0.6627 |
| **New method** | **60.2 %** | **0.640** | **0.6614** |

- New minus earlier, with a 95 % interval from 2,000 resamples of the test drafts: log loss -0.0013 (-0.0017 to
  -0.0010), accuracy +0.2 points (+0.03 to +0.33).
- The chances are honest: when the model says 60 to 70 %, team A won 63.7 % of the time, and every band of ten
  points is within 1.5 points.
- 1.2 % of the test drafts get a chance outside 20 to 80 %.

## Steps 3 and 4: the model that ships

| Setting, cross-validated on all 149,999 drafts | Accuracy | Log loss |
| --- | ---: | ---: |
| Heroes only, no pairs | 60.0 % | 0.6627 |
| One strength for all weights, 0.01 | 60.7 % | 0.6600 |
| One strength for all weights, 0.003 | 60.7 % | 0.6575 |
| Heroes 0.0001, pairs 0.01 | 60.7 % | 0.6584 |
| **Heroes 0.0001, pairs 0.005** | **60.7 %** | **0.6573** |
| Heroes 0.0001, pairs 0.003 | 60.7 % | 0.6572 |

- 0.005 and 0.003 are tied; the firmer one was taken.
- With three times the data, one well-chosen strength is almost as good as one per group (0.6575 against 0.6573).
  Most of the gain over the earlier model comes from a weaker hold and from training until it converges.
- The 60.7 % is slightly optimistic, because the setting was chosen on the same drafts. The 60.2 % of step 2 is the
  cautious number.
- The fit has no randomness: a rerun gives the same weights.

## What changed against the earlier model

| | Earlier, of June 2026 | Now |
| --- | --- | --- |
| Models | Two, averaged | One |
| Hold on the weights | One strength for all | One per group |
| Training | 260 steps of Adam | L-BFGS until it converges |
| Calibration step | Needed | Not needed |
| Inputs and file layout | | The same, so the application's code did not change |

## What did not work

| Idea | Result |
| --- | --- |
| A low-rank model of the hero pairs (2, 4 or 8 numbers per hero) | Log loss 0.6598 in step 1, worse than 0.6587. Its script was not kept |
| Training on the 905 professional games of 2026 | 54 % accuracy at best, log loss of a coin flip: too few games |
| Testing on those 905 games | The model knows the heroes of only 61 drafts and gets 50.8 % of them right |

The last row is the model's real limit: it comes from the age of the data, not from the training. See
[Draft model](draft-model.md), "Limits".

## Run it again

From `DotaOps-prediction/`, with the data in `archive/`:

```powershell
python grouped_l2.py select
python grouped_l2.py test
python grouped_l2.py select --all-labels
python grouped_l2.py train
Copy-Item models/draft_grouped_l2.json ../frontend/public/models/draft_best.json
```

The test on the professional games needs only the season's raw cache:

```powershell
python -I DotaOps-prediction/evaluate_pro_games.py
```

## Where to look

| What | Where |
| --- | --- |
| Training, selection and the fair test | `DotaOps-prediction/grouped_l2.py` |
| The earlier training | `DotaOps-prediction/draft_model.py` |
| Test on professional games | `DotaOps-prediction/evaluate_pro_games.py` |
| The model in the application | `frontend/public/models/draft_best.json`; its `training_summary` repeats the settings and the result |
| What the model is and how it is scored | [Draft model](draft-model.md) |

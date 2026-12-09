# Win probability (public analytics, phase 5)

The game page draws Radiant's chance to win at every minute of a game. This line is a **DotaOps model**, not a Valve
or OpenDota value: a logistic regression trained on the replayed 2026 pro season. This file is the method and the
validation. The API contract (features, model file, score formula, rounding) is
[public-analytics-api.md](public-analytics-api.md), section 20; the plan is
[public-analytics-plan.md](../plans/public-analytics-plan.md), section 7.

Model `wp-2026-1`, trained on 6 December 2026 by `tools/replay/win_probability.py`.

## 1. Inputs

One value per minute `m` from the horn, for `m = 0 .. n - 1`, where `n` is the shorter length of the two stored
curves. At minute `m`:

| Feature | Value |
| --- | --- |
| `gold_lead` | Radiant's gold lead (`radiant_gold_adv[m]`) / 10,000 |
| `xp_lead` | Radiant's XP lead (`radiant_xp_adv[m]`) / 10,000 |
| `minute` | `m / 10` |
| `gold_lead_x_minute`, `xp_lead_x_minute` | the leads times `minute`, so a lead can count less (or more) as the game goes on |
| `tower_lead` | towers gained by Radiant minus towers gained by Dire, up to second `60 m` |
| `barracks_lead` | the same for barracks |
| `aegis` | `1` when Radiant holds the Aegis, `-1` for Dire, else `0` |

- **Gold is gold earned, not net worth.** OpenDota's `radiant_gold_adv` is the Radiant sum of `gold_t` minus the Dire
  sum, and `gold_t` is total gold earned (it never falls). The payload has no net worth per minute. This is the
  phase 1 deviation in [public-analytics-plan.md](../plans/public-analytics-plan.md) ("Deviations from section 6").
- **Objectives** are the game's stored objectives (`match_game_objectives`, contract section 12): a fallen tower or
  barracks counts for the side that did not own it. The objective features use exactly the importer's mapping
  as `recompute_games.expected_objectives` reproduces it (copied in `win_probability.game_objectives`; on the season
  the two agree on all 905 games).
- **Aegis.** The latest Aegis pickup in the last five minutes (`60 m - 300 < t <= 60 m`) decides. The payload does
  not say when the Aegis holder died or used it, so the model assumes the full five minutes. Stolen Aegis events are
  not stored and do not count.

Not used: heroes and draft, items, buybacks, kills, Roshan kills and Tormentors.

## 2. Training data

Every game of the 2026 season manifest (`tools/replay/manifests/2026.json`), read from the raw cache
(`replay-cache/`, checksums verified): **905 games from 8 events, 40,725 rows** (one row per game per minute). All
905 games are parsed and have both curves; none was skipped. Radiant won 459 games (50.7 %) and 49.3 % of the rows,
because Radiant's losses ran longer. The target is `radiant_win`.

## 3. Model

Logistic regression with a bias. It minimises the mean log loss over the rows plus `0.001 / 2` times the sum of the
squared weights; the bias is not penalised. It is fitted by Newton's method (IRLS) from zeros, with no randomness, so
a rerun gives the same weights. The L2 value was fixed beforehand; a check with 0, 0.0001 and 0.01 gave the same
choice of features.

The shipped model (the file holds the full double values):

| Feature | Weight |
| --- | ---: |
| bias | 0.0325 |
| `gold_lead` | 2.1486 |
| `xp_lead` | 0.8340 |
| `minute` | -0.0391 |
| `gold_lead_x_minute` | -0.2561 |
| `xp_lead_x_minute` | -0.1482 |
| `tower_lead` | 0.0433 |
| `barracks_lead` | 0.2605 |
| `aegis` | 0.1279 |

In log-odds, a 10,000 gold lead is worth 2.15 at the horn and 1.12 at minute 40. One barracks is worth 0.26, the
Aegis 0.13, and a tower only 0.04, probably because a tower's gold is already in the gold lead.

## 4. Validation

**Scheme: leave one event out.** Eight folds, one per event (`league_id`). Each event's games are scored by a model
fitted on the other seven events only, so no game is in both the training and the test set. The held-out predictions
of all eight folds are pooled (40,725 rows) and scored:

- **Brier score:** the mean squared difference between the predicted chance and the result (0 or 1). Lower is better;
  a constant 50 % scores 0.25.
- **Log loss:** the mean negative log of the chance given to what happened (chances clipped to `[1e-15, 1 - 1e-15]`).
  Lower is better; a constant 50 % scores 0.6931.
- **Accuracy:** the share of rows where the side given 50 % or more won (exactly 50 % counts as a Radiant call).

**Baselines:** a constant 50 %; "the side ahead in gold wins" (100 % or 0 % by the sign of the gold lead, 50 % when
even; its log loss is not defined, because it gives 0 % to games that were won); and a gold-only model (`gold_lead`,
`minute`, `gold_lead_x_minute`, fitted the same way). **Candidates:** (a) the base model (gold, XP, minute and both
interactions) and (b) the base model plus `tower_lead`, `barracks_lead` and `aegis`.

### 4.1 Overall (pooled, cross-validated)

| Model | Brier | Log loss | Accuracy |
| --- | ---: | ---: | ---: |
| Constant 50 % | 0.2500 | 0.6931 | 49.3 % |
| Side ahead in gold wins | 0.2702 | n/a | 72.6 % |
| Gold-only model | 0.1791 | 0.5289 | 72.3 % |
| (a) Base | 0.1794 | 0.5294 | 72.2 % |
| **(b) Base + objectives (shipped)** | **0.1779** | **0.5253** | **72.7 %** |

The constant's accuracy is the share of rows Radiant won. The model calls the winner about as often as "the side
ahead in gold wins"; what it adds is a usable chance: its Brier score is a third lower, because it does not give 0 % or
100 % to a game that is still open.

### 4.2 Per time bucket

Rows per bucket: 0–9 minutes 9,050 (905 games), 10–19 9,037 (905), 20–29 8,770 (901), 30+ 13,868 (825).

| Brier | 0–9 | 10–19 | 20–29 | 30+ |
| --- | ---: | ---: | ---: | ---: |
| Constant 50 % | 0.2500 | 0.2500 | 0.2500 | 0.2500 |
| Side ahead in gold wins | 0.3726 | 0.2948 | 0.2249 | 0.2159 |
| Gold-only model | 0.2362 | 0.1965 | 0.1493 | 0.1494 |
| (a) Base | 0.2365 | 0.1962 | 0.1493 | 0.1502 |
| **(b) Shipped** | 0.2373 | 0.1971 | 0.1503 | **0.1441** |

| Log loss | 0–9 | 10–19 | 20–29 | 30+ |
| --- | ---: | ---: | ---: | ---: |
| Constant 50 % | 0.6931 | 0.6931 | 0.6931 | 0.6931 |
| Gold-only model | 0.6649 | 0.5754 | 0.4549 | 0.4567 |
| (a) Base | 0.6657 | 0.5745 | 0.4541 | 0.4586 |
| **(b) Shipped** | 0.6672 | 0.5767 | 0.4562 | **0.4429** |

| Accuracy | 0–9 | 10–19 | 20–29 | 30+ |
| --- | ---: | ---: | ---: | ---: |
| Constant 50 % | 50.7 % | 50.7 % | 50.6 % | 46.7 % |
| Side ahead in gold wins | 60.9 % | 70.5 % | 77.5 % | 78.4 % |
| Gold-only model | 60.4 % | 70.5 % | 77.4 % | 78.1 % |
| (a) Base | 60.6 % | 70.4 % | 77.4 % | 77.7 % |
| **(b) Shipped** | 60.2 % | 70.4 % | 77.1 % | **79.6 %** |

The first ten minutes are close to a coin flip for every model. From minute 20 the leads explain much more.

### 4.3 Calibration (shipped model, pooled)

| Predicted Radiant chance | Rows | Mean predicted | Radiant won |
| --- | ---: | ---: | ---: |
| 0–10 % | 4,255 | 4.2 % | 6.1 % |
| 10–20 % | 2,791 | 15.0 % | 14.3 % |
| 20–30 % | 2,883 | 25.0 % | 23.2 % |
| 30–40 % | 3,648 | 35.2 % | 33.0 % |
| 40–50 % | 6,298 | 45.8 % | 41.9 % |
| 50–60 % | 7,860 | 53.9 % | 57.4 % |
| 60–70 % | 3,815 | 64.7 % | 65.6 % |
| 70–80 % | 2,830 | 74.8 % | 75.7 % |
| 80–90 % | 2,756 | 85.0 % | 85.4 % |
| 90–100 % | 3,589 | 95.6 % | 94.5 % |

In every bin the observed rate is within four points of the mean prediction. Near 50 % the model is a little too
cautious (games it calls 40–50 % Radiant are won 41.9 % of the time, 50–60 % ones 57.4 %), and at the ends a little too
sure (4.2 % predicted, 6.1 % won). The calibration is not poor, so the plan's fallback (extra pro games for
training) does not look needed.

### 4.4 Per fold

| Held-out event | Games | Rows | Brier (b) | Log loss (b) | Accuracy (b) | Log loss (a) |
| --- | ---: | ---: | ---: | ---: | ---: | ---: |
| The International 2026 | 147 | 6,953 | 0.1820 | 0.5426 | 72.7 % | 0.5553 |
| DreamLeague Season 29 | 185 | 8,469 | 0.1799 | 0.5303 | 72.6 % | 0.5334 |
| BLAST SLAM VII | 102 | 4,534 | 0.1690 | 0.5002 | 73.6 % | 0.5034 |
| Esports World Cup 2026 | 157 | 6,887 | 0.1661 | 0.4927 | 74.2 % | 0.4926 |
| 1win Essence II | 60 | 2,487 | 0.2096 | 0.6096 | 65.1 % | 0.6064 |
| BLAST SLAM VIII | 87 | 3,890 | 0.1680 | 0.4986 | 73.4 % | 0.5014 |
| PARI UNIVERSE by FISSURE | 84 | 3,738 | 0.1607 | 0.4822 | 77.3 % | 0.4894 |
| BLAST SLAM IX | 83 | 3,767 | 0.2044 | 0.5869 | 68.9 % | 0.5887 |

## 5. Objective features: adopted

The rule, fixed before the run: towers, barracks and Aegis are added only if they lower **both** the pooled
cross-validated log loss and the Brier score of the base model. They do: log loss 0.5294 to 0.5253, Brier 0.1794 to
0.1779. So the shipped model is (b).

The gain is small and comes from games past minute 30 (log loss 0.4586 to 0.4429), where destroyed barracks and the
Aegis say something the gold lead does not. Before minute 30, (b) is slightly worse than (a) (log loss up by
about 0.002 per bucket). Six of the eight held-out events improve on both numbers; Esports World Cup 2026 and 1win
Essence II get slightly worse.

## 6. Serving

- The model file is `backend/src/main/resources/analytics/win-probability/wp-2026-1.json` (format in contract
  section 20): version, type, target, creation time, the bias, the features in order with their weights, and a
  summary of the training and of this validation. A new model gets a new version and a new file; a feature name the
  backend does not know is an error at startup.
- The backend computes the line when a game page is read, from the stored `radiant_gold_adv`, `radiant_xp_adv` and
  objectives: `z = bias + sum(weight × feature)`, adding the products to the bias in the file's order,
  `p = 1 / (1 + exp(-z))`, and the value is `100 p` rounded to two decimals, half away from zero. It returns
  `timeline.winProbability` with the `modelVersion`, so a reader knows which model drew the line. Dire's chance is
  `100` minus the value. A partial (unparsed) game has no timeline and so no line; a full game whose stored curve is
  empty has `winProbability: null`.

## 7. The check

`tools/replay/win_probability.py` holds a Python copy of the score (`score_payload`): the same features from the raw
cache and the same formula from the model file. On the season its 40,725 values equal the training script's own
predictions after rounding. The check in `tools/replay/recompute_games.py` (contract section 20) computes the line of
every full game page from the raw cache and the model file and compares it with the API's; a value matches when it
differs by at most `0.01`, because `exp` may differ in its last bit between Java and Python. The rounding reads the
double in its shortest decimal form (as Java's `BigDecimal.valueOf` does), then rounds half away from zero.

## 8. Limits

- **Pro games only.** The model learned how leads turn into wins in top-level pro play. Amateur games throw leads
  more often and run on other gold curves, so for DotaOps' own tournaments the line is a rough guide, not a measured
  chance.
- **Replayed games were in the training data.** The shipped model was fitted on all 905 games, so the line on a
  replayed game comes from a model that saw that game. Its in-sample numbers (Brier 0.1761, log loss 0.5199,
  accuracy 73.0 %) are a little better than the honest ones; this is why the cross-validated numbers of section 4 are
  the ones reported.
- **Rows are not independent.** The 40,725 rows come from 905 outcomes; all rows of a game share its result, so the
  numbers are less precise than the row count suggests. Long games weigh more: games past 30 minutes give a third of
  the rows.
- **Few inputs.** No draft, items, buybacks or hero timings; gold earned instead of net worth; the Aegis is assumed
  held for five minutes.

## 9. Rerun

```powershell
python -I tools/replay/win_probability.py train --cache replay-cache --manifest tools/replay/manifests/2026.json `
  --output backend/src/main/resources/analytics/win-probability/wp-2026-1.json `
  --report tools/replay/reports/win-probability-2026.json
python -I tools/replay/win_probability.py score --match 8942993144
python -I -m unittest discover -s tools/replay -p "test_win_probability.py"
```

`train` prints one line per model and writes the model file and the full report (every model's overall, bucket,
calibration and per-fold numbers, the fold weights and the decision; a generated file, not committed). A rerun gives
the same weights; only `createdAtUtc` changes. `score` prints one cached game's line, ten minutes per row.

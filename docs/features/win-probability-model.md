# Win probability model

How DotaOps estimates Radiant's chance to win at every minute of a played game. The [game page](game-page.md) draws
the result as a line.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- A logistic regression with eight inputs: the gold and experience leads, the minute, and the objectives taken.
- It was trained on 905 professional games of the 2026 season and validated by leaving one event out at a time.
- It calls the winner in 72.7 % of game minutes. It is a DotaOps estimate, not a value from Valve or OpenDota.

## The inputs

One set of values per minute `m` of the game:

| Input | Value |
| --- | --- |
| `gold_lead` | Radiant's lead in gold earned, divided by 10,000 |
| `xp_lead` | Radiant's lead in experience, divided by 10,000 |
| `minute` | `m` divided by 10 |
| `gold_lead_x_minute`, `xp_lead_x_minute` | The lead times `minute`, so that a lead can count less late in the game |
| `tower_lead` | Towers taken by Radiant minus towers taken by Dire so far |
| `barracks_lead` | The same for barracks |
| `aegis` | `1` when Radiant picked up the Aegis in the last five minutes, `-1` for Dire, else `0` |

The model does not use the draft, the items, kills, buybacks or Roshan kills.

## The formula

```text
z = bias + sum(weight × input)
chance = 1 / (1 + exp(-z))
```

The page shows `100 × chance`, rounded to two decimals. Dire's chance is 100 minus that.

| Input | Weight |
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

**How to read the weights.** A lead of 10,000 gold is worth 2.15 at the start and 1.12 at minute 40: the same lead
decides less in a long game. One barracks is worth 0.26. A tower is worth only 0.04, probably because its gold is
already in the gold lead.

**An example.** Minute 30, Radiant ahead by 8,000 gold, 5,000 experience and two towers:
`z = 1.30`, so Radiant's chance is 78.6 %.

## Training

| | |
| --- | --- |
| Data | 905 games of 8 events of the 2026 season, one row per game per minute: 40,725 rows |
| Target | Did Radiant win the game? |
| Fit | Newton's method with a small L2 penalty. It has no randomness, so a rerun gives the same weights |
| Script | `tools/replay/win_probability.py` |
| Result | `wp-2026-1.json`, a versioned file inside the backend |

## How good it is

Each event was scored by a model that was trained on the other seven events.

| Model | Brier score | Log loss | Accuracy |
| --- | ---: | ---: | ---: |
| Always 50 % | 0.2500 | 0.6931 | 49.3 % |
| "The side ahead in gold wins" | 0.2702 | – | 72.6 % |
| **This model** | **0.1779** | **0.5253** | **72.7 %** |

- Lower is better for the Brier score and the log loss.
- The model names the winner about as often as "the side ahead in gold wins". What it adds is a usable chance: it
  does not say 100 % for a game that is still open.
- When it says 70 to 80 %, Radiant won 75.7 % of the time. In every band the result is within four points.
- The first ten minutes are close to a coin flip: 60.2 % accuracy. After minute 30 it is 79.6 %.

## How it is served

- The line is not stored. `WinProbabilityModel` computes it from the stored curves and objectives when a game page
  is read, and returns it as `timeline.winProbability` with the model version.
- The backend refuses to start when the file is missing, has another version or names an input the code does not
  know.
- A game that OpenDota has not parsed has no curves, so it has no line.

## Limits

- **Professional games only.** In amateur games a lead is lost more often, so for DotaOps tournaments the line is a
  rough guide.
- **Gold earned, not net worth.** The OpenDota data has no net worth per minute.
- **The Aegis is assumed to last five minutes.** The data does not say when it was used.
- **Few inputs.** Two games with the same leads and objectives get the same chance, whatever the heroes.
- **The replayed games were in the training data.** That is why the numbers above come from held-out events.

## Where to look

| What | Where |
| --- | --- |
| Scoring | `backend/src/main/java/si/um/feri/dotaops/backend/analytics/service/WinProbabilityModel.java` |
| Weights | `backend/src/main/resources/analytics/win-probability/wp-2026-1.json` |
| Training and the Python copy of the score | `tools/replay/win_probability.py` |
| Tests | `WinProbabilityModelTest`, `tools/replay/test_win_probability.py` |
| Check of the served line against the raw data | `tools/replay/recompute_games.py` |
| Full method, every validation table, how to retrain | [analytics-win-probability.md](../reference/analytics-win-probability.md) |
| Why the project has its own model | [Decision 0009](../decisions/0009-win-probability-model.md) |

## How this page was checked

The weights, the training numbers and the model's validation numbers were read from the model file. The example was
computed from that file. The two baselines come from the method page of 6 December 2026. The training was not run
again for this page.

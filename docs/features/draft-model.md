# Draft model

How the [draft simulation](draft-simulation.md) turns ten picked heroes into a chance to win.

> **Status:** experimental · **Verified:** 9 December 2026 against the code at `f24a113` and the model file trained
> that day

## In short

- One logistic regression. Its inputs are the heroes, the pairs of allies and the pairs of opponents.
- It was trained on public games from 2015, so it knows 110 heroes and an old version of the game.
- It names the winner in about 61 % of drafts of that time. Always saying "Radiant" is right in 52 %. Treat it as
  a draft tool, not a prediction model.

## The inputs

The model sees only which heroes each side picked. From the ten heroes it builds three groups of inputs:

| Group | What one input means | Count in a draft | Inputs in the model |
| --- | --- | ---: | ---: |
| Heroes | "This hero is on team A" (`+1`) or "on team B" (`-1`) | 10 | 111 |
| Allies | "These two heroes play together" on team A (`+1`) or team B (`-1`) | 20 | 6,105 |
| Opponents | "This hero plays against that hero" | 50 | 12,321 |

Every input has one weight, so the model holds 18,537 weights. A draft switches on 80 of them. The 111th hero is a
placeholder for "unknown"; the application never uses it.

## The formula

```text
score  = bias + sum(weight × input)
chance = 1 / (1 + exp(-score))
```

- `bias` is the advantage of the Radiant side: Radiant won 51.9 % of the training games.
- The weights are held small, each group with its own strength: the hero weights almost freely, the pair weights
  firmly. A hero is seen in thousands of games, one pair of heroes in a few dozen.

## The side

The page lets the user say which side team A plays.

| Choice | What the code does |
| --- | --- |
| Radiant (default) | Uses the formula as it is |
| Dire | Scores the draft with the teams swapped and returns 100 % minus that |
| Neutral | Leaves out the bias |

## Two examples

Computed with the application's own code and model file:

| Team A | Team B | A on Radiant | A on Dire | Neutral |
| --- | --- | ---: | ---: | ---: |
| Anti-Mage, Crystal Maiden, Earthshaker, Juggernaut, Puck | Axe, Bane, Mirana, Morphling, Shadow Fiend | 59.5 % | 55.8 % | 57.7 % |
| Omniknight, Spectre, Wraith King, Slardar, Lich | Lina, Queen of Pain, Nature's Prophet, Axe, Rubick | 93.8 % | 92.8 % | 93.3 % |

The second draft is built from heroes with the highest weights against heroes with the lowest. One-sided drafts
get extreme numbers, but they are rare: 1.2 % of the test drafts get a chance outside 20 to 80 %.

## How good it is

Measured on 100,000 drafts of 2015 that a twin of the model never saw:

| Model | Accuracy | AUC | Log loss |
| --- | ---: | ---: | ---: |
| Always Radiant | 51.9 % | 0.500 | 0.6925 |
| The model before 9 December 2026 | 60.0 % | 0.637 | 0.6627 |
| **This model** | **60.2 %** | **0.640** | **0.6614** |

- A log loss of 0.66 is close to the 0.69 of a coin flip: the draft alone says little about who wins.
- When the model says 60 to 70 %, team A won 63.7 % of the time. In every band the result is within 1.5 points.
- The heroes alone give 60.0 %. The pairs add less than one point.
- The twin learned from a third of the data. For the shipped model, nested cross-validation on all 149,999 drafts
  gives 60.7 % accuracy (95 % interval 60.5 to 61.0 %) and a log loss of 0.657.

[How the draft model was trained](draft-model-training.md) has the data, the steps, every number and what was
tried.

## Test on the 2026 professional games

The 905 professional games that DotaOps stores were scored on 9 December 2026:

| | |
| --- | --- |
| Heroes picked in those games | 126, of which the model knows 109 |
| Picks of a hero that the model does not know | 20.8 % |
| Drafts the model can score | 61 of 905 (6.7 %) |
| On those 61 drafts | Accuracy 50.8 %, log loss 0.710 |
| A coin flip | Accuracy 50 %, log loss 0.693 |

The model cannot score most current drafts, and on the few it can, it is no better than a coin flip. 61 drafts are
too few to say more.

## Limits

- **Old data.** Heroes released after 2015 are missing: the page marks them "No prediction" and refuses a draft that
  contains one. The known heroes have changed since then, too.
- **Public games, not tournaments.** The model was not trained on the games that DotaOps stores, and it fails the
  test on them above.
- **Heroes only.** It knows nothing about the players, the roles, the bans or the order of picks.
- **The training data is not in this repository.** The training code is, but without the data the numbers above
  cannot be reproduced.
- The issue "52. Validiraj in nadgradi Draft Simulation ter predictive analytics" was closed as not planned.

## Where to look

| What | Where |
| --- | --- |
| Scoring | `frontend/src/lib/draft-prediction.ts` |
| Model file | `frontend/public/models/draft_best.json`; `DOTAOPS_DRAFT_MODEL_PATH` names another file |
| Hero list for the page | `frontend/src/lib/draft-heroes.ts` |
| Tests | `frontend/src/lib/draft-prediction.test.ts` |
| Training | [How the draft model was trained](draft-model-training.md); code in [DotaOps-prediction/](../../DotaOps-prediction/README.md) |
| The page and its route handlers | [Draft simulation](draft-simulation.md) |
| The other model, for played games | [Win probability model](win-probability-model.md) |

## How this page was checked

The inputs, the formula and the side rules were read from the scoring code. The examples were computed with that
code on Node.js 22, and the training script gives the same numbers. The quality numbers come from the runs of
9 December 2026 that the training page describes.

Why it is built this way: [the draft model ships as an experiment](../decisions/0028-draft-model-as-experiment.md).

# Draft simulation

A public page that estimates which side wins a draft: `/draft-simulation`.

> **Status:** experimental · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- The user picks five heroes for each side. The page shows a win probability for both.
- The scoring runs in the frontend. The backend only supplies the hero catalog; the tournament data is not used.
- The model was trained on public games from 2015 and can score few current drafts. Treat the number as an
  illustration.

## How it works

1. The page loads the hero list from the route handler `GET /api/draft-simulation/heroes`. The handler reads the
   backend's hero catalog and marks the heroes that the model knows; the others show "No prediction".
2. When both sides have five heroes, it sends them to `POST /api/draft-simulation/predict`.
3. The route handler scores the draft with a model file and returns the two probabilities.

Both route handlers are part of the Next.js application. They keep no state and need no login.

## The model

| | |
| --- | --- |
| File | `frontend/public/models/draft_best.json` |
| Kind | One sparse logistic regression. The code also reads an average of several such models |
| Input | Which heroes each side picked; the features are the heroes, pairs on one side and pairs across sides |
| Output | The probability that the first side wins |

The code that trained the model is in `DotaOps-prediction/`; its data is not in the repository.
[Draft model](draft-model.md) explains the inputs, the formula, the training data and how good the model is.

## How it differs from the win probability of a game

| | Draft simulation | [Game page](game-page.md) |
| --- | --- | --- |
| Input | The ten picked heroes | The gold and experience curves and the objectives of a played game |
| Runs in | The frontend | The backend |
| Trained on | Public games from 2015 | 905 professional games of 2026 |
| Tested on held-out data | Yes, 60.2 % accuracy | Yes, 72.7 % accuracy |
| Explained in | [Draft model](draft-model.md) | [Win probability model](win-probability-model.md) |

## Limits

- Its only input is the ten heroes. It knows nothing about the players or the order of picks and bans.
- A draft with a hero that the model does not know gets no estimate.
- The issue "52. Validiraj in nadgradi Draft Simulation ter predictive analytics" was closed as not planned.
- The demo script does not show this page.

## Where to look

| What | Where |
| --- | --- |
| Page | `frontend/src/components/draft-simulation-page.tsx` |
| Scoring | `frontend/src/lib/draft-prediction.ts` |
| Route handlers | `frontend/src/app/api/draft-simulation/` |
| Tests | `frontend/src/lib/draft-prediction.test.ts` |

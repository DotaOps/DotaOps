# Draft simulation

A public page that estimates which side wins a draft: `/draft-simulation`.

> **Status:** experimental · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- The user picks five heroes for each side. The page shows a win probability for both.
- It runs entirely in the frontend. The backend and the tournament data are not involved.
- The quality of the model was not evaluated in this project. Treat the number as an illustration.

## How it works

1. The page loads the hero list from the route handler `GET /api/draft-simulation/heroes`.
2. When both sides have five heroes, it sends them to `POST /api/draft-simulation/predict`.
3. The route handler scores the draft with a model file and returns the two probabilities.

Both route handlers are part of the Next.js application. They keep no state and need no login.

## The model

| | |
| --- | --- |
| File | `frontend/public/models/draft_best.json` |
| Kind | Sparse logistic regression, or an average of several such models |
| Input | Which heroes each side picked; the features are the heroes, pairs on one side and pairs across sides |
| Output | The probability that the first side wins |

The code that trained the model is not in this repository.

## How it differs from the win probability of a game

| | Draft simulation | [Game page](game-page.md) |
| --- | --- | --- |
| Input | The ten picked heroes | The gold and experience curves and the objectives of a played game |
| Runs in | The frontend | The backend |
| Validated here | No | Yes, see [analytics-win-probability.md](../analytics-win-probability.md) |

## Limits

- Its only input is the ten heroes. It knows nothing about the players or the order of picks and bans.
- The issue "52. Validiraj in nadgradi Draft Simulation ter predictive analytics" was closed as not planned.
- The demo script does not show this page.

## Where to look

| What | Where |
| --- | --- |
| Page | `frontend/src/components/draft-simulation-page.tsx` |
| Scoring | `frontend/src/lib/draft-prediction.ts` |
| Route handlers | `frontend/src/app/api/draft-simulation/` |
| Tests | `frontend/src/lib/draft-prediction.test.ts` |

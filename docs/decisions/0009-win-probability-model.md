# 9. Win probability comes from our own versioned model, computed on read

> **Status:** accepted · **Decided:** December 2026, with the public analytics plan · **Recorded:** 9 December 2026

## Context

A game page is easier to read with a line that shows how likely each side was to win at each minute. OpenDota's
payload has no such value.

## Decision

- DotaOps computes the line with its own logistic-regression model, trained on the replayed professional season.
- The weights are a versioned file in the backend: `wp-2026-1.json`.
- The line is not stored. `WinProbabilityModel` computes it from the stored curves and objectives when the page
  is read.
- The page labels the line as a DotaOps estimate.

## Alternatives

| Option | Why not |
| --- | --- |
| Show no line | The gold and experience graph alone does not say how decisive a lead is |
| Store the line at import | A retrained model would need every game to be reprocessed |
| A larger model with more inputs | Harder to explain and to check by hand; the season is a small training set |

## Consequences

- A new model version changes every page at once, with no migration.
- The backend refuses to start with an unknown feature or a second file of the same version. A new feature needs
  code in three places.
- The model is simple on purpose. Its limits are written down with its validation.
- The cost is a small computation on every page view.

## Evidence

| What | Where |
| --- | --- |
| Method, validation and limits | [analytics-win-probability.md](../reference/analytics-win-probability.md) |
| Code | `analytics/service/WinProbabilityModel.java`, `tools/replay/win_probability.py` |
| Check of the served line | `tools/replay/recompute_games.py` |
| Tests | `WinProbabilityModelTest` |
| The plan that introduced it | [public-analytics-plan.md](../plans/public-analytics-plan.md), decision 8 |

# Evaluation results

What was measured, the result, and what each result proves. One page for the numbers that are otherwise spread over
five result pages.

> **Status:** current · **Compiled:** 9 December 2026 from the result pages named below. No measurement was run
> again for this page.

## In short

- **Correct:** 3,349,468 served values were recomputed from the raw data, and all of them match.
- **Fast enough:** every public endpoint answers within 100 ms at the 95th percentile, on a local machine.
- **Not measured:** usability, real traffic, and the hosted demo itself.

## The questions

The evaluation is technical; see [the decision](../decisions/0012-technical-evaluation.md). It asks four things:

| # | Question | Method |
| --- | --- | --- |
| 1 | Are the served statistics correct? | Recompute them from the raw OpenDota data with separate code |
| 2 | Are the two models any good? | Test each on data it was not trained on |
| 3 | Is it fast, and does it stay fast with more data? | Measure latency, count SQL statements, run parallel clients |
| 4 | Do the rules hold under failure and races? | Automated tests on PostgreSQL |

## 1. Correctness

The dataset is the 2026 professional season: 8 tournaments, 427 series, 905 games. Seven Python scripts compute
the expected values without the Java code and compare them with the API or the database.

| Compared | Values | Matched |
| --- | ---: | ---: |
| Database views and series results | 50,413 | 50,413 |
| Stored game data: advanced columns, positions, draft, objectives, timelines | 253,400 | 253,400 |
| Team, player and tournament analytics | 12,505 | 12,505 |
| Hero picks and bans | 26,384 | 26,384 |
| The hero, player and team tables, with filters | 248,679 | 248,679 |
| Every game page, the games list and the win probability line | 2,426,814 | 2,426,814 |
| Every hero, player and team page | 331,273 | 331,273 |
| **Total** | **3,349,468** | **3,349,468** |

- Run on 6 December 2026 on a clean database that holds only the season.
- The season has no cancelled or broken games, so nine edge cases are tested with hand-built games instead: an
  unknown winner, nine players, an unknown hero, a missing start time, a cancelled match, an unparsed game, a
  stand-in, a transfer, and one game imported twice. All nine pass.
- **Two bugs were found this way and fixed:** cancelled games were counted, and a game without a start time was
  placed in a time range by its creation time. Both were in one shared filter.

## 2. The models

| Model | Tested on | Result | A simple baseline |
| --- | --- | --- | --- |
| [Win probability](../features/win-probability-model.md) | 40,725 minutes of 905 games, each event scored by a model trained on the other seven | Brier score 0.178, accuracy 72.7 % | Always 50 %: Brier score 0.250 |
| [Draft model](../features/draft-model.md) | 100,000 drafts of 2015 that it never saw | Accuracy 60.2 % | Always Radiant: 51.9 % |
| Draft model | The 61 of 905 drafts of 2026 that it can score | Accuracy 50.8 % | A coin flip: 50 % |

- The win probability is honest about its chances: in every band of ten points, the observed result is within
  four points of the prediction.
- The draft model fails on current games. It is shipped as an experiment; see
  [the decision](../decisions/0028-draft-model-as-experiment.md).

## 3. Speed

| Measurement | Result | Date |
| --- | --- | --- |
| Latency of every public endpoint, 30 calls each, season-only database | p95 between 31 and 93 ms | 6 December |
| SQL statements for one request, with 10 times the data | The same number for every endpoint | 8 December |
| Database time with 10 times the data | At most 4.2 times longer | 8 December |
| 32 parallel clients, 3,936 requests, a pool of 10 connections | 0 failures; p50 38 ms, p95 67 ms, max 466 ms | 8 December |

Two slow queries were found and fixed while measuring: one query for each tournament in the tournament list, and a
team page whose cost grew with the square of the team's games.

## 4. Rules under failure

| What | Result |
| --- | --- |
| Backend tests | 1,227 test methods in 174 classes; 51 classes run on PostgreSQL |
| Races and worker recovery | Run six times in CI; a test that passes only sometimes fails the build |
| Alert rules | Each of the 13 fires on its simulated failure and is quiet before it |
| CI on 8 December 2026 | Green on `main` and on `development` |

## What these results do not show

- **Not the hosted demo.** Every number was measured on a local machine. No result of a check on the hosted
  database is recorded in the repository, and hosted latency was not measured.
- **Not real traffic.** The load test uses generated data and one backend instance.
- **Not usability.** No user took part.
- **Not that positions are right.** The recompute proves that the code follows the position rule, not that the
  rule matches what the teams intended.
- **Not the outside services.** No test calls the real OpenDota, Resend or Discord.

## Where to look

| What | Where |
| --- | --- |
| Every recompute run, the edge cases, the latency tables, how to run it again | [analytics-validation-results.md](analytics-validation-results.md) |
| Statement budgets, the load test, the two fixed queries | [query-budget.md](../reference/query-budget.md) |
| Win probability: method and validation | [analytics-win-probability.md](../reference/analytics-win-probability.md) |
| Draft model: every number and what was tried | [How the draft model was trained](../features/draft-model-training.md) |
| Each rule and the test that holds it | [backend-reliability-tests.md](backend-reliability-tests.md), [Testing strategy](testing-strategy.md) |
| Scripts and their reports | `tools/replay/`, `tools/replay/reports/` |

Related: [Requirements and their proof](requirements.md), [Known limits](limits.md).

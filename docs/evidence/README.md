# Evidence and records

How you can check what the other pages claim, and how the project got here.

Back to the [documentation map](../../README.md).

## For the committee

| Question | Page |
| --- | --- |
| What must the system do, and what proves each point? | [Requirements and their proof](requirements.md) (draft) |
| Does the project meet the course's submission requirements? | [Submission requirements](submission-requirements.md) |
| What was measured, and what were the results? | [Evaluation results](evaluation-results.md) |
| What does each kind of test prove, and what is not tested? | [Testing strategy](testing-strategy.md) |
| What does the system not do? | [Known limits](limits.md) |

## Evidence

Dated measurements and reviews. Each describes the commit that it names and is not updated afterwards.

| Question | Page | Date |
| --- | --- | --- |
| Are the statistics correct? | [analytics-validation-results.md](analytics-validation-results.md) | 6 Dec 2026 |
| Is the win probability model sound? | [Win probability model](../features/win-probability-model.md), then [analytics-win-probability.md](../reference/analytics-win-probability.md) | 6 Dec 2026 |
| How good is the draft model? | [Draft model](../features/draft-model.md), then [how it was trained](../features/draft-model-training.md) | 9 Dec 2026 |
| Are the endpoints fast enough? | [query-budget.md](../reference/query-budget.md) | 8 Dec 2026 |
| Which test holds which security, concurrency and recovery rule? | [backend-reliability-tests.md](backend-reliability-tests.md) | 8 Dec 2026 |
| Does the season fit the hosted database? | [hosted-demo.md](../how-to/hosted-demo.md), sections 1 and 2 | 6 Dec 2026 |
| What did a full review of the project find? | [FINAL_PROJECT_AUDIT_2026-12-07_65dd464.md](FINAL_PROJECT_AUDIT_2026-12-07_65dd464.md) (in Slovenian) | 7 Dec 2026 |
| Does the local setup work from a fresh clone? | [Run DotaOps locally](../tutorials/run-locally.md), last section | 9 Dec 2026 |

What CI checks on every pull request is in
[.github/workflows/README.md](../../.github/workflows/README.md).

## Records

Plans and history. They show what was intended at the time, not the current state.

| Page | What it is |
| --- | --- |
| [open-issues-plan.md](../plans/open-issues-plan.md) | The plan for the open issues, made on 7 December 2026 |
| [analytics-data-plan.md](../plans/analytics-data-plan.md) | The plan of the analytics data work, with its numbered decisions |
| [public-analytics-plan.md](../plans/public-analytics-plan.md) | The plan of the public statistics, with its numbered decisions |
| [archive/](../archive/README.md) | Earlier overviews, reviews, course reports and diagrams |

The decisions of the two plans that shape the system are summarized as [decision records](../decisions/README.md).

## Not written yet

- A statement of who contributed what. It needs the author's facts and the faculty's rules.

# 12. The evaluation is technical; there is no user study

> **Status:** accepted · **Decided:** 4 December 2026 · **Recorded:** 9 December 2026

## Context

A thesis must show that what it built works. For an analytics application there are two kinds of evidence: people
using it, or measurements of its correctness and speed.

## Decision

The evaluation is technical. It has three parts:

1. **Correctness.** Every statistic is recomputed independently from the raw data and compared with what the
   application serves.
2. **Root causes.** Every mismatch is explained.
3. **Speed.** Endpoint latency is measured on the full replayed season.

No participants are recruited.

## Alternatives

| Option | Why not |
| --- | --- |
| A user study | It needs participants, consent forms and time, and would measure the interface more than the analytics |
| Running a real league | The most authentic test, but slow, and it would produce few games |

## Consequences

- The thesis can state how correct and how fast the analytics are, with numbers that anyone can reproduce.
- It cannot state how usable the application is. That claim would need a study.
- The validation scripts and their reports are part of the repository.

## Evidence

| What | Where |
| --- | --- |
| The decision | [analytics-data-plan.md](../plans/analytics-data-plan.md), decisions 18 and 19 |
| Results | [analytics-validation-results.md](../evidence/analytics-validation-results.md) |
| Speed | [query-budget.md](../reference/query-budget.md) |
| Scripts | `tools/replay/` |

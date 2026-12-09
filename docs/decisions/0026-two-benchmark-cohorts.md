# 26. Benchmarks use two cohorts that are never mixed

> **Status:** accepted · **Decided:** 4 December 2026 · **Recorded:** 9 December 2026

## Context

A benchmark answers "is this number normal or unusual?" by ranking a value inside a group of comparable players.
DotaOps holds two kinds of games: a player's own imported games, and the games of tournaments. No single group is
comparable to both.

## Decision

| View | The value is ranked among | Source |
| --- | --- | --- |
| Personal | All players on the same hero, as OpenDota computed it when the game was imported | `match_players.benchmarks` |
| Team | DotaOps players at the same inferred position, in the same tournament and time range | Live SQL |

- A personal value is never ranked in the DotaOps cohort, and a tournament value never in OpenDota's.
- A percentile needs at least 5 games of the player and 8 players in the cohort. Below that, none is shown.
- Every answer names its cohort. A small cohort also hides its median, so it never shows one other player's value.

## Alternatives

| Option | Why not |
| --- | --- |
| OpenDota's cohort for everything | It ranks a hero among all its players; it says nothing about a position in one tournament |
| The DotaOps cohort for everything | A player's own games are not tournament games, so no DotaOps group is comparable to them |
| A percentile without a named cohort | The reader cannot know against whom the number was measured |

## Consequences

- The same player can have two different percentiles for one metric, one in each view. Both are correct for their
  cohort.
- The team cohort rests on inferred positions; see [decision 25](0025-inferred-positions.md).
- The personal percentile is a stored number from the day of the import. It does not change when OpenDota's
  distribution changes.

## Evidence

| What | Where |
| --- | --- |
| Method and contract | [analytics-benchmarks.md](../reference/analytics-benchmarks.md) |
| Code | `analytics/service/BenchmarkService.java`, `analytics/repository/BenchmarkRepository.java` |
| Tests | `BenchmarkServiceTest`, `BenchmarkIntegrationTest` |
| The plan that introduced it | [analytics-data-plan.md](../plans/analytics-data-plan.md), decision 15; the issue "26. Dodaj Analytics Benchmarks in Percentiles" |

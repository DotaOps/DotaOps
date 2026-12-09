# 2. Analytics read live SQL; nothing is cached

> **Status:** accepted · **Measured:** 8 December 2026 · **Recorded:** 9 December 2026

## Context

The statistics pages aggregate many player rows. The usual answer to slow aggregation is a cache, a read model or a
materialized view. Each of those adds a second copy of the data that can be out of date.

## Decision

Every analytics endpoint runs SQL over the normalized tables when it is called. No cache, read model or
materialized view is added until a measurement shows that one is needed.

A test holds the line: each endpoint has a budget of SQL statements, and the number must not grow with the data.

## Alternatives

| Option | Why not |
| --- | --- |
| Materialized views, refreshed after each import | A page could show numbers that do not match the games just imported |
| A cache in the application | It needs invalidation on every import, result correction and visibility change |
| Precomputed tables | A second write path that must agree with the first |

## Consequences

- A page always shows what is stored. There is no freshness to explain.
- The cost is paid on every request. The measurement was 42 ms of database time for the slowest endpoint on the
  largest test data.
- The materialized views of the first schema still exist, and an admin can refresh them. No endpoint reads them.
- If the data grows far beyond one season, this decision must be measured again.

## Evidence

| What | Where |
| --- | --- |
| Measurements and the budget rule | [query-budget.md](../reference/query-budget.md) |
| Test | `QueryBudgetIntegrationTest`, `backend/src/test/resources/query-budget.json` |
| Code | `analytics/repository/` |

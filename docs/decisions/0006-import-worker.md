# 6. Imports run only in a background worker

> **Status:** accepted · **In force since:** migration V37 · **Recorded:** 9 December 2026

## Context

Game data comes from OpenDota. OpenDota limits the request rate, is sometimes slow or down, and has only basic
data for a new game until it has parsed the replay. A request that waited for it would be slow and would fail
whenever OpenDota fails.

## Decision

A request only writes a row to `match_imports`. One background worker does everything else.

- The worker claims a row with `FOR UPDATE SKIP LOCKED`, a lease and a claim token.
- Every later write names the token, so a worker that lost its lease cannot overwrite the one that took over.
- There is exactly one processing path. Linking a game and "Import my recent matches" only queue.

## Alternatives

| Option | Why not |
| --- | --- |
| Call OpenDota inside the request | The user waits; a timeout loses the work; the rate limit is shared by all users |
| A thread started by the request | The work is lost when the backend restarts, and two instances can import the same game |
| A message broker | One more service to host and monitor, for a queue that a table can hold |

## Consequences

- The state of every import survives a restart, because it is a row.
- Rate limiting, validation and the rules for sides exist once.
- Several backend instances can run the worker safely.
- An import is not immediate. A client polls for the result, and a new game can wait about 10 minutes for
  OpenDota to parse it.

## Evidence

| What | Where |
| --- | --- |
| Description | [Match import](../features/match-import.md), [Failures and retries](../features/match-import-failures.md) |
| Code | `opendota/repository/MatchImportRepository.java` (`claimNext`), `opendota/service/MatchImportProcessor.java` |
| Tests | `MatchImportRepositoryIntegrationTest`, `WorkerRecoveryIntegrationTest` |
| The plan that introduced it | [analytics-data-plan.md](../plans/analytics-data-plan.md), decisions 5 and 9 |

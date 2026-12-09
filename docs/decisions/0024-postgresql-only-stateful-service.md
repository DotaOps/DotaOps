# 24. PostgreSQL is the only service that keeps state

> **Status:** accepted · **In force since:** migrations V27, V37 and V49 · **Recorded:** 9 December 2026

## Context

Several parts of the backend need state that outlives a request and is shared by every backend instance: two work
queues, request counters for rate limits, and the list of signed-out Steam sessions. The usual tools for these are
a message broker and an in-memory store such as Redis. The demo runs on free hosting plans.

## Decision

All of it lives in PostgreSQL, and the jobs run inside the backend process.

| Need | Where it lives |
| --- | --- |
| Import queue | `match_imports`, claimed with `FOR UPDATE SKIP LOCKED` and a lease |
| Notification queue | `notification_outbox`, claimed the same way |
| Rate-limit counters | `private.rate_limit_counters` |
| Signed-out Steam sessions | `private.steam_session_revocations` |
| One action at a time on a tournament | A lock on the tournament's row |

## Alternatives

| Option | Why not |
| --- | --- |
| Counters and sessions in the backend's memory | They reset on a restart and are not shared between instances |
| Redis for counters and sessions | One more service to host, secure and monitor, for a few small tables |
| A message broker for the queues | See decisions [6](0006-import-worker.md) and [7](0007-notification-outbox.md) |

## Consequences

- One service to back up, monitor and restore. A queue row and the change that caused it commit together.
- Every request to the public API costs one write for its counter.
- When the database is down, everything is down: readiness answers `503`, and no queue or limit works.
- The queues are polled. A job starts up to 5 or 10 seconds after its row is written.

## Evidence

| What | Where |
| --- | --- |
| Description | [Background jobs](../architecture/background-jobs.md), [API conventions](../architecture/api-conventions.md) |
| Code | `common/security/PostgresRateLimitCounterStore.java`, `opendota/repository/MatchImportRepository.java` |
| Migration | V49: its first line says that the counters are shared by every backend instance |
| Tests | `PublicApiRateLimitTest`, `SteamSessionSecurityIntegrationTest`, `WorkerRecoveryIntegrationTest` |
| The issue | "08. Utrdi Steam session, logout, CSRF in rate limiting" |

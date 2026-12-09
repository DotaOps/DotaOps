# 15. The audit log is written by a database trigger

> **Status:** accepted · **In force since:** migration V53 · **Recorded:** 9 December 2026

## Context

For a tournament, "who changed this result, and when?" must have a reliable answer. The answer must cover every
write path: requests, background jobs and the replay loader.

## Decision

- A **row trigger** writes one `audit_log` row for every insert, update and delete on the audited tables, in the
  same transaction as the change.
- The backend tells the database **who is acting** at the start of every transaction
  (`AuditingTransactionManager`).
- Background jobs name themselves with `AuditContext.runAsSystem("<job>", ...)`.
- The log is **append-only** for every database role.

## Alternatives

| Option | Why not |
| --- | --- |
| Write audit rows from service code | A write path that forgets the call leaves no trace |
| A trigger without the application's actor | The log would only name the database role, which is the same for every user |
| Log lines instead of a table | They are not transactional and cannot be queried next to the data |

## Consequences

- No write to an audited table can skip the log.
- A rolled-back change leaves no audit row.
- Every write must run inside a Spring transaction, or the row has no actor.
- A new sensitive column must be added to the redaction list by hand.
- The table grows with every change. Trimming it is a deliberate maintenance step, not a normal write.

## Evidence

| What | Where |
| --- | --- |
| Description | [audit-log.md](../reference/audit-log.md), [Admin tools](../features/admin-tools.md) |
| Code | `common/audit/AuditingTransactionManager.java`, `AuditContext.java` |
| Tests | `AuditIntegrationTest` |

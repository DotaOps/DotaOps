# 30. Rules are tested on a real PostgreSQL

> **Status:** accepted · **Recorded:** 9 December 2026

## Context

Many rules of DotaOps live in the database or depend on it: the migrations, the access rights of the browser
roles, unique indexes, the audit trigger, row locks and the queue claim with `FOR UPDATE SKIP LOCKED`. The unit
tests' in-memory database does not run the migrations, and a mocked repository cannot show a race.

## Decision

- **Unit tests** cover the logic of one class and run on H2 in memory.
- **Every rule that needs the database** is an integration test on PostgreSQL 16. CI starts an empty database,
  adds the Supabase roles, and lets Flyway migrate it.
- **A red or missing test blocks the merge.** The backend job is a required check on `main`.
- **The suite guards itself.** One test fails when a test sleeps, is disabled, or would not run in the
  integration step. A script fails the build when a test was skipped.
- **No test waits for time.** A lease ends by moving its timestamp into the past, and a race starts on a latch.

## Alternatives

| Option | Why not |
| --- | --- |
| H2 for everything | The migrations are written for PostgreSQL, so the unit tests run with Flyway off; roles, policies and triggers would go untested |
| Mocked repositories only | A mock answers what the test told it; it cannot prove a lock, an index or a policy |
| Tests against a shared hosted project | Runs would disturb each other and would need credentials in CI |

## Consequences

- A migration that does not apply, or that was edited after release, fails the build.
- The integration tests need a database. Without `SUPABASE_DB_URL` they are skipped locally, so a developer can
  see green without having run them. CI cannot.
- The integration tests write to the database they are given. It must never be a hosted one.
- The race tests run five more rounds in CI, which makes the job slower.

## Evidence

| What | Where |
| --- | --- |
| Description | [Testing strategy](../evidence/testing-strategy.md), [backend-reliability-tests.md](../evidence/backend-reliability-tests.md) |
| Guards | `TestSuiteHygieneTest`, `.github/scripts/check_integration_reports.py`, `MigrationIntegrationTest` |
| Workflow | `.github/workflows/backend-ci.yml` |
| How to run them | [backend/README.md](../../backend/README.md) |
| The issue | "44. Razširi backend security, concurrency in recovery teste" |

# 5. The backend owns the schema: Flyway and plain SQL

> **Status:** accepted · **In force since:** migration V1 · **Recorded:** 9 December 2026

## Context

The database is PostgreSQL inside Supabase. The schema could be managed by the Supabase CLI or by the backend, and
the backend could reach the data through an object-relational mapper or through SQL.

The schema uses many PostgreSQL features: enums, partial unique indexes, row level security, triggers, array and
JSON columns.

## Decision

- **Schema:** forward-only Flyway migrations in the backend repository, applied when the backend starts. An
  applied migration is never edited.
- **Access:** plain SQL through Spring's `JdbcTemplate`. Rows map to Java records. There are no JPA entities.

## Alternatives

| Option | Why not |
| --- | --- |
| Supabase CLI migrations | The schema would be versioned apart from the code that depends on it |
| JPA entities and repositories | Queue claims (`FOR UPDATE SKIP LOCKED`), aggregation queries and PostgreSQL enums need native SQL anyway |
| Editing migrations during development | A database that already ran the old version would silently differ |

## Consequences

- Every statement is visible and can be counted. The query budget test relies on this.
- A new column means writing SQL in several places by hand. Nothing generates it.
- The backend and the schema are deployed together: a new version migrates the database at startup.
- `spring-boot-starter-data-jpa` is still a dependency although nothing uses JPA. It can be removed.

## Evidence

| What | Where |
| --- | --- |
| Migrations | `backend/src/main/resources/db/migration/` |
| Tests | `MigrationIntegrationTest`, `QueryBudgetIntegrationTest` |
| Description | [Data model](../architecture/data-model.md), [Backend](../architecture/backend.md) |

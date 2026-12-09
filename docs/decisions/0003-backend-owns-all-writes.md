# 3. The backend owns all writes

> **Status:** accepted · **In force since:** migrations V35, V50 and V51 · **Recorded:** 9 December 2026

## Context

Supabase lets a browser read and write tables directly, guarded by row level security. The key that the frontend
uses for this is public by design. Business rules such as "only the captain registers the team" or "a bracket
cannot be regenerated after a result" are hard to express as row policies.

## Decision

Every change of business data goes through the Spring Boot API. The browser uses Supabase for two things only:
signing in, and uploading an image to a signed address.

The database enforces this. The browser roles (`anon`, `authenticated`) can read a few public columns and can
write nothing.

## Alternatives

| Option | Why not |
| --- | --- |
| The frontend writes through Supabase, guarded by row policies | Rules would live in two languages and two places; multi-step actions have no transaction |
| Mixed: simple writes direct, complex ones through the API | Every table needs a decision, and every mistake is a security hole |

## Consequences

- There is one place for each rule: a service method.
- Row level security is a second line of defense, not the first. It protects against someone who calls Supabase
  directly with the public key.
- Every page needs the backend. If the backend is down, only sign-in still works.
- The backend connects with a powerful database role, so its own checks must be complete.

## Evidence

| What | Where |
| --- | --- |
| Rule | [Authorization](../architecture/authorization.md), [security-and-role-model.md](../reference/security-and-role-model.md) §7, §8 and §19 |
| Migrations | V35 (no direct business writes), V50 (least privilege), V51 (column grants) |
| Tests | `DatabasePolicyIntegrationTest`, `SecurityMatrixDatabaseIntegrationTest` |

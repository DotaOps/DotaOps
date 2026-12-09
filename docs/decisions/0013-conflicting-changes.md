# 13. Conflicting changes: a row lock, plus an optional version check

> **Status:** accepted · **Recorded:** 9 December 2026

## Context

Two organizers can act on the same tournament at the same moment: both approve the last free place, or one
corrects a result while the other finishes the match. There are two different problems here.

- **At the same instant:** two requests read the same state and both write.
- **From an old page:** a request arrives seconds or minutes later, based on what the page showed then.

## Decision

1. Every action on a tournament's matches or registrations first locks that **tournament's row**. Such actions
   run one at a time.
2. A request may say which version it saw: `expectedUpdatedAt` for a match, `expectedStatus` for a registration.
   If that no longer matches, the answer is `409 STALE_STATE` and nothing changes.
3. The database keeps the rules that must never break as unique indexes, in case a code path forgets the lock.

## Alternatives

| Option | Why not |
| --- | --- |
| The lock alone | The second request still overwrites the first; it just does so in order |
| A mandatory version on every request | Older clients and scripts would break |
| Locking each match or registration row | Actions that touch several rows could deadlock; one lock per tournament cannot |

## Consequences

- Actions on one tournament do not run in parallel. Tournaments are small, so this costs nothing noticeable.
- The organizer pages send the expected version with every action and reload on `STALE_STATE`.
- Sending the same decision twice is not a conflict. The record comes back unchanged.

## Evidence

| What | Where |
| --- | --- |
| The rules | [match-lifecycle.md](../reference/match-lifecycle.md) |
| Unique indexes | Migrations V46 (one active team per profile) and V48 (one match per bracket position) |
| Tests | `MatchActionConcurrencyIntegrationTest`, `RegistrationReviewConcurrencyIntegrationTest`, `BracketConcurrencyIntegrationTest` |

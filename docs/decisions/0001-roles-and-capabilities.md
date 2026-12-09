# 1. Global roles are few; captain and staff are capabilities

> **Status:** accepted · **In force since:** migrations V28 and V36 · **Recorded:** 9 December 2026

## Context

Users act in different ways: they play, lead a team, run a tournament, referee a match. One person often does
several of these, in different teams and tournaments.

## Decision

A profile has one global role: `player`, `organizer` or `admin`.

Everything else is a capability on one object:

- the captain of a team is `teams.captain_profile_id`;
- the staff of a tournament are rows of `tournament_staff` with the role `organizer`, `referee` or `analyst`.

## Alternatives

| Option | Why not |
| --- | --- |
| `captain` as a global role | A captain of one team would hold captain rights on every team |
| Several global roles per profile | Every check would have to combine roles; the object still decides in the end |
| Staff rights as global roles | A referee of one tournament would referee all of them |

## Consequences

- A permission check has two parts: the role on the route, and the capability in the service.
- The database enum still contains `captain`, but a constraint keeps it out of `profiles.role`.
- An organizer does not inherit the player role. One person who plays and organizes needs two accounts.

## Evidence

| What | Where |
| --- | --- |
| Rule | [Authorization](../architecture/authorization.md), [security-and-role-model.md](../reference/security-and-role-model.md) §2 and §3 |
| Code | `auth/domain/ProfileRole.java`, `tournament/domain/TournamentStaffRole.java` |
| Tests | `RoleCapabilityPolicyIntegrationTest`, `SecurityMatrixApiIntegrationTest` |

# 18. A registration keeps a snapshot of the roster

> **Status:** accepted · **In force since:** migration V2 · **Recorded:** 9 December 2026

## Context

A team changes: players join, leave and stand in. A tournament must still show who played in it. The replayed
professional season makes this concrete, because rosters change between its tournaments.

## Decision

When a captain registers a team, the backend copies the roster into `tournament_registration_members`: the
profile, the membership row, the role, and whether the player is a starter.

- Tournament pages, the public team and player pages and the roster rule of the import read the snapshot.
- `team_members` stays the current roster, with `joined_at` and `left_at` for its history.

## Alternatives

| Option | Why not |
| --- | --- |
| Read the current `team_members` | A transfer after the tournament would change who appears to have played in it |
| Work out the roster from `joined_at` and `left_at` | Every roster query needs a date, and a tournament has no single date |
| Keep the roster as JSON on the registration | No foreign keys, and the statistics could not join players to it |

## Consequences

- The roster of a past tournament is stable.
- A change of the team after registration does not reach the tournament by itself.
- Membership is stored in two places that mean different things: now, and at registration.
- A stand-in is recorded in the snapshot as a member who is not a starter.

## Evidence

| What | Where |
| --- | --- |
| Description | [Registration and check-in](../features/registration-and-check-in.md) |
| Code | `tournament/service/TournamentRegistrationService.java`, `tournament/repository/TournamentRegistrationRepository.java` |
| Readers | `analytics/repository/PublicDetailRepository.java`, `opendota/repository/LinkedGameRepository.java` |
| Tests | `TournamentRegistrationServiceTest`, `PublicPagesIntegrationTest`, `ReplayLoaderIntegrationTest` |
| The plan that relies on it | [analytics-data-plan.md](../plans/analytics-data-plan.md), decision 11 |

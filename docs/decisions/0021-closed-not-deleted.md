# 21. Teams and memberships are closed, not deleted

> **Status:** accepted · **In force since:** migration V31 · **Recorded:** 9 December 2026

## Context

Tournaments, matches and player statistics point to teams and to their members. A team that stops playing, or a
player who leaves, is still part of every tournament that was already played.

## Decision

- **Disbanding** a team sets `teams.disbanded_at`. The row stays.
- **Leaving** or being removed sets `is_active = false` and `left_at` on the membership. The row stays.
- A disbanded team has no public page of its own and is no longer listed. Its tournament history stays.
- A match is **cancelled** with a time and a reason. It is not removed from the schedule.

## Alternatives

| Option | Why not |
| --- | --- |
| Delete the team and let the database cascade | Past tournaments would lose a participant, with its matches and statistics |
| Delete the team and copy its name into the registrations | The copies cannot be joined, and two sources would name the same team |
| Forbid disbanding once a team has played | A captain could never close a team |

## Consequences

- Every list of teams or members must filter on `disbanded_at` or `is_active`. A partial index serves the list of
  active teams.
- The rule "one active team for each player" is a unique index over active memberships only; see
  [Conflicting changes](0013-conflicting-changes.md).
- One thing is deleted: a game that was linked to the wrong series is removed together with its player rows.

## Evidence

| What | Where |
| --- | --- |
| Description | [Teams](../features/teams.md), [Matches and results](../features/matches-and-results.md) |
| Code | `team/service/TeamService.java`, `team/service/TeamRosterService.java` |
| Migrations | V31 (the comment on `disbanded_at` gives the reason), V46 |
| Tests | `TeamRosterApiIntegrationTest` (`ownerCanSoftDisbandTeamWithoutDeletingTournamentHistory`), `PublicPagesIntegrationTest` (`disbandedTeamHasNoPageAndNoSlug`) |

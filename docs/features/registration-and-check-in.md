# Registration and check-in

How a team enters a tournament, and how the organizer decides who plays.

> Updated 19 December 2026.

## In short

- The captain registers the team. The organizer approves, rejects or waitlists it.
- A registration stores a **snapshot of the roster**. Later changes to the team do not change it.
- Check-in is optional. When it is on, every approved team must check in before the tournament starts.

## The flow

```mermaid
stateDiagram-v2
  [*] --> pending: captain registers
  pending --> approved: organizer approves
  pending --> rejected: organizer rejects
  pending --> waitlisted: organizer waitlists
  waitlisted --> approved
  waitlisted --> rejected
  rejected --> pending: captain reapplies once
  approved --> rejected
  approved --> waitlisted
```

Rejection is final for that attempt. A captain can submit once more after the first rejection. The second application replaces the roster snapshot and starts at `pending`. Waitlisting does not use another attempt.
Checking in is not a status: it sets `checked_in_at` on an approved registration.

## Who can do what

| Action | Who |
| --- | --- |
| Register a team | Its captain |
| See a team's registrations | Its active members |
| Approve, reject, waitlist, set a seed | The tournament's owner, its staff organizers, or an admin |
| Check in | The team's captain, or a tournament organizer |

## Rules

**To register:**

- The tournament is public and its registration window is open.
- The team has enough active roster members for the tournament's team size, and not too many.
- Each team gets at most two submissions per tournament. Only a rejected first application can be resubmitted.

**To review:**

- The number of approved teams never passes `maxTeams`.
- A seed number is positive, unique in the tournament, and allowed only when approving.
- A registration that has checked in can no longer be reviewed.
- Reviews stop when the tournament is live.

**To check in:**

- Check-in is enabled, its window is open, and the registration is approved.

## What else happens

| Event | Notification to |
| --- | --- |
| A team registers | The tournament's organizer |
| A registration is approved or rejected | The team's captain |

Each application creates a new organizer inbox item. A decision marks that item read even when made outside the inbox.

A review can carry `expectedStatus` and `expectedAttempt`. If someone else decided in the meantime, the answer is `409 STALE_STATE`.
See [match-lifecycle.md](../reference/match-lifecycle.md).

## Data

| Table | Holds |
| --- | --- |
| `tournament_registrations` | Team, attempt, status, seed, reviewer, check-in time |
| `tournament_registration_members` | The roster snapshot, with who is a starter |

## Where to look

| What | Where |
| --- | --- |
| Code | `tournament/service/TournamentRegistrationService.java` |
| Endpoints | `POST /api/tournaments/{id}/registrations`, `.../registrations/{id}/check-in`, `/api/organizer/tournaments/{id}/registrations/...` |
| Tests | `TournamentRegistrationServiceTest`, `RegistrationReviewConcurrencyIntegrationTest`, `TournamentDatabaseFlowIntegrationTest` |

Previous: [Tournaments](tournaments.md). Next: [Groups and brackets](groups-and-brackets.md).

Why it is built this way: [a registration keeps a snapshot of the roster](../decisions/0018-roster-snapshot.md).

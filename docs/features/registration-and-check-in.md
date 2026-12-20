# Registration and check-in

How a team enters a tournament, and how the organizer decides who plays.

> Updated 19 December 2026.

## In short

- The captain registers the team. The organizer approves, rejects or waitlists it.
- A registration keeps a **snapshot of the roster**. Captains can correct the positions of those players until the organizer starts the tournament. Changing team membership does not replace the registered players.
- Check-in is optional. When enabled, the organizer must confirm attendance for every approved team before starting the tournament.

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
Confirming attendance sets `checked_in_at` and keeps the registration approved.

## Who can do what

| Action | Who |
| --- | --- |
| Register a team | Its captain |
| See a team's registrations | Its active members |
| Approve, reject, waitlist, set a seed | The tournament's owner, its staff organizers, or an admin |
| Confirm attendance | The tournament's owner, its staff organizers, or an admin |

## Rules

**To register:**

- The tournament is public and its registration window is open.
- Only approved teams occupy slots. A tournament with 17 applications and two approvals shows **2/16** when it has 16 slots.
- Once the last slot is filled, new applications and resubmissions stop. Existing applications stay in their current queues. If a slot becomes available before registration closes, captains can apply again within their attempt limit.
- The roster size must match the tournament. Give every player a different position, including players added without an account. For 5v5 use Carry, Mid, Offlane, Soft support and Hard support. Roamer also counts as position 4. In 1v1 and 3v3 any distinct subset works.
- A warning links the captain to the roster if positions need changing. The server checks positions at registration and again at start. An invalid lineup costs no registration attempt.
- Each team gets at most two submissions per tournament. Only a rejected first application can be resubmitted.

**To review:**

- The organizer can approve up to `maxTeams` teams and cannot lower the capacity below the approved count.
- A seed number is positive, unique in the tournament, and allowed only when approving.
- A registration that has checked in can no longer be reviewed.
- Reviews stop when the tournament is live.

**Confirming attendance**

- Open **Registrations** during the check-in window. Under **Accepted**, select **Confirm attendance** for each team once you have verified it is present.
- Captains and players can see the confirmation time in their registration. They cannot confirm their own attendance.
- After check-in closes, review unconfirmed teams and reject no-shows before starting. The minimum team count still applies.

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

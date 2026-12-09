# Dashboard

The start page of a signed-in user: `/dashboard`.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- One request, `GET /api/me/dashboard`, returns what the page needs.
- The content depends on the user's role and on whether they are a team captain.
- It only reads. Actions happen on the pages that own them.

## What the response holds

| Field | Filled for | Holds |
| --- | --- | --- |
| `role` | Everyone | The global role |
| `capabilities` | Everyone | Flags for the interface, for example `canCreateTeam`, `canManageRoster`, `canManageTournament` |
| `player` | A player | The current team, the number of pending invitations and of the team's registrations |
| `organizer` | An organizer | Counts: tournaments, pending registrations, active tournaments, processed games, imports |
| `admin` | An admin | Counts: profiles, tournaments, pending registrations, imports |

Only the caller's block is filled; the other two are `null`.

## Views

The page has a view for a player, a team captain, an organizer and an admin. The captain view is the player view
with the team actions that `capabilities` allows.

`capabilities` is a hint for the interface. The backend still checks every action on its own.

## Where to look

| What | Where |
| --- | --- |
| Code | `dashboard/service/DashboardService.java`, `dashboard/web/DashboardController.java` |
| Frontend | `frontend/src/components/dashboard/` |
| Tests | `DashboardServiceTest`, `DashboardAnalyticsRepositoryIntegrationTest` |

Related: [Authorization](../architecture/authorization.md).

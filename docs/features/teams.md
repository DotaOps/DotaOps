# Teams

How players form a team and manage its roster.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- A player creates a team and becomes its captain.
- Players join through an **invitation** from the captain or a **join request** of their own.
- A profile is an active member of at most one team.

## Who can do what

| Action | Who |
| --- | --- |
| Read a team and its public roster | Anyone |
| Create a team | A player |
| Edit the team, invite, remove members, add manual players | The captain, or an admin |
| Accept or decline an invitation | The invited player |
| Ask to join a team | A player |
| Accept or decline a join request | The captain |
| Leave the team | A member; the captain must hand over or disband first |
| Transfer ownership, disband | The captain |

## How members join

```mermaid
flowchart LR
  inv["Captain invites a player"] --> pend1["Invitation: pending"]
  pend1 -->|"player accepts"| member["Active member"]
  req["Player asks to join"] --> pend2["Join request: pending"]
  pend2 -->|"captain accepts"| member
```

An invitation or a request can also be declined or cancelled. An invitation can expire.

## Rules

- A team name has 2 to 80 characters and is unique. The slug is lowercase letters, digits and single hyphens.
- Only a pending invitation or request can be answered.
- A team cannot hold more people than its roster limit. Manual players count toward it.
- Leaving or being removed sets `is_active = false` and `left_at`. The row stays, so history is kept.
- A team is disbanded, not deleted.
- A **manual player** is a roster entry without an account, for a teammate who has not registered.
- Member roles describe the position in the game: `carry`, `mid`, `offlane`, `support`, `roamer`, `coach`,
  `substitute`. They give no permissions.

## Data

| Table | Holds |
| --- | --- |
| `teams` | Name, tag, slug, captain, logo, banner |
| `team_members` | Who is or was in the team, with role and dates |
| `team_invitations` | Invitations with status and expiry |
| `team_join_requests` | Join requests with status |
| `team_manual_players` | Roster entries without an account |

## Where to look

| What | Where |
| --- | --- |
| Code | `team/service/TeamService.java`, `TeamRosterService.java`, `TeamJoinRequestService.java` |
| Endpoints | `/api/teams/...`, `/api/me/team`, `/api/team-invitations/...`, `/api/team-join-requests/...` |
| Page | `/ekipe` |
| Tests | `TeamServiceTest`, `TeamRosterServiceTest`, `TeamJoinRequestServiceTest`, `TeamRosterApiIntegrationTest`, `OneActiveTeamIntegrationTest`, Cypress `team-management.cy.ts` |

Related: [backend-my-team-api.md](../archive/backend-my-team-api.md) (in Slovenian) for the contract of `/api/me/team`,
[Registration and check-in](registration-and-check-in.md).

Why it is built this way: [teams and memberships are closed, not deleted](../decisions/0021-closed-not-deleted.md).

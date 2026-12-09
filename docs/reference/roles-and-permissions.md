# Roles and permissions

Who may do what, in one table for each area. For how the checks work, see
[Authorization](../architecture/authorization.md).

> **Status:** current · **Verified:** 9 December 2026 against `SecurityConfig` and the feature pages at `36b959c`

## In short

- A profile has one **global role**: `player`, `organizer` or `admin`. A guest has none.
- Most rights come from a **capability** on one object: captain of a team, or owner or staff of a tournament.
- The roles do not include each other. An organizer is not a player, and an admin cannot create a team.

## How to read the tables

| Mark | Meaning |
| --- | --- |
| Yes | Every account with that role |
| No | Refused: `401` for a guest, `403` for a signed-in user |
| A word, such as "captain" | Only with that capability on the object in question |

A signed-in user without a profile has the role `visitor` and can only create their profile.

## Profiles and teams

| Action | Guest | Player | Organizer | Admin |
| --- | --- | --- | --- | --- |
| Read a public profile, a team and its roster | Yes | Yes | Yes | Yes |
| Edit a profile; link Steam or Discord; upload an avatar | No | Own | Own | Own |
| Turn on the organizer role | No | Own | – | – |
| Create a team; ask to join one; answer an invitation | No | Yes | No | No |
| Edit a team, invite and remove members, upload its images | No | Captain | No | Yes |
| Transfer ownership, disband, leave | No | Captain or member | No | No |
| Read a team's invitations and join requests | No | Captain | No | Yes |
| Read a team's tournament registrations | No | Member | No | Yes |

## Tournaments

| Action | Guest | Player | Organizer | Admin |
| --- | --- | --- | --- | --- |
| Read a public tournament, its bracket, matches and standings | Yes | Yes | Yes | Yes |
| Create a tournament | No | No | Yes | Yes |
| Edit, publish, change status, manage staff | No | No | Owner or staff organizer | Yes |
| Register a team; check in | No | Captain | – | – |
| Approve, reject, waitlist, seed; check a team in | No | No | Owner or staff organizer | Yes |
| Create groups, generate fixtures and the bracket | No | No | Owner or staff organizer | Yes |
| Schedule, start, finish and cancel a match; enter a result | No | No | Owner, staff organizer or referee | Yes |
| Read the organizer view of a tournament | No | No | Owner or any staff | Yes |

## Game data and statistics

| Action | Guest | Player | Organizer | Admin |
| --- | --- | --- | --- | --- |
| Read public statistics, game pages and the draft simulation | Yes | Yes | Yes | Yes |
| Link a game to a series; set its sides | No | No | Owner, staff organizer or referee | Yes |
| Import a game that belongs to no series | No | No | No | Yes |
| "Import my recent matches" | No | With linked Steam | No | No |
| Retry a failed import | No | No | The tournament's manager | Yes |
| Read personal analytics | No | Own | No | No |
| Read a team's analytics, benchmarks and insights | No | Member | No | In one tournament |
| Compare teams or players | No | Yes | No | Yes |
| Read system-wide analytics | No | No | No | Yes |

## Notifications and admin tools

| Action | Guest | Player | Organizer | Admin |
| --- | --- | --- | --- | --- |
| Read and mark notifications | No | Own | Own | Own |
| Read the audit log | No | No | No | Yes |
| Sync the hero catalog; send a test notification; run the notification worker | No | No | No | Yes |

## Rules behind the tables

- **Three checks.** The route rule, then the object check in the service, then the database's own grants.
- **`404` instead of `403`** for an import, a notification or a hidden game that the caller may not read.
- **Staff roles.** `organizer` manages the tournament like its owner, `referee` manages matches and linked games,
  `analyst` reads the organizer view and its analytics.
- **The interface hides what is not allowed.** That is a convenience; the backend decides.

## Where to look

| What | Where |
| --- | --- |
| Route rules | `config/SecurityConfig.java` |
| Object checks | The service of each area, such as `TeamService` and `TournamentRegistrationService` |
| Tests of the whole matrix | `SecurityMatrixApiIntegrationTest`, `SecurityMatrixDatabaseIntegrationTest`, `RoleCapabilityPolicyIntegrationTest` |
| What the frontend shows to whom | [Frontend routes](frontend-routes.md) |
| The older, longer matrix, field by field | [security-and-role-model.md](../security-and-role-model.md), section 9 (in Slovenian) |

Why it is built this way: [roles and capabilities](../decisions/0001-roles-and-capabilities.md).

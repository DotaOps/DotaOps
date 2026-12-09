# Authorization

Who may do what, and where that is decided.

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- A profile has one **global role**: `player`, `organizer` or `admin`.
- Being a team captain or tournament staff is not a role. It is a **capability on one team or one tournament**.
- A request passes three checks: the route, the object, and the database.

## Global roles

| Role | Meaning | How a profile gets it |
| --- | --- | --- |
| `visitor` | Signed in, but has no profile yet | Automatically, until the profile is created |
| `player` | Plays, joins teams, reads their own analytics | Default for a new profile |
| `organizer` | Creates and runs tournaments | A player turns it on for their own profile |
| `admin` | Everything, plus the admin tools | Set in the database; it cannot be chosen |

## Capabilities

| Capability | Stored in | Allows |
| --- | --- | --- |
| Team captain | `teams.captain_profile_id` | Manage the team and its roster; register it for a tournament |
| Tournament owner | `tournaments.organizer_profile_id` | Manage everything in the tournament, including its staff |
| Staff: `organizer` | `tournament_staff` | Manage the tournament, like its owner |
| Staff: `referee` | `tournament_staff` | Manage matches and linked games |
| Staff: `analyst` | `tournament_staff` | Read the tournament's organizer view and its analytics |

## The three checks

| # | Check | Where | Example |
| --- | --- | --- | --- |
| 1 | May this role call this route? | `SecurityConfig` | `/api/organizer/**` needs `organizer` or `admin` |
| 2 | May this caller touch this object? | The service method | Only this tournament's owner, staff organizer or an admin may publish it |
| 3 | What may reach the database directly? | Grants and row level security | Browser roles can read a few public columns and write nothing |

Check 3 matters because the Supabase key in the frontend is public. Anyone can call Supabase's data API with it, so
the database must refuse on its own.

## Notable rules

- Analytics are for players and admins. An organizer account gets no personal or team analytics.
- Imports, notifications and hidden games answer `404`, not `403`, when the caller may not read them. An id then
  never confirms that the thing exists.
- Public endpoints show only public tournaments: `is_public`, and a status other than `draft` or `archived`.

## Where to look

| What | Where |
| --- | --- |
| Route rules | `config/SecurityConfig.java` |
| Object checks | `ensureCanManage` in the services, for example `TournamentService`, `MatchManagementService`, `TeamRosterService` |
| Database rules | Migrations V35, V36, V50, V51 and V57 |
| Tests | `SecurityConfigTest`, `SecurityMatrixApiIntegrationTest`, `SecurityMatrixDatabaseIntegrationTest`, `DatabasePolicyIntegrationTest` |
| Full model, with the matrix of every role and action | [security-and-role-model.md](../reference/security-and-role-model.md) (in Slovenian) |

Related: [Security overview](security.md), [Roles and permissions](../reference/roles-and-permissions.md). Decisions:
[Roles and capabilities](../decisions/0001-roles-and-capabilities.md),
[The backend owns all writes](../decisions/0003-backend-owns-all-writes.md).

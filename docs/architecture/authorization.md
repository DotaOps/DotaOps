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

## The trust boundary

Every caller has two doors to the data: the backend API, and Supabase's data API with the public key. The backend
reaches the database as the owner of the tables, so its own checks come first. The data API gets only what grants and
row policies allow.

```mermaid
flowchart LR
    browser["Browser<br/>a guest, or a signed-in<br/>PLAYER, ORGANIZER or ADMIN"]

    subgraph backend["Spring Boot backend"]
        rule["Check 1: route rule<br/>public, /api/me, /api/organizer,<br/>/api/admin by role"]
        object["Check 2: object check<br/>captain, tournament manager, owner"]
    end

    dataapi["Supabase data API, SELECT only<br/>anon: public columns<br/>authenticated: also own rows,<br/>admins the audit log"]
    db[("PostgreSQL<br/>check 3: grants and row policies")]

    browser -->|"guest: public routes<br/>signed in: bearer token or Steam cookie"| rule
    rule --> object
    object -->|"as postgres, the table owner:<br/>row policies do not apply"| db
    browser -.->|"public key: anon for a guest,<br/>authenticated with a token"| dataapi
    dataapi -.->|"no INSERT, UPDATE or DELETE"| db
```

- **Through the backend**, what each role may do is in [Roles and permissions](../reference/roles-and-permissions.md).
  Captain and tournament manager are not roles; check 2 tests them on the object.
- **Through the data API**, what a guest's key reads, table by table, is in the
  [database reference](../reference/database.md#what-the-browsers-key-can-read). A signed-in user also reads their
  own notifications, invitations and external accounts, and an admin the audit log.
- The `private` schema is closed to the data API, and every table in `public` has row level security.

Checked on 11 December 2026 against `SecurityConfig`, `SecurityMatrixApiIntegrationTest`,
`SecurityMatrixDatabaseIntegrationTest`, `DatabasePolicyIntegrationTest` and migrations V35, V36, V41, V50, V51 and
V57.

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

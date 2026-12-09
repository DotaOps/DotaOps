# Database

What exists in the database: schemas, tables by area, views and access. For the ideas behind it, read
[Data model](../architecture/data-model.md) first.

> **Status:** current · **Verified:** 9 December 2026 against a local database at migration V55 and the text of V56

## In short

- One PostgreSQL database with 34 tables: 31 in `public` and 3 in `private`.
- The backend is the only writer. The browser's key has no write right on any table.
- 56 forward-only migrations define everything on these pages.

## Pages

| Area | Tables | Page |
| --- | --- | --- |
| Identity and teams | 7 | [Identity and teams](database-identity-and-teams.md) |
| Tournaments and matches | 10 | [Tournaments and matches](database-tournaments-and-matches.md) |
| Game data and catalogs | 12 | [Game data](database-game-data.md) |
| Notifications, audit, internal tables, views | 5 | [System tables and views](database-system.md) |
| Status and role types | 18 enum types | [Enum types](database-enums.md) |

## Counts

| Thing | Count |
| --- | --- |
| Tables | 34, plus Flyway's `flyway_schema_history` |
| Enum types | 18 |
| Views | 6, and 4 materialized views |
| Row policies | 82, on 31 tables |
| Tables with the audit trigger | 20 |
| Migrations | 56 (`V1` to `V56`) |

## Schemas

| Schema | Holds | Reachable through the Supabase data API |
| --- | --- | --- |
| `public` | Business tables, catalogs, views | Yes, within the grants below |
| `private` | Sign-in state, rate-limit counters, helper functions of the policies | No |
| `auth`, `storage` | Supabase's own tables: logins and uploaded files | Managed by Supabase |

## What the browser's key can read

Row level security is on for every table. On top of it, the two browser roles (`anon`, `authenticated`) have
`SELECT` only, and on many tables only on a list of columns (V50, V51).

| Access for a guest | Tables |
| --- | --- |
| Every column | The four catalogs, `match_game_draft`, `match_game_kills`, `match_game_objectives`, `match_game_teamfights`, `match_player_timelines`, `match_slots`, `team_members`, `tournament_group_teams`, `tournament_staff` |
| Listed columns only | `profiles`, `teams`, `team_manual_players`, `tournaments`, `tournament_groups`, `tournament_registrations`, `tournament_registration_members`, `matches`, `match_games`, `match_players`, `match_imports` |
| Nothing | `audit_log`, `notification_outbox`, `team_invitations`, `team_join_requests`, `profile_external_accounts`, `match_import_events`, `match_advancement_audit_logs`, the `private` schema, every view |

- A policy then limits the rows, for example to public tournaments.
- A signed-in user can read some tables of the last line as far as a policy allows, for example their own
  notifications.
- **Known mismatch:** the column list of `profiles` includes `steam_id` and `opendota_account_id`, and its policy
  allows every row. The API returns these two only to their owner; see
  [Security overview](../architecture/security.md).

## Where to look

| What | Where |
| --- | --- |
| Migrations | `backend/src/main/resources/db/migration/` |
| Grants and policies of the browser roles | `V35`, `V36`, `V40`, `V41`, `V50`, `V51` |
| Tests of grants and policies | `SecurityMatrixDatabaseIntegrationTest`, `DatabasePolicyIntegrationTest` |
| The meaning of every statistics column | [analytics-metric-dictionary.md](../analytics-metric-dictionary.md) |
| How to change the schema | [Data model](../architecture/data-model.md), section "Changing the schema" |

Why it is built this way: [Flyway and plain SQL](../decisions/0005-flyway-and-plain-sql.md),
[the backend owns all writes](../decisions/0003-backend-owns-all-writes.md).

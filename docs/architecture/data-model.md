# Data model

The tables of DotaOps, grouped by area, and how the main ones relate.

> **Status:** current · **Verified:** 9 December 2026 against migrations V1 to V56

## The spine

A tournament has series (`matches`). A series has games. A game has one row per player.

```mermaid
erDiagram
  profiles ||--o{ team_members : "is a member"
  teams ||--o{ team_members : "has"
  teams ||--o{ tournament_registrations : "registers"
  tournaments ||--o{ tournament_registrations : "receives"
  tournaments ||--o{ matches : "has series"
  matches ||--|{ match_slots : "has two"
  matches ||--o{ match_games : "has games"
  match_games ||--o{ match_players : "has player rows"
  match_imports ||--o| match_games : "fills"
  profiles ||--o{ match_players : "played, when known"
```

## Tables by area

| Area | Tables | Feature page |
| --- | --- | --- |
| Identity | `profiles`, `profile_external_accounts` | [Accounts and profiles](../features/accounts-and-profiles.md) |
| Teams | `teams`, `team_members`, `team_invitations`, `team_join_requests`, `team_manual_players` | [Teams](../features/teams.md) |
| Tournaments | `tournaments`, `tournament_staff` | [Tournaments](../features/tournaments.md) |
| Registration | `tournament_registrations`, `tournament_registration_members` | [Registration and check-in](../features/registration-and-check-in.md) |
| Groups and brackets | `tournament_groups`, `tournament_group_teams`, `match_slots`, `match_advancement_audit_logs` | [Groups and brackets](../features/groups-and-brackets.md) |
| Matches | `matches`, `match_games` | [Matches and results](../features/matches-and-results.md) |
| Imports | `match_imports`, `match_import_events` | [Match import](../features/match-import.md) |
| Game data | `match_players`, `match_game_draft`, `match_game_objectives`, `match_player_timelines`, `match_game_kills`, `match_game_teamfights` | [Stored game data](../features/match-import-data.md) |
| Catalogs | `heroes`, `items`, `abilities`, `patches` | [Hero catalog](../features/hero-catalog.md) |
| Notifications | `notification_outbox` | [Notifications](../features/notifications.md) |
| Audit | `audit_log` | [Admin tools](../features/admin-tools.md) |
| Internal (`private` schema) | `steam_login_states`, `steam_session_revocations`, `rate_limit_counters` | [Authentication](authentication.md) |

## Conventions

- **Two user ids.** `profiles.id` is the application's user. `auth.users.id` is the Supabase login. Business tables
  point to `profiles.id`.
- **Status columns are PostgreSQL enums** (`dotaops_tournament_status`, `dotaops_match_status`, ...). The Java enums
  mirror them.
- **History is kept.** A member who leaves gets `is_active = false`; a team is disbanded, not deleted; a
  registration keeps a snapshot of its roster.
- **Missing is `null`, never zero.** A game that OpenDota did not parse has `null` in the advanced columns.
- **The database refuses what must never happen**, for example two active teams for one profile (V46) or two
  matches in one bracket position (V48).

## Changing the schema

Migrations are forward-only SQL files in `backend/src/main/resources/db/migration/`. Flyway applies them when the
backend starts. An applied migration is never edited.

Related: [Database reference](../reference/database.md) for every table, its rules and a diagram for each area,
[Flyway and plain SQL](../decisions/0005-flyway-and-plain-sql.md),
[analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md) for the meaning of every statistics column.

# Database: system tables and views

Notifications, the audit log, the internal tables and the views. Part of the [database reference](database.md).

> **Status:** current · **Verified:** 9 December 2026 against a local database at migration V55 and the text of V56;
> the diagram on 11 December 2026 against a database with all migrations applied

## In short

- `notification_outbox` is a queue and the inbox at the same time. `audit_log` only grows.
- The `private` schema holds what the data API must never serve: sign-in state and rate-limit counters.
- The statistics are live SQL on the tables. The materialized views are older and are not read.

## Diagram

The tables that hold no game or tournament data, and the key columns that carry their rules. The last two live in
the `private` schema.

```mermaid
erDiagram
    profiles |o--o{ notification_outbox : "receives"
    profiles |o--o{ audit_log : "acts in"
    profiles ||--o{ steam_session_revocations : "signs out"

    notification_outbox {
        uuid id PK
        uuid recipient_profile_id FK
        enum channel "in_app, email or discord"
        enum status "queued to delivered, failed or cancelled"
        text event_key "unique with recipient and channel"
        uuid claim_token "the worker's claim"
        timestamptz lease_expires_at
        timestamptz read_at "in-app only"
    }
    audit_log {
        uuid id PK
        uuid actor_profile_id FK "empty for a background job"
        text actor_label "the job's name"
        text table_name
        uuid record_id
        enum action "insert, update or delete"
        jsonb previous_row "redacted"
        jsonb new_row "redacted"
    }
    steam_session_revocations {
        uuid session_id PK
        uuid profile_id FK
        timestamptz expires_at
    }
    rate_limit_counters {
        text counter_key PK
        timestamptz window_start PK
        int request_count
        timestamptz expires_at
    }
```

- Deleting a profile deletes its notifications and revocations. The key on `audit_log` would empty the actor, but
  the append-only trigger refuses that change, so a profile that acted cannot be deleted outside a maintenance
  transaction.
- `rate_limit_counters` has no link to a profile: its key is a client address or a user, as text.
- `private.steam_login_states` is left out; no backend code reads it now.

## Tables

| Table | One row is | Since |
| --- | --- | --- |
| `notification_outbox` | One notification for one recipient on one channel | V2 |
| `audit_log` | One insert, update or delete on an audited table | V2 |
| `private.steam_session_revocations` | One Steam session that was signed out, until it would expire | V49 |
| `private.rate_limit_counters` | One counter for a key and a time window | V49 |
| `private.steam_login_states` | One started Steam sign-in. Created in V3; no backend code reads it now | V3 |
| `flyway_schema_history` | One applied migration. Flyway's own table | – |

## Rules the database enforces

| Table | Rule |
| --- | --- |
| `notification_outbox` | One row for a recipient, a channel and an event key, so an event is not sent twice |
| `audit_log` | Nobody can change or delete a row, including admins |
| `audit_log` | A snapshot leaves out sensitive columns (`private.audit_snapshot`) |
| `private.rate_limit_counters` | One row for a key and a window start |

## Columns worth knowing

| Column | Meaning |
| --- | --- |
| `notification_outbox.channel` | `in_app`, `email` or `discord` |
| `notification_outbox.status` | `queued`, `processing`, `sent`, `delivered`, `failed` or `cancelled` |
| `notification_outbox.claim_token`, `lease_expires_at` | The worker's claim, as in the import queue |
| `notification_outbox.read_at` | Set when the recipient opens an in-app notification |
| `notification_outbox.correlation_id` | The request whose change queued the notification (V56) |
| `audit_log.actor_profile_id`, `actor_role`, `actor_origin`, `actor_label` | Who made the change: a user, or a named background job |
| `audit_log.previous_row`, `new_row` | The row before and after, redacted |
| `audit_log.correlation_id` | The request id, to find the same change in the logs |

## The audit trigger

It is on 20 tables: profiles, teams, their members and invitations, tournaments and everything in them, matches
with their slots and games, imports, player rows, heroes, and the notification outbox. The game-detail tables
(draft, kills, objectives, teamfights, timelines) and the catalogs have none.

## Views

| View | Kind | Read by |
| --- | --- | --- |
| `v_group_standings` | View | The public tournament pages (`PublicTournamentRepository`) |
| `public_match_import_status` | View | Nothing in the backend |
| `v_hero_metrics`, `v_player_metrics`, `v_team_metrics`, `v_tournament_metrics` | Views | Nothing in the backend |
| `mv_hero_metrics`, `mv_player_metrics`, `mv_team_metrics`, `mv_tournament_metrics` | Materialized views | Nothing in the backend |

- The metrics views date from V1 and V2. The analytics endpoints replaced them with live SQL.
- `POST /api/admin/analytics/refresh` still refreshes them, through `private.refresh_dotaops_analytics()`.
- The browser roles have no right on any view (V41).

## Where to look

| What | Where |
| --- | --- |
| Outbox and delivery | `notification/repository/`, [Notifications](../features/notifications.md) |
| The audit trigger, the actor and redaction | [audit-log.md](audit-log.md), `V53` |
| Sign-out and rate limits | [Authentication](../architecture/authentication.md), `V49` |
| Refresh of the old views | `AnalyticsRefreshService` |

Why it is built this way:
[PostgreSQL is the only service that keeps state](../decisions/0024-postgresql-only-stateful-service.md).

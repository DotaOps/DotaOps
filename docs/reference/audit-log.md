# Audit log

`public.audit_log` answers who changed what, on which object, and in which request (#155). A row trigger writes one row per insert, update or delete on the audited tables, in the same transaction as the change. A rolled-back change therefore leaves no row.

## What a row holds

| Column | Meaning |
| --- | --- |
| `actor_auth_user_id`, `actor_profile_id` | The signed-in user, or empty for background work. |
| `actor_role` | `player`, `organizer`, `admin` or `visitor` for a request; `system` for background work. |
| `actor_origin` | `api` for a request, `worker` for a background job, `replay` for the replay loader. Empty when nothing set the actor (a hand-run SQL statement or a migration). |
| `actor_label` | The background job: `match-import-worker`, `notification-outbox-worker`, `hero-catalog-bootstrap` or `replay-loader`. |
| `correlation_id` | The request id. A caller may send `X-Request-Id` (8 to 64 characters of letters, digits, `.`, `_`, `-`); otherwise the backend makes one. It is returned in the response header and kept in the log MDC as `correlationId`. |
| `table_name`, `record_id`, `action` | The changed row. |
| `previous_row`, `new_row` | Snapshots, redacted as below. |

## How the actor is set

`AuditingTransactionManager` is the backend's transaction manager. At the start of every database transaction it sets the actor with `set_config(..., true)`:

- a background job named with `AuditContext.runAsSystem` (or the replay's `AuditContext.runAs`);
- otherwise the signed-in user of the current request;
- otherwise an anonymous request (`visitor`).

The settings end with the transaction, so a pooled connection never carries one request's actor into the next. A transaction that joins an outer one keeps the outer actor. `DatabaseActorContext.apply` still exists for services that switch the actor inside a transaction, such as the replay bot.

A write outside any Spring transaction (autocommit) gets no actor. Every write path to an audited table runs in a transaction. The ones that used to autocommit were the outbox claims and read markers, the avatar update and the Steam and OpenDota profile sync. Their repository methods are now `@Transactional`.

## Audited tables

| Area | Tables | Written by |
| --- | --- | --- |
| Identity | `profiles` | profile API, Steam sign-in, OpenDota sync, admin role changes |
| Teams | `teams`, `team_members`, `team_invitations`, `team_join_requests`, `team_manual_players` | team, roster, invitation and join-request APIs |
| Tournaments | `tournaments`, `tournament_staff`, `tournament_registrations`, `tournament_registration_members`, `tournament_groups`, `tournament_group_teams` | organizer APIs, registration and check-in |
| Matches | `matches`, `match_slots`, `match_games` | match actions, bracket generation and advancement, linked games |
| Imports | `match_imports` (insert, delete, and status or link changes), `match_players` | import requests, the import worker, the replay |
| Catalog | `heroes` | hero sync (admin or bootstrap), replay |
| Notifications | `notification_outbox` (insert, delete, and status or read changes) | the outbox writer, the outbox worker, read markers |

Not audited, because they are logs or derived data themselves: `match_import_events`, `match_advancement_audit_logs`, the analytics tables and views, the catalogs `items`, `abilities` and `patches`, and the `private` schema. Worker claims and lease renewals on `match_imports` and `notification_outbox` are not audited; only lifecycle changes are.

## Redaction

`private.audit_snapshot` replaces these columns' values with `"[redacted]"`. The key stays, so the row still shows that the column was set:

`token_hash`, `claim_token`, `email`, `invitee_email`, `contact_email`, `metadata`, `payload`, `raw_response`, `normalized_payload`, `raw_summary`, `raw_player`.

`AuditIntegrationTest.everySensitiveLookingAuditedColumnIsRedacted` fails when an audited table gains a column whose name looks like a token, email, secret, password, payload, raw data, hash or metadata and that column is not in the list.

## Append-only

No role may update, delete or truncate `audit_log`:

- browser roles have no write grants (V35);
- `service_role` lost UPDATE, DELETE and TRUNCATE (V53);
- a trigger refuses the change even for the table owner.

A deliberate cleanup, such as the hosted-demo trim in [hosted-demo.md](../how-to/hosted-demo.md) §2.4, runs in one transaction that first calls `select set_config('dotaops.audit_maintenance', 'on', true);`.

Only admins read the log (`GET /api/admin/audit-logs`, and the `audit_log` RLS policy).

## Tests

`AuditIntegrationTest` checks:

- **Request actors:** a player, an organizer and an admin request each record their actor, role and request id.
- **Background work:** the outbox worker records the system actor.
- **Rollback:** a rolled-back change leaves no row.
- **Redaction:** secrets and raw payloads are redacted.
- **Coverage:** every agreed table is audited.
- **Pooled connections:** the actor does not cross to the next transaction on the same connection.
- **Append-only:** the log refuses changes.

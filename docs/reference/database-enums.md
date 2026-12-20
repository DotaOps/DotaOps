# Database: enum types

Every status and role type of the database, with its values. Part of the [database reference](database.md).

> **Status:** current · **Verified:** 9 December 2026 against a local database at migration V55

## In short

- A status or a role is a PostgreSQL enum, not free text. There are 18 types, all named `dotaops_...`.
- The Java enums mirror them. A new value needs a migration and a change in Java.
- Some values exist in a type but are not used; they are marked below.

## Users and teams

| Type | Used by | Values |
| --- | --- | --- |
| `dotaops_user_role` | `profiles.role` | `visitor`, `player`, `captain`, `organizer`, `admin` |
| `dotaops_external_account_provider` | `profile_external_accounts.provider` | `steam`, `opendota`, `discord`, `email` |
| `dotaops_team_member_role` | `team_members.member_role`, `team_manual_players.member_role`, `team_invitations.proposed_role`, `tournament_registration_members.member_role` | `carry`, `mid`, `offlane`, `support`, `roamer`, `coach`, `substitute`, `hard_support` |
| `dotaops_invitation_status` | `team_invitations.status` | `pending`, `accepted`, `declined`, `cancelled`, `expired` |
| `dotaops_team_join_request_status` | `team_join_requests.status` | `pending`, `accepted`, `declined`, `cancelled` |

A check on `profiles.role` allows only `player`, `organizer` and `admin`. `visitor` is the role of a signed-in user
without a profile and is never stored; captaincy is `teams.captain_profile_id`.

## Tournaments

| Type | Used by | Values |
| --- | --- | --- |
| `dotaops_tournament_status` | `tournaments.status` | `draft`, `registration`, `published`, `live`, `finished`, `archived` |
| `dotaops_tournament_format` | `tournaments.format` | `single_elimination`, `groups_playoff`, `round_robin`, `best_of_three_playoff` (legacy alias of `single_elimination`) |
| `dotaops_tournament_staff_role` | `tournament_staff.staff_role` | `owner`, `organizer`, `referee`, `analyst` |
| `dotaops_registration_status` | `tournament_registrations.status` | `pending`, `approved`, `rejected`, `waitlisted` |

Check-in is not a status: it is the time in `tournament_registrations.checked_in_at`.

## Matches and imports

| Type | Used by | Values |
| --- | --- | --- |
| `dotaops_match_status` | `matches.status`, `match_games.status` | `scheduled`, `ready`, `live`, `finished`, `cancelled` |
| `dotaops_match_slot` | `match_slots.slot`, `match_advancement_audit_logs.target_slot` | `team_a`, `team_b` |
| `dotaops_match_slot_source` | `match_slots.source_type`, `match_advancement_audit_logs.source_type` | `manual`, `seed`, `winner`, `loser`, `bye` |
| `dotaops_import_status` | `match_imports.status`, `match_games.import_status`, `match_import_events.status` | `queued`, `processing`, `ready`, `error` |
| `dotaops_game_side` | No column | `radiant`, `dire` |

The advancement log accepts only `winner` and `loser` as its source, by a check.

## Notifications and audit

| Type | Used by | Values |
| --- | --- | --- |
| `dotaops_notification_channel` | `notification_outbox.channel` | `in_app`, `email`, `discord` |
| `dotaops_notification_type` | `notification_outbox.type` | `system`, `team_application_submitted`, `team_application_approved`, `team_application_rejected`, `match_scheduled` |
| `dotaops_delivery_status` | `notification_outbox.status` | `queued`, `processing`, `sent`, `delivered`, `failed`, `cancelled` |
| `dotaops_audit_action` | `audit_log.action` | `insert`, `update`, `delete` |

## Not enums

- The import error code is text with a check; see [Error codes](error-codes.md).
- A draft row's side and a game's winner side are text with a check.

## Where to look

| What | Where |
| --- | --- |
| The Java side | The `domain` package of each area, such as `tournament/domain/TournamentStatus.java` |
| Which match action each status allows | [match-lifecycle.md](match-lifecycle.md) |
| The words in plain language | [Glossary](glossary.md) |

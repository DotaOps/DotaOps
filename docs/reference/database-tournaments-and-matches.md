# Database: tournaments and matches

The ten tables of tournaments, registrations, groups, brackets and series. Part of the
[database reference](database.md).

> **Status:** current · **Verified:** 9 December 2026 against a local database at migration V55

## In short

- A tournament has registrations, groups and matches. A match is a series; its games are rows of `match_games`.
- A registration keeps its own copy of the roster, so a later change in the team does not change history.
- A bracket is stored in `match_slots`: each slot says where its team comes from.

## Diagram

```mermaid
erDiagram
    tournaments ||--o{ tournament_staff : "has"
    tournaments ||--o{ tournament_registrations : "receives"
    teams ||--o{ tournament_registrations : "files"
    tournament_registrations ||--o{ tournament_registration_members : "snapshots"
    tournaments ||--o{ tournament_groups : "has"
    tournament_groups ||--o{ tournament_group_teams : "holds"
    tournaments ||--o{ matches : "schedules"
    tournament_groups ||--o{ matches : "contains"
    matches ||--o{ match_slots : "has two"
    matches ||--o{ match_games : "is played as"
    matches ||--o{ match_advancement_audit_logs : "advances into"
```

## Tables

| Table | One row is | Since |
| --- | --- | --- |
| `tournaments` | One tournament: title, format, status, dates, limits | V1 |
| `tournament_staff` | One staff role of a profile in a tournament | V2 |
| `tournament_registrations` | One team's application to a tournament | V1 |
| `tournament_registration_members` | One player of the roster, as it was at registration | V2 |
| `tournament_groups` | One group of a group stage | V2 |
| `tournament_group_teams` | One team in a group | V2 |
| `matches` | One series between two teams | V1 |
| `match_slots` | One of the two sides of a match, with its source | V2 |
| `match_games` | One game of a series | V2 |
| `match_advancement_audit_logs` | One move of a winner or loser into a later match | V19 |

## Rules the database enforces

| Table | Rule |
| --- | --- |
| `tournaments` | `slug` is unique; `max_teams` is 2 to 128 |
| `tournament_staff` | One row for a profile in a tournament |
| `tournament_registrations` | One registration for a team in a tournament; one seed number in a tournament |
| `tournament_registration_members` | A profile, or a manual player, appears once in a registration |
| `tournament_groups` | Name and sort order are unique in a tournament |
| `tournament_group_teams` | A team appears once in a group; one seed number in a group |
| `matches` | One match for a bracket position (tournament, stage, section, round, position); `best_of` is odd, from 1 to 9 |
| `match_slots` | One row for each of `team_a` and `team_b` of a match |
| `match_games` | One row for a game number in a match; `dota_match_id` is unique; the winner is one of the two sides |

## Columns worth knowing

| Column | Meaning |
| --- | --- |
| `tournaments.organizer_profile_id` | The owner. More managers are in `tournament_staff` |
| `tournaments.status`, `is_public`, `published_at` | Together they decide whether a guest can read the tournament |
| `tournament_registrations.status`, `checked_in_at`, `seed_number` | Decide whether the team can be seeded |
| `match_slots.source_type` | `manual`, `seed`, `winner`, `loser` or `bye` |
| `match_slots.source_match_id` | The earlier match whose winner or loser fills this slot |
| `match_slots.is_locked` | A locked slot is not overwritten by advancement |
| `matches.stage_name`, `bracket_section`, `round_number`, `bracket_position` | The place in the bracket |
| `matches.group_id` | Set for a match of a group stage |
| `matches.score_a`, `score_b`, `winner_team_id` | The series result; the winner is set only when the result is complete |
| `matches.cancelled_at`, `cancellation_reason` | A cancelled match stays as a row |

## Where to look

| What | Where |
| --- | --- |
| Repositories | `tournament/repository/` in the backend; it holds the matches too |
| Which action each match status allows | [match-lifecycle.md](../match-lifecycle.md) |
| Features | [Tournaments](../features/tournaments.md), [Registration and check-in](../features/registration-and-check-in.md), [Groups and brackets](../features/groups-and-brackets.md), [Matches and results](../features/matches-and-results.md) |

Why it is built this way: [roster snapshot](../decisions/0018-roster-snapshot.md),
[bracket slots](../decisions/0019-bracket-slots.md), [series and games](../decisions/0020-series-and-games.md).

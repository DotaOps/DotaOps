# Database: game data

The twelve tables that hold imported games and the catalogs they refer to. Part of the
[database reference](database.md).

> **Status:** current · **Verified:** 9 December 2026 against a local database at migration V55 and the text of V56

## In short

- One import fills one game: its ten player rows, its draft, its objectives and its timelines.
- Statistics read typed columns. The raw answer of OpenDota is kept only for checking.
- A game that OpenDota has not parsed has `null` or no rows in the advanced tables, never zero.

## Diagram

```mermaid
erDiagram
    match_games ||--o| match_imports : "is filled by"
    match_imports ||--o{ match_import_events : "logs"
    match_imports ||--o{ match_players : "stores"
    match_games ||--o{ match_players : "has ten"
    match_players ||--o| match_player_timelines : "has"
    match_games ||--o{ match_game_draft : "has"
    match_games ||--o{ match_game_objectives : "has"
    match_games ||--o{ match_game_kills : "has"
    match_games ||--o{ match_game_teamfights : "has"
    heroes ||--o{ match_players : "is played in"
    heroes ||--o{ match_game_draft : "is picked in"
```

## Tables

| Table | One row is | Since |
| --- | --- | --- |
| `match_imports` | One request to import one game, and its state in the queue | V1 |
| `match_import_events` | One step in the history of an import | V2 |
| `match_players` | One player in one game: 54 columns of result, economy, lane and vision | V1, advanced columns V39 |
| `match_game_draft` | One pick or ban | V39 |
| `match_game_objectives` | One objective: tower, barracks, Roshan and others | V39 |
| `match_player_timelines` | One player's series by minute, purchases and skill order | V42 |
| `match_game_kills` | One hero kill | V42 |
| `match_game_teamfights` | One teamfight, as OpenDota marks it | V42 |
| `heroes` | One hero of the catalog | V1 |
| `items`, `abilities`, `patches` | One item, ability or game patch | V42 |

The game itself is a row of `match_games`; see [Tournaments and matches](database-tournaments-and-matches.md).

## Rules the database enforces

| Table | Rule |
| --- | --- |
| `match_imports` | `dota_match_id` is unique; one import for a game; `error_code` is one of eight known codes |
| `match_players` | One row for a player slot in an import and in a game |
| `match_game_draft`, `match_game_objectives`, `match_game_kills`, `match_game_teamfights` | One row for a sequence number in a game |
| `match_player_timelines` | One row for a player row |
| `heroes` | `dota_hero_id` is unique; `slug` is unique when present |

Game rows have no foreign key to `items`, `abilities` or `patches`, so an unknown id is kept and shown as unknown.

## Columns worth knowing

| Column | Meaning |
| --- | --- |
| `match_imports.status` | `queued`, `processing`, `ready` or `error` |
| `match_imports.claim_token`, `lease_expires_at` | The worker's claim; an expired lease frees the import |
| `match_imports.attempt_count`, `next_attempt_at` | Retries and their delay |
| `match_imports.correlation_id` | The request that queued the import (V56) |
| `match_games.opendota_parse_version` | `null` means the game is not parsed, so the advanced data is missing |
| `match_games.side_source` | How the sides of a linked game were decided: `opendota_team`, `roster` or `organizer` |
| `match_games.radiant_gold_adv`, `radiant_xp_adv` | Arrays by minute; gold earned, not net worth |
| `match_players.profile_id` | `null` when the player has no profile; `steam_account_id` still names them |
| `match_players.raw_player`, `match_imports.raw_response` | Raw data for checking; no statistic reads them |

## Where to look

| What | Where |
| --- | --- |
| The queue | `MatchImportRepository` |
| Writing the advanced data | `AdvancedMetricsRepository`, inside the import transaction |
| Every column of the statistics, with unit and `null` rule | [analytics-metric-dictionary.md](../analytics-metric-dictionary.md) |
| Import codes | [Error codes](error-codes.md) |
| Features | [Match import](../features/match-import.md), [Stored game data](../features/match-import-data.md), [Hero catalog](../features/hero-catalog.md) |

Why it is built this way: [typed columns and `null`](../decisions/0017-typed-columns-and-null.md),
[one import worker](../decisions/0006-import-worker.md).

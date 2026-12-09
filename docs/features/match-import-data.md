# Match import: stored game data

Which tables an import fills, and what they hold for a game that OpenDota did not parse.
Part of [Match import](match-import.md).

> **Status:** current · **Verified:** 9 December 2026 against the code at `f24a113`

## In short

- The statistics read typed columns, never the raw OpenDota payload.
- A game that OpenDota did not parse has only basic data. Everything else is `null` or has no rows.
- Importing a game again replaces its values and adds no rows.

## Tables

| Table | One row per | Holds | Unparsed game |
| --- | --- | --- | --- |
| `match_games` | Game | Duration, start, winner, sides, patch, gold and experience advantage per minute | Per-minute arrays are `null` |
| `match_players` | Player of a game | Hero, kills, deaths, assists, gold and experience per minute, damage, items | Basic columns only |
| `match_players` (advanced) | The same row | Position, lane, laning at minute 10, vision, stuns, teamfights, tower and Roshan kills | `null` |
| `match_game_draft` | Pick or ban | Order, side, hero | No rows |
| `match_game_objectives` | Objective | Time, kind, side | No rows |
| `match_player_timelines` | Player of a game | Per-minute series, purchases, skill order | No rows |
| `match_game_kills` | Hero kill | Time, killer, victim | No rows |
| `match_game_teamfights` | Teamfight | Start, end, deaths | No rows |
| `match_imports` | Import | State, raw response, a summary of the normalization | The same |

## Rules

- **Unknown players are kept.** A player without a DotaOps profile has `profile_id = null`; `steam_account_id`
  keeps the account when the payload has one.
- **Unknown heroes are kept.** `hero_id` stays `null` and `dota_hero_id` keeps the number.
- **Rows are unique** by game and player slot.
- **A second import overwrites.** If it comes from an unparsed payload, it clears advanced values that a parsed
  payload once supplied.
- **Raw data stays inside.** No public response returns `raw_response`, `normalized_payload` or `raw_player`.
- **`gold_t` is gold earned**, not net worth. The payload has no net worth per minute.

## Keeping the raw payload or not

| `DOTAOPS_IMPORT_RAW_RETENTION` | Stored in the database |
| --- | --- |
| `full` (default) | The whole OpenDota response |
| `stub` | Only where it came from: cache file, SHA-256, OpenDota version |

A parsed game is about 350 KB of JSON. The hosted demo uses `stub`, because a season does not fit the free
database otherwise.

## Where to look

| What | Where |
| --- | --- |
| Normalization | `opendota/service/OpenDotaMatchNormalizationService.java`, `AdvancedMetricsExtractor.java`, `PositionInference.java` |
| Writes of the advanced data | `opendota/repository/AdvancedMetricsRepository.java` |
| Retention | `opendota/service/RawRetentionPolicy.java` |
| Meaning, unit and `null` rule of every column | [analytics-metric-dictionary.md](../reference/analytics-metric-dictionary.md) |
| Which stored games count in which statistics | [analytics-source-and-scope.md](../reference/analytics-source-and-scope.md) (in Slovenian) |
| Tests | `OpenDotaMatchNormalizationServiceTest`, `AdvancedMetricsExtractorTest`, `AdvancedMetricsIntegrationTest`, `RawRetentionPolicyTest` |

Why it is built this way: [typed columns and `null`](../decisions/0017-typed-columns-and-null.md).

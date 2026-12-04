# Analytics metric dictionary (advanced metrics, #170)

Typed metrics that the OpenDota importer stores since normalizer version 2 (migration V39). They are the input for
Tournament, Organizer, Match and Insight analytics (#171–#174) and for the benchmarks (#165). Production queries read
these columns, never paths inside `raw_response` or `raw_player`.

## Common rules

- **Source.** OpenDota's `/matches/{id}` payload. Parsed games carry `version` (the parse version); the importer
  stores it in `match_games.opendota_parse_version`.
- **Unparsed games.** When `version` is absent, every metric below is `null`, except the benchmarks, which OpenDota
  computes from basic stats.
- **Missing is not zero.** A value that is absent, has the wrong type, or is outside its valid range is stored as
  `null`. Aggregates skip `null` and report the sample they used. In the 2026 replay, 4 of 9,050 player rows had a
  teamfight participation above 1, and 4 had negative stun time; both are stored as `null`.
- **Idempotent.** Reimporting a game replaces its values and its draft and objective rows. An unparsed reimport
  clears values that an earlier parsed payload supplied. `match_games.analytics_normalizer_version` records which
  normalizer wrote them (currently 2).
- **Reprocess.** Replayed games are reprocessed from the raw cache with `DOTAOPS_REPLAY_REIMPORT=true`. Other games
  keep their values until they are imported again.
- **Validation.** `tools/replay/recompute_advanced.py` recomputes every value from the raw cache with its own code and
  compares it with the database.

## Per player per game (`match_players`)

| Column | Source field | Unit, range | Aggregation |
| --- | --- | --- | --- |
| `position` | inferred (plan §5) from `lane_role`, `is_roaming`, `net_worth`, `last_hits` | 1–5 | group-by key; count |
| `position_confidence` | inferred | `high`, `medium`, `low`; `null` with `position` | filter: cohorts use `high` and `medium` |
| `lane` | `lane` | 1–5 (OpenDota lane code) | group-by key |
| `lane_role` | `lane_role` | `safe`, `mid`, `off`, `jungle` | group-by key |
| `is_roaming` | `is_roaming` | boolean | share of games |
| `last_hits_10` | `lh_t[10]` | last hits at minute 10, ≥ 0; `null` if the game has no minute-10 sample | mean |
| `denies_10` | `dn_t[10]` | denies at minute 10, ≥ 0 | mean |
| `gold_10` | `gold_t[10]` | gold at minute 10, ≥ 0 | mean |
| `xp_10` | `xp_t[10]` | experience at minute 10, ≥ 0 | mean |
| `lane_efficiency_pct` | `lane_efficiency_pct` | percent of OpenDota's lane benchmark, ≥ 0 (can exceed 100) | mean |
| `observers_placed` | `obs_placed` | count, ≥ 0 | sum, per-game mean |
| `sentries_placed` | `sen_placed` | count, ≥ 0 | sum, per-game mean |
| `observers_killed` | `observer_kills` | enemy observers destroyed, ≥ 0 | sum, per-game mean |
| `sentries_killed` | `sentry_kills` | enemy sentries destroyed, ≥ 0 | sum, per-game mean |
| `camps_stacked` | `camps_stacked` | count, ≥ 0 | sum, per-game mean |
| `stun_seconds` | `stuns` | seconds of stun dealt, 0–999,999.99, two decimals | per-game mean |
| `teamfight_participation` | `teamfight_participation` | share of the team's fights, 0–1, four decimals | mean |
| `tower_kills` | `tower_kills` | last hits on towers, ≥ 0 | sum |
| `roshan_kills` | `roshan_kills` | last hits on Roshan, ≥ 0 | sum |
| `firstblood_claimed` | `firstblood_claimed` | boolean | count of true |
| `benchmarks` | `benchmarks` | per metric `{"raw": number, "pct": 0–1}`; entries with another shape are dropped; `{}` when none | personal view only (plan §5); for `deaths_per_min` a higher percentile is worse |

**Position confidence** (plan §5):

- **`high`:** a standard two-one-two lane split with no net-worth tie.
- **`medium`:** a clean assignment otherwise, for example a roamer or a tie broken by last hits.
- **`low`:** the farm-order fallback.

In the 2026 replay the split is 57% `high`, 40% `medium` and 3% `low`.

## Per game (`match_games`)

| Column | Source field | Unit, range |
| --- | --- | --- |
| `opendota_parse_version` | `version` | positive integer; `null` = unparsed |
| `analytics_normalizer_version` | the importer | positive integer |
| `first_blood_seconds` | `first_blood_time` | game seconds, ≥ 0 |

## Draft (`match_game_draft`, one row per pick or ban)

| Column | Source field | Rule |
| --- | --- | --- |
| `draft_order` | `picks_bans[].order` | ≥ 0, unique per game |
| `is_pick` | `picks_bans[].is_pick` | boolean; entries without it are dropped |
| `team_side` | `picks_bans[].team` | 0 = `RADIANT`, 1 = `DIRE` |
| `dota_hero_id`, `hero_id` | `picks_bans[].hero_id` | `hero_id` links `heroes` when the hero is known |

Aggregation: pick and ban counts and rates per hero, first-phase bans, and pick order per team.

## Objectives (`match_game_objectives`, one row per event, in game-time order)

| `objective` | Source | `team_side` (the side that gained it) |
| --- | --- | --- |
| `tower`, `barracks`, `ancient` | `building_kill` with `tower`, `rax` or `fort` in `key` (`detail` keeps the key) | the side opposite the building's owner (`goodguys` = Radiant) |
| `roshan` | `CHAT_MESSAGE_ROSHAN_KILL` | `team`: 2 = Radiant, 3 = Dire |
| `tormentor` | `CHAT_MESSAGE_MINIBOSS_KILL` | `team` |
| `aegis` | `CHAT_MESSAGE_AEGIS` | from `player_slot` |
| `first_blood` | `CHAT_MESSAGE_FIRSTBLOOD` | from `player_slot` |

Events of other types, or with no usable time, are skipped. A side that cannot be determined is stored as `null`.
Aggregation: counts per side and time to the first objective of each type.

## Access

The new tables have the same read rule as `match_games` (`private.can_read_match`). Browsers cannot write them
(V35). The new columns get the same column-level `select` grants as the existing match columns.

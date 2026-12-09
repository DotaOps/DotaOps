# Analytics metric dictionary (advanced metrics, #170, and game-page data)

Typed metrics that the OpenDota importer stores since normalizer version 2 (migration V39). They are the input for
Tournament, Organizer, Match and Insight analytics (#171–#174) and for the benchmarks (#165). Normalizer version 3
(migration V42) adds the data of the public game page ([public-analytics-plan.md](../plans/public-analytics-plan.md) §6): the
patch, per-minute curves, per-player series and builds, kills and teamfights, and the item, ability and patch
catalogs. Production queries read these columns, never paths inside `raw_response` or `raw_player`.

## Common rules

- **Source.** OpenDota's `/matches/{id}` payload. Parsed games carry `version` (the parse version); the importer
  stores it in `match_games.opendota_parse_version`.
- **Unparsed games.** When `version` is absent, every metric below is `null` and the V42 tables have no rows for the
  game, except the benchmarks, which OpenDota computes from basic stats, and the patch, which OpenDota derives from
  the start time.
- **Missing is not zero.** A value that is absent, has the wrong type, or is outside its valid range is stored as
  `null`. Aggregates skip `null` and report the sample they used. In the 2026 replay, 4 of 9,050 player rows had a
  teamfight participation above 1, and 4 had negative stun time; both are stored as `null`. A list (a per-minute
  series, the purchases, the skill order) is valid only as a whole: one bad entry makes it `null`. Kills and
  teamfights skip a bad entry instead.
- **Idempotent.** Reimporting a game replaces its values and its draft and objective rows. An unparsed reimport
  clears values that an earlier parsed payload supplied. `match_games.analytics_normalizer_version` records which
  normalizer wrote them (2 = V39 values, 3 = also the V42 values).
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
| `gold_10` | `gold_t[10]` | total gold earned by minute 10 (not net worth, see the series below), ≥ 0 | mean |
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
| `patch_id` | `patch` | OpenDota patch id, ≥ 0; the name is in `patches`. Kept for unparsed games |
| `radiant_gold_adv` | `radiant_gold_adv` | integer array, one value per minute from the horn: Radiant's sum of `gold_t` minus Dire's (checked on every minute of the 2026 season). Gold earned, not net worth |
| `radiant_xp_adv` | `radiant_xp_adv` | integer array, one value per minute: Radiant's XP lead |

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

## Per player series and build (`match_player_timelines`, V42)

One row per player row of a parsed game (`match_player_id` is the key; `match_game_id` and `player_slot` are kept for
joins). Arrays are read only for one game page, so they are not split into rows.

| Column | Source field | Unit, rule |
| --- | --- | --- |
| `gold_t` | `gold_t` | total gold earned at the start of each minute, ≥ 0. It never falls, so it is not net worth; the payload has no net worth per minute |
| `xp_t` | `xp_t` | experience per minute, ≥ 0 |
| `lh_t`, `dn_t` | `lh_t`, `dn_t` | last hits and denies per minute, ≥ 0 |
| `purchase_times`, `purchase_item_keys` | `purchase_log[].time`, `purchase_log[].key` | parallel arrays in time order (stable for purchases in the same second). Seconds from the horn, −600 to 36,000 (starting items are negative). Item keys match `[a-z0-9_]{1,80}` and join `items.key` |
| `ability_upgrade_ids` | `ability_upgrades_arr` | the ability id learned at each level, in order, > 0; joins `abilities.dota_ability_id`. Talents are abilities with `is_talent` |

Series have at most 600 entries, the purchases at most 1,000, the skill order at most 50. The payload has no hero
damage per minute, so the game page cannot show hero damage at minute 10.

## Kills (`match_game_kills`, V42, one row per hero kill)

| Column | Source | Rule |
| --- | --- | --- |
| `seq` | the importer | order by time, then killer slot, then the killer's log order |
| `time_seconds` | `players[].kills_log[].time` | −600 to 36,000 |
| `killer_slot` | the player whose `kills_log` lists the kill | |
| `victim_slot` | `kills_log[].key` (`npc_dota_hero_*`) | the slot of the game's player on that hero (matched through `heroes.name`); `null` when no player matches |

Only hero units count: kills of other units in the log (in 2026 only Lone Druid's bear, 648 times) are left out. The
payload has no assist log, so there are kills and deaths at minute 10 but no assists. A kill of a hero on the
killer's own side (a deny) keeps its victim slot; the 2026 season has 28.

## Teamfights (`match_game_teamfights`, V42, one row per OpenDota teamfight)

| Column | Source | Rule |
| --- | --- | --- |
| `seq` | payload order | |
| `start_seconds`, `end_seconds` | `teamfights[].start`, `.end` | −600 to 36,000, end ≥ start; a fight that fails this is left out |
| `last_death_seconds` | `.last_death` | same range, else `null` |
| `deaths` | `.deaths` | ≥ 0, OpenDota's count for the fight |
| `radiant_gold_delta`, `dire_gold_delta` | `.players[].gold_delta` | sum over the side's players; `null` when the per-player list does not have one integer entry per payload player |
| `radiant_xp_delta`, `dire_xp_delta` | `.players[].xp_delta` | as above |

OpenDota's `deaths` does not always equal the sum of the per-player deaths (447 of 5,132 fights in 2026), so no
per-side death count is stored.

## Catalogs (`items`, `abilities`, `patches`, V42)

Filled from OpenDota's constants (`items`, `item_ids`, `abilities`, `ability_ids`, `patch`), which `fetch.py` stores
in the raw cache with checksums; the replay syncs them before it imports. The id maps (`item_ids`, `ability_ids`)
decide which rows exist; names, costs and images come from `items` and `abilities` by key and stay `null` when the
key has none (recipes, for example). Image URLs are Valve's CDN paths from the constants, without the query string.

| Table | Key | Columns |
| --- | --- | --- |
| `items` | `dota_item_id` (> 0), unique `key` | `name`, `cost`, `image_url` |
| `abilities` | `dota_ability_id` (> 0), unique `key` | `name`, `is_talent` (key starts with `special_bonus_`), `image_url` |
| `patches` | `dota_patch_id` (≥ 0), unique `name` | `released_at` |

Game rows carry no foreign key to the catalogs: an item, ability or patch id that the catalog does not know yet is
kept and shown as unknown. Rows are never deleted by a sync.

## Game page values (public analytics phase 3)

Values that the public game page derives from the columns above when it is read
([public-analytics-api.md](public-analytics-api.md) section 12). Nothing here is stored.

| Value | Rule |
| --- | --- |
| Gold at 5 | `gold_t[5]`, the sixth entry of the series (minute 5); `null` without a timeline row or a shorter series |
| Kills and deaths at 10 | `match_game_kills` rows with `time_seconds < 600` and the player as killer or as victim; `null` for a game without the V42 data. There is no assist log, so no assists at 10 |
| Hero average at 10 | mean of `gold_10` and of `last_hits_10` over every counted public row (public stats dataset) on the same hero with a value, two decimals; the page shows the player's value minus this mean |
| Map lane | `lane` 3 = top, 2 = mid, 1 = bottom, for players who are not roaming. Lanes 4 and 5 (the jungles), roamers and players without a lane are listed apart |
| Lane gold and XP at 10 | per side, the sum of `gold_10` and `xp_10` of its players in the lane; unknown when one of them is `null` |

**Lane verdict** (phase 3 default, 6 December 2026; plan section 12 left the threshold open). A lane gets a verdict
only when both sides have players there, the same number of them, and both gold sums are known. It is `EVEN` while
the absolute gold difference at minute 10 is below 500 per player on a side (500 in a 1v1, 1,000 in a 2v2), else the
side with more gold won it. Uneven lanes (a 2v1, a trilane) get no verdict, because the side with more heroes earns
more gold in total. In the 2026 season 2,180 of 2,715 lanes get a verdict, 1,100 of them `EVEN` and 1,080 won by a
side; 533 lanes are uneven and 2 have players of one side only.

## Win probability (public analytics phase 5)

The win chance line of the game page (`timeline.winProbability` of `GET /api/public/games/{dotaMatchId}`). It is a
DotaOps model estimate, not a Valve or OpenDota value. The backend computes it when the page is read; nothing is
stored.

| Value | Rule |
| --- | --- |
| `radiant` | Radiant's estimated chance to win, 0–100 with two decimals, one value per minute from the horn (index `m` is minute `m`). Dire's chance is 100 minus it |
| `modelVersion` | the model that drew the line (`wp-2026-1`): a logistic regression on the gold and XP lead (`radiant_gold_adv`, `radiant_xp_adv`, so gold earned, not net worth), the minute, their interactions, and the tower, barracks and Aegis lead from `match_game_objectives` |
| Length | the shorter of the two curves |
| `null` | when either curve is `null` or empty. A `PARTIAL` game has no timeline, so no line |

Inputs, training, validation and limits (trained on pro games only) are in
[analytics-win-probability.md](analytics-win-probability.md); the score formula and rounding are in
[public-analytics-api.md](public-analytics-api.md) section 20. `tools/replay/recompute_games.py` recomputes every
value from the raw cache and the model file.

## Insight confidence (`confidence-v1`, 35. Implementiraj confidence-aware Insight Feed)

The insight feeds ([insights.md](insights.md)) compare a metric between two groups of games, or against an even 50%,
and show the sentence only when the comparison passes four gates. The inputs are the columns above and the game
results; nothing is stored.

| Value | Rule |
| --- | --- |
| Minimum difference | per rule and metric (for example 15 pp of win rate, 0.5 KDA, 40 GPM); a smaller difference gives nothing |
| `sample.games`, `sample.baselineGames` | games on each side; the smaller one below the rule's `minimum` holds the insight back (`SAMPLE_TOO_SMALL`) |
| `sampleFactor` | min(1, games / `full`) |
| `coverage.ratio`, `completenessFactor` | games with the value / games in scope; below 0.6 holds it back (`COVERAGE_TOO_LOW`). Missing values are skipped, never read as 0 |
| `z` | from the test that fits the metric: two-proportion or one-proportion (win rates), Welch (means), paired (the same games); t is turned into the z with the same two-sided p; capped at 10 |
| `requiredZ` | Φ⁻¹(1 − 0.10 / 2k), k = the rule's `comparisons` on the same games (Bonferroni, at most a 10% chance of one false alarm per rule); \|z\| below it holds it back (`DIFFERENCE_NOT_STABLE`) |
| `stabilityFactor` | clamp(0.5 + 0.5 × (\|z\| − `requiredZ`), 0, 1) |
| `score` | `sampleFactor` × `completenessFactor` × `stabilityFactor`; ≥ 0.75 `HIGH`, ≥ 0.45 `MEDIUM`, lower held back (`LOW_CONFIDENCE`) |

Score and factors are rounded half-up to 3 decimals, z to 2. A new gate, factor or threshold here is a new method
version; a rule change is a new rule version.

## Access

The new tables have the same read rule as `match_games` (`private.can_read_match`). Browsers cannot write them
(V35). The new columns get the same column-level `select` grants as the existing match columns. The V42 catalogs are
reference data that anyone may read, like `heroes`; only the backend writes them.

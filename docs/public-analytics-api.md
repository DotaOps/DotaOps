# Public stats and games API

Contract of the login-free stats and games endpoints of the public analytics plan
([public-analytics-plan.md](public-analytics-plan.md), phases 2 and 3). The page `/stats` and the game page
`/stats/matches/{dotaMatchId}` read them; `tools/replay/recompute_stats.py` and `tools/replay/recompute_games.py` check
them against the raw cache. The older `/api/public/analytics/*` endpoints keep their own shape
([backend-analytics-api.md](backend-analytics-api.md)).

All endpoints are `GET`, need no login, go through the public rate limit (600 requests a minute per address) and send
`Cache-Control: public, max-age=60`. Responses use the usual envelope `{"data": ...}`; errors use the usual error
envelope with status `400`, and the game endpoint also `404` (section 12).

Sections 1–9 are the stats tables (phase 2), sections 10–14 the games (phase 3).

## 1. Dataset

A **player row** (`match_players`) counts when all of these hold:

- its game (`match_games`) exists and is not cancelled, and its series (`matches`) is not cancelled;
- the series' tournament is public: `is_public` and status `registration`, `published`, `live` or `finished`
  (`PublicTournamentVisibility`);
- the row's outcome is known: the game has a winner and the row has a team, or, for a row without a team, its own
  `is_winner` (the rule of the existing analytics, `ROW_OUTCOME_JOIN`).

A **game in scope** is a game with at least one counted row that passes the game filters below. Standalone games,
private and draft tournaments, games without a winner and cancelled games never appear.

## 2. Query parameters

| Parameter | Type | Endpoints | Rule |
| --- | --- | --- | --- |
| `tournamentId` | uuid | all three tables | only games of this tournament; a tournament that is not public gives an empty result, not an error |
| `from`, `to` | ISO-8601 date-time, UTC | all three | game time `coalesce(match_games.started_at, matches.started_at)`: `from` inclusive, `to` exclusive; `from` after `to` is `400` |
| `patchId` | integer ≥ 0 | all three | `match_games.patch_id` (OpenDota patch id; names from `/filters`) |
| `teamId` | uuid | all three | heroes and players: only rows played for this team, and the scope is that team's games; teams: only this team |
| `position` | 1–5 | heroes, players | only rows with this position at `high` or `medium` confidence; `400` outside 1–5; not accepted by teams |
| `minGames` | integer ≥ 0 | all three | rows with fewer games are left out. Default 0 for heroes (so heroes that were only banned show), 1 otherwise |
| `q` | text, at most 60 characters | all three | case-insensitive substring of the row's name (teams: name or tag) |
| `sort` | one key from the table's sort list | all three | default `games`; an unknown key is `400` |
| `direction` | `asc` or `desc` | all three | default `desc`; ties are broken by name ascending, then id (section 9) |
| `page` | integer ≥ 0 | all three | default 0 |
| `size` | 1–200 | all three | default 50; more than 200 is `400` |

Nulls sort last in both directions. `q` and `minGames` filter rows after aggregation; they do not change `scope`.

## 3. Response shape

```json
{
  "data": {
    "items": [ ... ],
    "page": {"page": 0, "size": 50, "totalElements": 127, "totalPages": 3, "hasNext": true, "hasPrevious": false},
    "scope": {"games": 905, "gamesWithDraft": 905},
    "sort": "games",
    "direction": "desc"
  }
}
```

- `scope.games`: games in scope (after `tournamentId`, `from`, `to`, `patchId` and `teamId`).
- `scope.gamesWithDraft`: those of them with at least one row in `match_game_draft`; the denominator of ban and
  contest rates.

**Numbers.** Rates are percentages from 0 to 100. Every rate and average is rounded in SQL to two decimals, half away
from zero. Averages skip `null` values and are `null` when no value is left; a rate with a zero denominator is
`null`. Missing is never zero.

## 4. `GET /api/public/stats/heroes`

One row per hero with at least one counted row or one ban in scope.

| Field | Rule |
| --- | --- |
| `heroId`, `dotaHeroId`, `name`, `slug`, `iconUrl`, `imageUrl` | from `heroes` (`name` is the localized name) |
| `games`, `wins`, `losses`, `winRate` | counted rows on the hero; `winRate` = wins / games |
| `radiantGames`, `radiantWinRate`, `direGames`, `direWinRate` | the same split by side (`player_slot` below 128 is Radiant) |
| `pickRate` | games / `scope.games` |
| `bans` | `match_game_draft` rows with `is_pick = false` for the hero in games in scope; with `teamId`, only bans made by that team's side |
| `banRate` | bans / `scope.gamesWithDraft` |
| `contestRate` | games with draft rows in which the hero was picked or banned (with `teamId`: by that team's side), / `scope.gamesWithDraft` |
| `avgKills`, `avgDeaths`, `avgAssists` | means over the hero's rows |
| `kda` | (sum of kills + sum of assists) / max(sum of deaths, 1) |
| `avgGpm`, `avgXpm`, `avgLastHits`, `avgDenies`, `avgLevel`, `avgHeroDamage`, `avgTowerDamage`, `avgHealing`, `avgNetWorth` | means of `gold_per_min`, `xp_per_min`, `last_hits`, `denies`, `level`, `hero_damage`, `tower_damage`, `hero_healing`, `net_worth` (final net worth) |

With `position`, `bans`, `banRate` and `contestRate` are `null` (a ban has no position).

Sort keys: `name`, `games`, `wins`, `losses`, `winRate`, `radiantGames`, `radiantWinRate`, `direGames`,
`direWinRate`, `pickRate`, `bans`, `banRate`, `contestRate`, `avgKills`, `avgDeaths`, `avgAssists`, `kda`, `avgGpm`,
`avgXpm`, `avgLastHits`, `avgDenies`, `avgLevel`, `avgHeroDamage`, `avgTowerDamage`, `avgHealing`, `avgNetWorth`.

## 5. `GET /api/public/stats/players`

One row per profile with at least one counted row. Rows without a linked profile are left out of this table.

| Field | Rule |
| --- | --- |
| `profileId`, `name` | `name` is the display name, else the nickname |
| `teamId`, `teamName`, `teamLogoUrl` | the team the player has the most counted rows for in scope; ties go to the team of the latest game; `null` when no row has a team |
| `games`, `wins`, `losses`, `winRate` | counted rows |
| `mostPlayedPosition` | the most frequent position among the player's rows at `high` or `medium` confidence (ties: the lower number); `null` when none |
| `avgKills` … `avgNetWorth`, `kda` | as for heroes |

Sort keys: `name`, `teamName`, `games`, `wins`, `losses`, `winRate`, `mostPlayedPosition`, `avgKills`, `avgDeaths`,
`avgAssists`, `kda`, `avgGpm`, `avgXpm`, `avgLastHits`, `avgDenies`, `avgLevel`, `avgHeroDamage`, `avgTowerDamage`,
`avgHealing`, `avgNetWorth`.

## 6. `GET /api/public/stats/teams`

One row per team with at least one complete game in scope. Only complete games count: games with all ten player rows
(the Team Analytics rule).

| Field | Rule |
| --- | --- |
| `teamId`, `name`, `tag`, `logoUrl` | from `teams` |
| `games`, `wins`, `losses`, `winRate` | the team's complete games in scope |
| `series`, `seriesWins`, `seriesLosses` | series (`matches`) with at least one of the team's games in scope; won when the series' `winner_team_id` is the team, lost when it is another team. Series without a winner (draws, incomplete) count only in `series` |
| `avgKills`, `avgDeaths`, `avgAssists`, `avgGpm`, `avgXpm`, `avgLastHits`, `avgDenies` | per game, the sum over the team's rows; then the mean over games |
| `avgDurationSeconds`, `avgDurationWinsSeconds`, `avgDurationLossesSeconds` | mean `match_games.duration_seconds` over all, won and lost games |

Sort keys: `name`, `games`, `wins`, `losses`, `winRate`, `series`, `seriesWins`, `seriesLosses`, `avgKills`,
`avgDeaths`, `avgAssists`, `avgGpm`, `avgXpm`, `avgLastHits`, `avgDenies`, `avgDurationSeconds`,
`avgDurationWinsSeconds`, `avgDurationLossesSeconds`.

## 7. `GET /api/public/stats/filters`

The values the page offers as filters, each taken only from games of the dataset (section 1).

```json
{
  "data": {
    "tournaments": [{"id": "uuid", "slug": "ti-2026", "title": "The International 2026", "startsAt": "2026-08-13T03:00:00Z", "status": "finished"}],
    "patches": [{"id": 60, "name": "7.41"}],
    "teams": [{"id": "uuid", "name": "Team Falcons", "tag": "FLCN", "logoUrl": "https://..."}],
    "heroes": [{"id": "uuid", "dotaHeroId": 1, "name": "Anti-Mage", "slug": "anti-mage", "iconUrl": "https://..."}]
  }
}
```

Tournaments newest first by `startsAt`, patches by id descending (a patch id without a catalog row has `name`
`null`), teams by name. `heroes` (added in phase 3 for the games list) are the heroes with at least one counted row,
by name. Names are ordered as in section 9 (lower-cased name, then name, by code point, then id).

## 8. What is never in these responses

Account ids (Steam, OpenDota), Dota match ids, payloads, import data, profile fields other than the public name, and
anything from games outside the dataset.

## 9. Exact rules

These settle what the sections above leave open. The backend (`PublicStatsRepository`) and
`tools/replay/recompute_stats.py` follow them, and the recompute matches on every value.

- **Order.** The sort column in the requested direction with nulls last, then the lower-cased name, then the name, both
  compared by code point (`collate "C"`, so the order does not depend on the database locale), then the id ascending.
  Sorting by `name` uses the lower-cased name and the name in the requested direction.
- **Heroes with `position`.** Only heroes with counted rows at that position; a hero that was only banned does not
  appear.
- **Bans and contest** come only from `match_game_draft` rows with a known `hero_id` in games in scope. Contest counts
  the games in which the hero has any draft row (pick or ban); picks are not taken from player rows.
- **Heroes with `teamId`.** The team's side in a game is the side of its own counted rows (`player_slot` below 128 is
  Radiant); only draft rows of that side count for bans and contest.
- **A hero that was only banned** has `games` 0, a `pickRate` of 0 (null when the scope is empty), and `null` win
  rates, averages and KDA.
- **A player's team** is the team with the most of the player's counted rows; ties go to the team with the latest game
  (`coalesce(match_games.started_at, matches.started_at)`), then to the lower team id. Team and most-played position
  are taken from the same rows as `games`, so after the `teamId` and `position` filters.
- **The name** of a player is the trimmed display name, or the nickname when that is empty.
- **Teams.** `scope` is the same as for the other tables (all games in scope, not only complete ones; with `teamId`
  that team's games). Series are counted from the team's complete games in scope; `seriesLosses` counts series whose
  `winner_team_id` is another team.
- **`q`** is a case-insensitive substring of the name, or for teams of the name or of the tag, never across both.

## 10. Games: dataset and shared objects

A **public game** is a game with at least one counted player row (section 1) and a Dota match id. It is the same set
of games the tables count, so the unfiltered games list has `scope.games` games. A game with no imported player rows
has no page and is never listed.

Shared objects, used by both game endpoints:

| Object | Fields |
| --- | --- |
| `HeroRef` | `id` (uuid), `dotaHeroId`, `name` (localized), `slug`, `iconUrl`, `imageUrl`. A player or draft row whose hero is not in `heroes` has `hero: null` |
| `PlayerRef` | `profileId`, `name` (trimmed display name, else the nickname). A row without a linked profile has `player: null`; the page shows "Unlinked player" |
| `TeamRef` | `id`, `name`, `tag`, `slug`, `logoUrl` |
| `PatchRef` | `id` (OpenDota patch id), `name` (`null` when `patches` has no row). A game without a patch has `patch: null` |
| `TournamentRef` | `id`, `slug`, `title` |
| `SeriesRef` | `id` (`matches.id`), `stageName`, `roundName`, `roundNumber`, `seriesNumber`, `bestOf` |

Per game:

- `startedAt` is `coalesce(match_games.started_at, matches.started_at)`; `durationSeconds` is
  `match_games.duration_seconds`.
- A side's `team` comes from `match_games.radiant_team_id` or `dire_team_id`, `null` when that is `null`. Its `score`
  is `match_games.radiant_score` or `dire_score` (the kill score), `null` when unknown.
- `winnerSide` is `match_games.winner_side`; when that is `null`, the side whose team is `winner_team_id`; else `null`.
- A player row is on the Radiant side when `player_slot` is below 128. Rows are ordered by `player_slot`.
- `parsed` is `match_games.opendota_parse_version is not null`.

## 11. `GET /api/public/games`

Public games, newest first, paged.

| Parameter | Type | Rule |
| --- | --- | --- |
| `tournamentId` | uuid | only games of this tournament |
| `seriesId` | uuid | only games of this series (`matches.id`) |
| `teamId` | uuid | games with a counted row of this team |
| `profileId` | uuid | games with a counted row of this player |
| `heroId` | uuid | games with a counted row on this hero |
| `from`, `to` | ISO-8601 date-time, UTC | `startedAt`: `from` inclusive, `to` exclusive; `from` after `to` is `400` |
| `patchId` | integer ≥ 0 | `match_games.patch_id` |
| `page` | integer ≥ 0 | default 0 |
| `size` | 1–200 | default 25 |

An id that matches nothing gives an empty page, not an error. The order is fixed: `startedAt` descending with nulls
last, then the Dota match id as a number, descending.

```json
{
  "data": {
    "items": [
      {
        "dotaMatchId": "8412345678",
        "gameNumber": 2,
        "startedAt": "2026-09-14T15:02:11Z",
        "durationSeconds": 2345,
        "patch": {"id": 60, "name": "7.41"},
        "parsed": true,
        "tournament": {"id": "uuid", "slug": "ti-2026", "title": "The International 2026"},
        "series": {"id": "uuid", "stageName": "playoffs", "roundName": "Grand final", "roundNumber": 5, "seriesNumber": 1, "bestOf": 5},
        "radiant": {
          "team": {"id": "uuid", "name": "Team Falcons", "tag": "FLCN", "slug": "team-falcons", "logoUrl": "https://..."},
          "score": 31,
          "players": [{"slot": 0, "hero": {"id": "uuid", "dotaHeroId": 1, "name": "Anti-Mage", "slug": "anti-mage", "iconUrl": "...", "imageUrl": "..."}, "player": {"profileId": "uuid", "name": "Player"}}]
        },
        "dire": {"team": {}, "score": 22, "players": []},
        "winnerSide": "RADIANT"
      }
    ],
    "page": {"page": 0, "size": 25, "totalElements": 905, "totalPages": 37, "hasNext": true, "hasPrevious": false}
  }
}
```

`players` lists every player row of the side (normally five).

## 12. `GET /api/public/games/{dotaMatchId}`

One public game. `dotaMatchId` must be 1 to 20 digits (else `400`). A game that does not exist or is not public answers
`404` (`RESOURCE_NOT_FOUND`), so a private game cannot be told apart from a missing one.

Top level: `dotaMatchId`, `gameNumber`, `startedAt`, `durationSeconds`, `patch`, `parsed`, `state`, `tournament`,
`series`, `radiant`, `dire`, `winnerSide`, `firstBloodSeconds`, `draft`, `players`, `objectives`, `timeline`,
`laning`.

- **`state`.** `FULL` when the game is parsed and `match_games.analytics_normalizer_version` is 3 or more (it has the
  V42 data); otherwise `PARTIAL`. In a `PARTIAL` game `timeline` is `null`, every player's `build` is `null`, and
  `kills10` and `deaths10` are `null`; when it is also unparsed, every advanced value of a player is `null` (the hero
  averages of the laning table are still given) and `laning` is `null`. The page labels each such section "not parsed".
- **`series`.** `SeriesRef` plus `games`: every game of the series that is not cancelled, by `game_number`, each
  `{"gameNumber", "dotaMatchId", "winnerSide", "current"}`. `dotaMatchId` is `null` for a game that is not public (it
  has no page); `current` marks this game.
- **`radiant`, `dire`.** `{"team", "score"}` (section 10).
- **`firstBloodSeconds`.** `match_games.first_blood_seconds`.
- **`draft`.** `match_game_draft` rows by `draft_order`: `{"order", "isPick", "side", "dotaHeroId", "hero"}`; `[]` when
  the game has none.
- **`objectives`.** `match_game_objectives` rows by `seq`: `{"timeSeconds", "objective", "side", "playerSlot",
  "building"}`. `objective` is `tower`, `barracks`, `ancient`, `roshan`, `tormentor`, `aegis` or `first_blood`; `side`
  is the side that gained it (`RADIANT`, `DIRE` or `null`); `playerSlot` is the slot of the player who took it
  (`player_slot`, `null` when OpenDota names none, as for Roshan kills); `building` is the building key (`detail`) for
  towers, barracks and ancients, else `null`. Events of the same second keep the payload's order (`seq`).

**`players`**, one entry per player row, by `slot`:

| Field | Rule |
| --- | --- |
| `slot`, `side`, `hero`, `player`, `teamId` | `side` is `RADIANT` or `DIRE` |
| `won` | the row's outcome (section 1) |
| `position`, `positionConfidence`, `lane`, `laneRole`, `isRoaming` | V39 columns as stored |
| `level`, `kills`, `deaths`, `assists`, `lastHits`, `denies`, `gpm`, `xpm`, `netWorth`, `heroDamage`, `towerDamage`, `healing` | `match_players` (`gold_per_min`, `xp_per_min`, `hero_healing`) |
| `items` | `{"main": [6], "backpack": [3], "neutral"}` from `match_players.items` (`item_0`–`item_5`, `backpack_0`–`backpack_2`, `item_neutral`); each an `ItemRef` or `null` for an empty slot (id 0 or missing). `items` is `null` when the stored object has none of these ten keys (no item data) |
| `vision` | `observersPlaced`, `sentriesPlaced`, `observersKilled`, `sentriesKilled`, `campsStacked`, `stunSeconds`, `teamfightParticipation`, `towerKills`, `roshanKills`, `firstbloodClaimed` (V39) |
| `laning` | below |
| `build` | `{"purchases": [{"timeSeconds", "item"}], "skillOrder": [{"level", "ability"}]}` from `match_player_timelines`; `null` when the row has no timeline row. `purchases` or `skillOrder` is `[]` when its arrays are `null` |

`ItemRef` is `{"id", "key", "name", "cost", "imageUrl"}` from `items`, looked up by `dota_item_id` for final items and
by `key` for purchases. An id or key that `items` does not know keeps it and has `null` in the other fields.
`AbilityRef` is `{"id", "key", "name", "isTalent", "imageUrl"}` from `abilities` by `dota_ability_id`, with the same
rule. `level` in `skillOrder` is the position in `ability_upgrade_ids`, from 1.

**Player `laning`:**

| Field | Rule |
| --- | --- |
| `gold5` | `gold_t[5]` (the sixth entry, minute 5) of the timeline row; `null` when there is none |
| `gold10`, `xp10`, `lastHits10`, `denies10`, `laneEfficiencyPct` | V39 columns `gold_10`, `xp_10`, `last_hits_10`, `denies_10`, `lane_efficiency_pct` |
| `kills10`, `deaths10` | `match_game_kills` rows with `time_seconds < 600` and this slot as killer or as victim; `null` in a `PARTIAL` game |
| `heroAvgGold10`, `heroAvgLastHits10` | mean of `gold_10` and `last_hits_10` over every counted row (section 1, no filters) on the same hero with a value, rounded to two decimals; `null` when the hero has no such row. They describe the hero, not the row, so an unparsed game has them too |
| `gold10VsHeroAvg`, `lastHits10VsHeroAvg` | the row's value minus the rounded mean above (so `gold10 - heroAvgGold10` exactly); `null` when either is `null` |

**`laning`** (`null` for an unparsed game):

```json
{
  "lanes": [
    {"lane": "TOP", "radiantSlots": [2], "direSlots": [129, 130], "radiantGold10": 4210, "direGold10": 6820,
     "goldDiff10": -2610, "radiantXp10": 5120, "direXp10": 7300, "xpDiff10": -2180, "verdict": null}
  ],
  "unlaned": [4, 132]
}
```

- A player is in a lane when `lane` is 3 (`TOP`), 2 (`MID`) or 1 (`BOT`) and `isRoaming` is not `true`. Lanes are
  listed top, mid, bot, and only when at least one player is in them. `radiantSlots`, `direSlots` and `unlaned` are
  in ascending slot order. Everyone else (jungle lanes 4 and 5, roamers, no lane) is in `unlaned`.
- A side's `gold10` and `xp10` in a lane are the sums of its players' `gold_10` and `xp_10`; `null` when the side has
  no player there or one of them has no value. The differences are Radiant minus Dire, `null` when either is `null`.
- **Verdict** (phase 3 default, metric dictionary): `null` when a side is missing, the two sides have a different
  number of players in the lane, or `goldDiff10` is `null`. Otherwise `EVEN` when the absolute difference is below
  500 times the number of players per side, else the side with more gold (`RADIANT` or `DIRE`).

**`timeline`** (`null` in a `PARTIAL` game):

| Field | Rule |
| --- | --- |
| `radiantGoldAdv`, `radiantXpAdv` | the stored arrays (one value per minute from the horn), `[]` when `null` |
| `kills` | `match_game_kills` by `seq`: `{"timeSeconds", "killerSlot", "victimSlot"}` |
| `teamfights` | `match_game_teamfights` by `seq`: `{"startSeconds", "endSeconds", "lastDeathSeconds", "deaths", "radiantGoldDelta", "direGoldDelta", "radiantXpDelta", "direXpDelta"}` |

The win probability line is added in phase 5.

## 13. What the games endpoints never return

Steam and OpenDota account ids (`steam_account_id`, `dota_account_id`), party ids, benchmarks, payloads
(`raw_response`, `raw_player`, `normalized_payload`, `raw_summary`), import status and errors, chat, and games outside
the dataset. The page has no link to OpenDota.

## 14. Exact rules for games

- The list and the page use the same public rule (section 10); a game that the list shows always opens.
- `teamId`, `profileId` and `heroId` look only at counted rows, so a row without a known outcome does not put a game
  in a filtered list.
- Rounding is in SQL, two decimals, half away from zero, as for the tables.

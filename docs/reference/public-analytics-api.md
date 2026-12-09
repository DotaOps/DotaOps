# Public stats and games API

Contract of the login-free stats and games endpoints of the public analytics plan
([public-analytics-plan.md](../plans/public-analytics-plan.md), phases 2 to 4). The page `/stats`, the game page
`/stats/matches/{dotaMatchId}` and the hero, player and team pages read them; `tools/replay/recompute_stats.py`,
`recompute_games.py` and `recompute_details.py` check them against the raw cache. The older `/api/public/analytics/*` endpoints keep their own shape
([backend-analytics-api.md](backend-analytics-api.md)).

All endpoints are `GET`, need no login, go through the public rate limit (600 requests a minute per address) and send
`Cache-Control: public, max-age=60`. Responses use the usual envelope `{"data": ...}`; errors use the usual error
envelope with status `400`, and the game and detail endpoints also `404` (sections 12 and 15).

Sections 1–9 are the stats tables (phase 2), sections 10–14 the games (phase 3), sections 15–19 the hero, player and
team pages (phase 4), section 20 the win probability (phase 5) and section 21 the series panel (34. Implementiraj Match
Analytics V1).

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
| `teamId`, `teamName`, `teamSlug`, `teamLogoUrl` | the team the player has the most counted rows for in scope; ties go to the team of the latest game; `null` when no row has a team |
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
| `teamId`, `name`, `tag`, `slug`, `logoUrl` | from `teams` |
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
    "teams": [{"id": "uuid", "name": "Team Falcons", "tag": "FLCN", "slug": "team-falcons", "logoUrl": "https://..."}],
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
| `winProbability` | `{"modelVersion", "radiant"}`: Radiant's estimated chance to win at each minute, from 0 to 100 (section 20); `null` when `radiantGoldAdv` or `radiantXpAdv` is empty |

## 13. What the games endpoints never return

Steam and OpenDota account ids (`steam_account_id`, `dota_account_id`), party ids, benchmarks, payloads
(`raw_response`, `raw_player`, `normalized_payload`, `raw_summary`), import status and errors, chat, and games outside
the dataset. The page has no link to OpenDota.

## 14. Exact rules for games

- The list and the page use the same public rule (section 10); a game that the list shows always opens.
- `teamId`, `profileId` and `heroId` look only at counted rows, so a row without a known outcome does not put a game
  in a filtered list.
- Rounding is in SQL, two decimals, half away from zero, as for the tables.

## 15. Detail pages: shared rules

Phase 4 adds one endpoint per hero, player and team. The pages `/stats/heroes/{slug}`, `/stats/players/{profileId}` and
`/stats/teams/{slug}` read them, and list their games through `GET /api/public/games` with `heroId`, `profileId` or
`teamId` (section 11).

| Endpoint | Key |
| --- | --- |
| `GET /api/public/stats/heroes/{slug}` | `heroes.slug`; if two heroes ever share a slug, the lower `dota_hero_id` wins |
| `GET /api/public/stats/players/{profileId}` | `profiles.id` |
| `GET /api/public/stats/teams/{slug}` | `teams.slug` |

- **Key format.** A slug must match `^[a-z0-9]+(?:-[a-z0-9]+)*$` and be at most 80 characters, a profile id must be a
  uuid; anything else is `400`.
- **Public or `404`.** An entity has a page only when it has a public trace in the whole dataset, without filters: a
  hero with a counted row or a draft row in a public game, a player or a team with a counted row (section 1). Since
  38. Javne strani a team also has a page with an `approved` registration in a public tournament, and a player when an
  `approved` roster snapshot (`tournament_registration_members`) of a public tournament lists them, so both open before
  their first imported game, with a `null` `row` and empty lists. A disbanded team (`teams.disbanded_at` set) has no
  page. Anything else, including an unknown key, answers `404 RESOURCE_NOT_FOUND`, so a private profile or team is
  never revealed.
- **Disbanded teams have no slug.** Wherever a public answer carries a team (`TeamRef`, the tables, `/filters`, the
  game and series pages, and the public tournament endpoints), a disbanded team keeps its id, name, tag and logo but its
  `slug` is `null`, so no page links to it.
- **Parameters.** `tournamentId`, `from`, `to` and `patchId`, with the rules of section 2. With filters that leave
  nothing, the answer is `200` with an empty `row` and empty lists.
- **`scope`** is `{"games", "gamesWithDraft"}` as in section 3: for heroes and players all games in scope, for a team
  that team's games in scope (as the teams table with `teamId`).
- **`row`** is exactly the item the table endpoint returns for this entity with the same parameters (sections 4–6,
  without `teamId`, `position`, `q` or `minGames`), or `null` when the table would not list it.
- **Shared objects** are those of section 10 (`HeroRef`, `PlayerRef`, `TeamRef`). Numbers follow section 3: rates from
  0 to 100, averages and rates rounded in SQL to two decimals half away from zero, `null` for no value, never zero for
  missing.
- **Order of lists.** The stated keys, then the name as in section 9 (lower-cased, then as is, by code point), then the
  id. "Games" means counted rows of the entity.
- **Positions** count only at `high` or `medium` confidence (section 1 of the plan, rule 5); rows without one are
  counted in `unassignedGames`.
- **`tournaments`** (players and teams): the public tournaments behind the page, whatever the filters, by `startsAt`
  descending, then the id. Each entry is `{"id", "slug", "title", "status", "startsAt", "seedNumber", "team",
  "role"}`: for a team its `approved` registrations with the team's seed (`team` and `role` are `null`); for a player
  the `approved` roster snapshots that list them, with the registered team (a `TeamRef`) and the roster role
  (`seedNumber` is `null`), one entry per roster, so a player on two teams' rosters in one tournament has two. A team
  or player with no such tournament has `[]`.

The tables link here too: the teams table row gets `slug` and the players table row `teamSlug` (the slug of its
`teamId`), and `/filters` lists each team's `slug`.

## 16. `GET /api/public/stats/heroes/{slug}`

```json
{
  "data": {
    "hero": {"id": "uuid", "dotaHeroId": 1, "name": "Anti-Mage", "slug": "anti-mage", "iconUrl": "...", "imageUrl": "...",
             "primaryAttr": "agi", "attackType": "Melee", "roles": ["Carry", "Escape", "Nuker"]},
    "scope": {"games": 905, "gamesWithDraft": 903},
    "row": {"heroId": "uuid", "games": 41, "...": "section 4"},
    "positions": [{"position": 1, "games": 38, "wins": 20, "losses": 18, "winRate": 52.63, "kda": 4.1, "avgGpm": 690.5, "avgXpm": 720.1}],
    "unassignedGames": 3,
    "players": [{"player": {"profileId": "uuid", "name": "Player"}, "team": {"id": "uuid", "name": "...", "tag": "...", "slug": "...", "logoUrl": "..."},
                 "games": 9, "wins": 6, "losses": 3, "winRate": 66.67, "kda": 5.2, "avgGpm": 701.3, "avgXpm": 733.0}],
    "teams": [{"team": {"id": "uuid", "...": "TeamRef"}, "picks": 7, "wins": 4, "losses": 3, "winRate": 57.14, "bans": 5}]
  }
}
```

- **`hero`**: `HeroRef` plus `primaryAttr`, `attackType` and `roles` from `heroes` (`roles` is `[]` when empty).
- **`positions`**: one entry per position 1–5 that has at least one of the hero's rows, ascending; averages as in the
  tables. `unassignedGames` counts the hero's rows without a confident position.
- **`players`**: the ten players with the most games on the hero (rows with a profile), by games descending, then win
  rate descending (nulls last), then the name. `team` is the team of most of the player's rows on this hero, ties to
  the team of the latest game, then the lower team id; `null` when none of the rows has a team.
- **`teams`**: the ten teams with the most picks plus bans of the hero, by that sum descending, then `picks`
  descending, then the team name. `picks` are the team's rows on the hero (`wins`, `losses`, `winRate` from them);
  `bans` are draft rows with `is_pick = false` for the hero made by the team's side, the side of the team's own counted
  rows in that game (section 9). A team with neither is not listed.

## 17. `GET /api/public/stats/players/{profileId}`

```json
{
  "data": {
    "player": {"profileId": "uuid", "name": "Player"},
    "bio": "Carry for Team Falcons. 60 games across 5 events in 2026, with a 58% win rate.",
    "scope": {"games": 905, "gamesWithDraft": 903},
    "row": {"profileId": "uuid", "teamSlug": "team-falcons", "...": "section 5"},
    "teams": [{"team": {"id": "uuid", "...": "TeamRef"}, "games": 60, "wins": 35, "losses": 25, "winRate": 58.33,
               "firstPlayedAt": "2026-03-01T12:00:00Z", "lastPlayedAt": "2026-11-29T21:23:00Z"}],
    "noTeamGames": 0,
    "heroes": [{"hero": {"id": "uuid", "...": "HeroRef"}, "games": 12, "wins": 8, "losses": 4, "winRate": 66.67,
                "kda": 4.8, "avgGpm": 650.2, "avgXpm": 701.9}],
    "positions": [{"position": 2, "games": 58, "wins": 34, "losses": 24, "winRate": 58.62}],
    "unassignedGames": 2,
    "tournaments": [{"id": "uuid", "slug": "winter-cup", "title": "Winter Cup", "status": "live", "startsAt": "...",
                     "seedNumber": null, "team": {"id": "uuid", "...": "TeamRef"}, "role": "mid"}]
  }
}
```

- **`player`**: the public name only (section 9).
- **`bio`**: the profile's own bio, trimmed, the text a player writes for others to read; `null` when empty. Nothing
  else of the profile is shown.
- **`teams`**: the team history as played: every team the player has rows for, by `lastPlayedAt` descending (nulls
  last), then the team name. The times are the earliest and latest game time of those rows. `noTeamGames` counts the
  rows without a team.
- **`heroes`**: every hero the player has rows on, by games descending, then the hero name. Rows on a hero that is not
  in `heroes` are left out of this list (they still count in `row`).
- **`positions`** and `unassignedGames`: as for heroes, without the averages.

## 18. `GET /api/public/stats/teams/{slug}`

Team numbers count only complete games (all ten player rows), as the teams table (section 6) and Team Analytics do; a
player counts for the team of their own player row.

```json
{
  "data": {
    "team": {"id": "uuid", "name": "Team Falcons", "tag": "FLCN", "slug": "team-falcons", "logoUrl": "..."},
    "scope": {"games": 60, "gamesWithDraft": 60},
    "row": {"teamId": "uuid", "slug": "team-falcons", "...": "section 6"},
    "players": [{"player": {"profileId": "uuid", "name": "Player"}, "games": 58, "wins": 34, "losses": 24, "winRate": 58.62,
                 "kda": 4.4, "mostPlayedPosition": 2, "firstPlayedAt": "...", "lastPlayedAt": "...", "inLatestLineup": true}],
    "heroes": [{"hero": {"id": "uuid", "...": "HeroRef"}, "games": 14, "wins": 9, "losses": 5, "winRate": 64.29}],
    "opponentPicks": [{"hero": {"...": "HeroRef"}, "games": 11, "wins": 5, "losses": 6, "winRate": 45.45}],
    "opponentBans": [{"hero": {"...": "HeroRef"}, "bans": 17}],
    "tournaments": [{"id": "uuid", "slug": "winter-cup", "title": "Winter Cup", "status": "live", "startsAt": "...",
                     "seedNumber": 2, "team": null, "role": null}]
  }
}
```

- **`players`**: every profile with rows for the team in its complete games in scope. `inLatestLineup` is `true` for
  the players of the team's latest complete game in scope (by game time descending, nulls last, then the Dota match id
  as a number, descending); the page marks the others as earlier players. Current membership (`team_members`) is not
  public and is not used. Order: `inLatestLineup` first, then games descending, then the name. Rows without a profile
  are left out. `mostPlayedPosition` follows section 5.
- **`heroes`**: the heroes of the team's rows, by games descending, then the name.
- **`opponentPicks`**: the ten heroes the other side played most often against the team (the other side's counted
  rows in the team's complete games), by games descending, then the name; `wins` and `losses` are the team's.
- **`opponentBans`**: the ten heroes the other side banned most often in the team's complete games (draft rows with
  `is_pick = false` of the side that is not the team's), by bans descending, then the name.

## 19. Exact rules for detail pages

- **The same rows as the tables.** Every number comes from the counted rows of section 1 after the game filters. So
  `row.games` of a hero equals the sum of its `positions` games and `unassignedGames`, the `teams` games of a player
  plus `noTeamGames` equal `row.games`, and a team's games list (`/api/public/games?teamId=`) shows the games behind
  `scope.games`.
- **Ties** in "most rows" choices (a player's team on a hero) go to the latest game time, then the lower id, as in
  section 9.
- **Limits.** `players`, `teams`, `opponentPicks` and `opponentBans` stop at ten entries; the other lists are complete.

## 20. Win probability (phase 5)

`timeline.winProbability` is a DotaOps model, not a Valve or OpenDota value: a logistic regression trained on the
replayed season (method and validation in [analytics-win-probability.md](analytics-win-probability.md)).

```json
"winProbability": {"modelVersion": "wp-2026-1", "radiant": [50.62, 50.11, 48.93]}
```

- **Model file.** `backend/src/main/resources/analytics/win-probability/<modelVersion>.json`, written by
  `tools/replay/win_probability.py`:

  ```json
  {
    "modelVersion": "wp-2026-1",
    "modelType": "logistic_regression",
    "target": "radiant_win",
    "createdAtUtc": "2026-12-06T12:00:00Z",
    "bias": 0.0279,
    "features": [{"name": "gold_lead", "weight": 1.234}, {"name": "minute", "weight": 0.012}],
    "training": {"...": "summary"},
    "validation": {"...": "summary"}
  }
  ```

  The backend serves exactly one model, `wp-2026-1`; a new model gets a new version and file. A feature name the
  backend does not know is an error at startup, never skipped.
- **Minutes.** One value per minute `m` from 0 to `n - 1`, where `n` is the shorter length of `radiantGoldAdv` and
  `radiantXpAdv`; index `m` is `m` minutes after the horn (second `60 m`).
- **Features** at minute `m`. Objectives are the game's `objectives` (section 12) with `timeSeconds <= 60 m`; `side` is
  the side that gained the objective.

  | Name | Value |
  | --- | --- |
  | `gold_lead` | `radiantGoldAdv[m] / 10000` (gold earned, Radiant minus Dire) |
  | `xp_lead` | `radiantXpAdv[m] / 10000` |
  | `minute` | `m / 10` |
  | `gold_lead_x_minute` | `gold_lead * minute` |
  | `xp_lead_x_minute` | `xp_lead * minute` |
  | `tower_lead` | towers gained by Radiant minus towers gained by Dire |
  | `barracks_lead` | the same for barracks |
  | `aegis` | `1` when the latest `aegis` event with `60 m - 300 < timeSeconds <= 60 m` has side `RADIANT`, `-1` when `DIRE`, else `0` (the Aegis lasts five minutes; an earlier death or use is not known) |

  The model file lists the features it uses, in order; the validation decides which (the objective features only if
  they improve the cross-validated numbers).
- **Score.** `z = bias + sum(weight_i * feature_i)`, summed in the file's order in double precision;
  `p = 1 / (1 + exp(-z))`; the value is `100 p` rounded to two decimals, half away from zero, from the double's
  shortest decimal form (Java's `BigDecimal.valueOf`, Python's `repr`). Dire's chance is `100 - value`. Of two Aegis
  events in the same second the later one in the stored order counts; an Aegis event without a side gives `0`.
- **Check.** `tools/replay/recompute_games.py` computes the same values from the raw cache and the model file; a value
  matches when it differs by at most `0.01` (the last decimal), because `exp` may differ in its last bit between
  Java and Python.

## 21. `GET /api/public/matches/{matchId}/analytics` (series panel)

One series (a `matches` row) as a whole, for the page `/stats/series/{matchId}` and for the match page of
38. Javne strani. It answers `404` when the series does not exist or its tournament is not public (the same rule as
`GET /api/public/matches/{matchId}`, so a private series is not revealed), and `400` for an id that is not a UUID.

```json
{
  "series": {"id": "…", "status": "finished", "stageName": "playoffs", "roundName": "Final", "roundNumber": 3,
             "seriesNumber": 1, "bestOf": 5, "scheduledAt": "…", "startedAt": "…", "finishedAt": "…",
             "teamA": TeamRef, "teamB": TeamRef, "scoreA": 3, "scoreB": 1, "winnerTeamId": "…"},
  "tournament": TournamentRef,
  "coverage": {"bestOf": 5, "gamesPlayed": 4, "gamesImported": 2, "gamesParsed": 1, "gamesPending": 1,
               "gamesFailed": 1, "gamesNotImported": 0},
  "games": [{"gameNumber": 1, "state": "IMPORTED", "dotaMatchId": "8412345678", "startedAt": "…",
             "durationSeconds": 2000, "parsed": true, "complete": true, "radiantTeam": TeamRef, "direTeam": TeamRef,
             "radiantScore": 20, "direScore": 10, "winnerSide": "RADIANT", "winnerTeamId": "…",
             "radiantHeroes": [HeroRef], "direHeroes": [HeroRef]}],
  "teams": [{"team": TeamRef, "games": 2, "wins": 1, "parsedGames": 1, "kills": 45, "deaths": 30, "assists": 70,
             "avgGpm": 500.0, "avgXpm": 450.0, "lastHits": 900, "denies": 40, "heroDamage": 150000,
             "towerDamage": 20000, "healing": 8000, "observersPlaced": 12, "sentriesPlaced": 20, "stunSeconds": 85.5,
             "towerKills": 6, "roshanKills": 1, "heroes": [{"hero": HeroRef, "games": 2, "wins": 1}]}],
  "players": [{"player": PlayerRef, "teamId": "…", "games": 2, "wins": 1, "parsedGames": 1, "kills": 10,
               "deaths": 6, "assists": 14, "kda": 4.0, "avgGpm": 500.0, "avgXpm": 450.0, "avgLastHits": 210.5,
               "avgNetWorth": 18000.0, "heroDamage": 30000, "towerDamage": 4000, "healing": 0,
               "observersPlaced": 3, "sentriesPlaced": 5, "stunSeconds": 12.5, "avgTeamfightParticipation": 0.5,
               "heroes": [{"hero": HeroRef, "games": 2, "wins": 1}]}]
}
```

- **Series.** `series` is the `matches` row: status, best-of, teams A and B (`team_a_id`, `team_b_id`), the series
  score (`score_a`, `score_b`) and `winner_team_id`, exactly as the tournament records them. The panel never
  recomputes the series score from games.
- **Games.** Every `match_games` row of this series that is not cancelled, by game number; standalone games ("Import
  my recent matches") and games of other series never appear. Sides, kill score, winner and duration follow section
  10. `state`:

  | State | Rule |
  | --- | --- |
  | `IMPORTED` | the game is public (section 10: a Dota match id and counted player rows) and the series is not cancelled |
  | `PENDING` | otherwise, its latest `match_imports` row is `queued` or `processing` |
  | `FAILED` | otherwise, its latest import is `error` |
  | `NOT_IMPORTED` | anything else: no import, or an import without counted rows |

  Only an `IMPORTED` game has `dotaMatchId` (its game page) and heroes (from its player rows, by slot). `complete` is
  true when the game has all ten player rows. The state is the only import detail: no error code, message or payload.
- **Coverage.** `gamesImported`, `gamesPending`, `gamesFailed` and `gamesNotImported` count the listed games by state;
  `gamesParsed` the imported games with a parsed replay. `gamesPlayed` is the larger of `scoreA + scoreB` and the
  number of games that are imported or have a winner, so a 3–1 series with two imported games reads "2 of 4 games
  imported".
- **Totals.** `teams` and `players` sum the counted rows (section 1) of the imported games only. A row without a team
  takes the team of its side in that game. `teams` lists team A and team B (also with no imported game), then any
  other team in the rows; `players` lists team A's players, then team B's, then others, each in the order they first
  appear (game number, slot). `games` and `wins` count distinct games; a player's or team's `heroes` are ordered by
  games, then wins, then name.
- **Missing is not zero.** A sum or average without any value is `null`. Wards, stuns, teamfights, tower kills and
  Roshan kills come only from parsed games (`parsedGames` counts them), so with no parsed game they are `null`.
  Averages are per player row, rounded half away from zero to two decimals (`avgTeamfightParticipation` to four);
  `kda` is `(kills + assists) / max(deaths, 1)`, as in the tables.
- **Unlinked players.** A row without a profile has `player: null`. Its games are kept together by the account id,
  which the response never contains.
- **Queries.** Three statements whatever the series' size (budget in `backend/src/test/resources/query-budget.json`).

## 22. `GET /api/public/tournaments/{tournamentId}/analytics` (Tournament Analytics V1)

One public tournament as a whole, for the Analytics tab of `/turnirji/{slug}` (32. Implementiraj Tournament
Analytics V1). It answers `404` when the tournament does not exist or is not public (the visibility rule of the public
tournament list, `PublicTournamentVisibility`), and `400` for an id or filter id that is not a UUID, a `from` after
`to`, or a `stage` over 80 characters.

Filters, all optional: `stage` (a `matches.stage_name`), `groupId`, `teamId`, `heroId`, `from` and `to` (ISO-8601
instants, inclusive).

```json
{
  "tournament": {"id": "…", "slug": "blast-slam-ix", "title": "BLAST Slam IX", "status": "finished"},
  "filters": {"stage": null, "groupId": null, "teamId": null, "heroId": null, "from": null, "to": null},
  "options": {"stages": ["groups", "playoffs"], "groups": [{"id": "…", "name": "Group A", "stage": "groups"}],
              "teams": [TeamRef], "heroes": [HeroRef]},
  "series": {"total": 20, "finished": 18, "live": 1, "scheduled": 1, "cancelled": 0},
  "coverage": {"gamesPlayed": 50, "gamesImported": 46, "gamesParsed": 44, "gamesWithDraft": 44, "gamesPending": 1,
               "gamesFailed": 1, "gamesNotImported": 2, "importedPercent": 92.00, "partial": true},
  "overview": {"games": 46, "avgDurationSeconds": 2140, "totalKills": 2530, "avgKillsPerGame": 55.00,
               "shortest": GameRef, "longest": GameRef},
  "sides": {"games": 46, "radiantWins": 25, "direWins": 21, "radiantWinRate": 54.35},
  "teams": [{"team": TeamRef, "series": 6, "seriesWins": 5, "seriesLosses": 1, "games": 15, "wins": 11,
             "losses": 4, "winRate": 73.33, "importedGames": 14, "avgDurationSeconds": 2080}],
  "heroes": [{"hero": HeroRef, "picks": 20, "wins": 12, "losses": 8, "winRate": 60.00, "pickRate": 43.48,
              "bans": 15, "banRate": 34.09, "contestRate": 79.55}],
  "stages": [{"stage": "groups", "groupId": "…", "groupName": "Group A", "series": 6, "seriesFinished": 6,
              "gamesPlayed": 14, "gamesImported": 13, "radiantWins": 7, "direWins": 6, "avgDurationSeconds": 2200}]
}
```

`GameRef` is `{"dotaMatchId", "matchId", "durationSeconds", "radiantTeam", "direTeam", "winnerSide"}`.

- **Scope.** Only the tournament's own series (`matches` rows) and their games; standalone games ("Import my recent
  matches") and other tournaments never count. `stage`, `groupId` and `teamId` (team A or B) pick the series, and so
  does the time range by the series' start, else its scheduled time. The games are those series' games that are not
  cancelled, in a series that is not cancelled, and played: with a winner, a Dota match id or counted player rows. The
  time range also applies to a game by its own start, else its series' start. `heroId` keeps only the imported games
  where the hero was picked; the series counts ignore it.
- **Options** come from the whole tournament, whatever the filters: its stages and groups in bracket order, the teams
  of its series and the heroes picked in its imported games, by name.
- **Series.** Counted by status as the tournament records them; `scheduled` is scheduled or ready.
- **Coverage.** Each played game has the state of section 21 (`IMPORTED`, `PENDING`, `FAILED`, `NOT_IMPORTED`).
  `gamesImported` is the sample; `gamesParsed` and `gamesWithDraft` count the sample's games with a parsed replay and
  with draft rows. `importedPercent` is imported over played; `partial` is true when some played game is not imported.
- **Results count every played game; the rest counts the sample.** Series W–L comes from finished series with a
  winner. A team's game W–L comes from every played game: its teams are the game's sides when known, else its series'
  teams, and the winner is the recorded winning team, else the team on the winning side. Durations, sides, kills and
  heroes come from the imported games only. `importedGames` and `avgDurationSeconds` of a team are its imported games.
- **Heroes.** Picks, wins and losses come from the counted player rows of the sample (section 1). Bans come from
  `match_game_draft` rows that are not picks, only in sample games with a draft; `banRate` and `contestRate` (picked or
  banned) are over the games with a draft, `pickRate` over the sample. Ordered by picks plus bans, then picks, then
  name. Every hero is listed; the tab shows the first 15 and "Show all".
- **Stages.** One entry per stage and group of the series in scope, in bracket order. `series` and `seriesFinished`
  leave cancelled series out.
- **Missing is not zero.** A rate without a whole and an average without a value are `null`. Rates are percents
  rounded half up to two decimals; average durations are whole seconds, half up. `avgKillsPerGame` is over the sample
  games with kills.
- **Queries.** Five statements whatever the tournament's size or filters: the tournament, its series, its games with
  their latest import, the counted player rows and the bans. The filters are applied in the service (budget 6 with
  the rate limit, `query-budget.json`). The answer may be cached for 60 seconds.

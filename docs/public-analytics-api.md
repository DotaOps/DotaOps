# Public stats API

Contract of the login-free stats endpoints of the public analytics plan ([public-analytics-plan.md](public-analytics-plan.md),
phase 2). The page `/stats` reads them, and `tools/replay/recompute_stats.py` checks them against the raw cache. The
older `/api/public/analytics/*` endpoints keep their own shape ([backend-analytics-api.md](backend-analytics-api.md)).

All endpoints are `GET`, need no login, go through the public rate limit (600 requests a minute per address) and send
`Cache-Control: public, max-age=60`. Responses use the usual envelope `{"data": ...}`; errors use the usual error
envelope with status `400`.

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
    "teams": [{"id": "uuid", "name": "Team Falcons", "tag": "FLCN", "logoUrl": "https://..."}]
  }
}
```

Tournaments newest first by `startsAt`, patches by id descending (a patch id without a catalog row has `name`
`null`), teams by name.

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
